package app.musicplayer.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
sealed interface SourceConfig {
    val id: String
    val name: String
}

/** Network folder. [remoteUrl] is the Tailscale address, tried when [homeUrl] doesn't answer. */
@Serializable
@SerialName("smb")
data class SmbSourceConfig(
    override val id: String = newSourceId(),
    override val name: String,
    val homeUrl: String,
    val remoteUrl: String = "",
    val username: String,
    val encryptedPassword: String,
) : SourceConfig

/** Folder on the phone, picked with the system folder picker. */
@Serializable
@SerialName("folder")
data class FolderSourceConfig(
    override val id: String = newSourceId(),
    override val name: String,
    val treeUri: String,
) : SourceConfig

fun newSourceId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

private val Context.settingsStore by preferencesDataStore(name = "settings")

/** Sources are kept in DataStore (simple key-value settings, not a database). */
class SourcesStore(private val context: Context) {
    private val key = stringPreferencesKey("sources")
    private val json = Json { ignoreUnknownKeys = true; classDiscriminator = "type" }
    private val serializer = ListSerializer(SourceConfig.serializer())

    val sources: Flow<List<SourceConfig>> = context.settingsStore.data.map { prefs ->
        prefs[key]?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
    }

    suspend fun add(config: SourceConfig) = update { it.filterNot { s -> s.id == config.id } + config }

    suspend fun remove(id: String) = update { it.filterNot { s -> s.id == id } }

    private suspend fun update(change: (List<SourceConfig>) -> List<SourceConfig>) {
        context.settingsStore.edit { prefs ->
            val current = prefs[key]?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
            prefs[key] = json.encodeToString(serializer, change(current))
        }
    }
}

/** Encrypts SMB passwords with a key that never leaves the Android Keystore. */
class PasswordCrypto {
    private val alias = "source-passwords"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String {
        if (encoded.isEmpty()) return ""
        val all = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
        return String(cipher.doFinal(all, 12, all.size - 12))
    }
}
