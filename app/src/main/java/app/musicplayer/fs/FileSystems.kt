package app.musicplayer.fs

import android.content.Context
import android.net.Uri
import app.musicplayer.core.fs.MusicFileSystem
import app.musicplayer.core.fs.SmbCredentials
import app.musicplayer.core.fs.SmbFileSystem
import app.musicplayer.core.fs.SmbLocation
import app.musicplayer.data.FolderSourceConfig
import app.musicplayer.data.PasswordCrypto
import app.musicplayer.data.SmbSourceConfig
import app.musicplayer.data.SourceConfig
import java.util.concurrent.ConcurrentHashMap

/** Keeps one open file system per configured source; the player and the scanner share them. */
class FileSystems(private val context: Context, private val crypto: PasswordCrypto) {
    private val open = ConcurrentHashMap<String, Pair<SourceConfig, MusicFileSystem>>()

    fun get(sourceId: String): MusicFileSystem? = open[sourceId]?.second

    fun config(sourceId: String): SourceConfig? = open[sourceId]?.first

    /** Opens new sources, closes removed or changed ones. */
    @Synchronized
    fun sync(configs: List<SourceConfig>) {
        val wanted = configs.associateBy { it.id }
        for ((id, entry) in open.entries.toList()) {
            if (wanted[id] != entry.first) {
                open.remove(id)
                runCatching { entry.second.close() }
            }
        }
        for (config in configs) {
            if (!open.containsKey(config.id)) {
                runCatching { create(config) }.onSuccess { open[config.id] = config to it }
            }
        }
    }

    fun create(config: SourceConfig): MusicFileSystem = when (config) {
        is SmbSourceConfig -> createSmb(config.homeUrl, config.remoteUrl, config.username, crypto.decrypt(config.encryptedPassword))
        is FolderSourceConfig -> SafFileSystem(context, Uri.parse(config.treeUri))
    }

    companion object {
        fun createSmb(homeUrl: String, remoteUrl: String, username: String, password: String): SmbFileSystem =
            SmbFileSystem(
                listOfNotNull(
                    SmbLocation.parse(homeUrl),
                    remoteUrl.takeIf { it.isNotBlank() }?.let(SmbLocation::parse),
                ),
                SmbCredentials(username, password),
            )
    }
}
