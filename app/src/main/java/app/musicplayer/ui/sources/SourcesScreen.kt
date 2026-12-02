package app.musicplayer.ui.sources

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.fs.SmbLocation
import app.musicplayer.core.fs.FriendlyErrors
import app.musicplayer.core.library.AudioFiles
import app.musicplayer.data.FolderSourceConfig
import app.musicplayer.data.SmbSourceConfig
import app.musicplayer.data.SourceConfig
import app.musicplayer.fs.FileSystems
import app.musicplayer.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesScreen(container: AppContainer, onBack: () -> Unit, onOpenSound: () -> Unit) {
    val sources by container.sources.collectAsStateWithLifecycle()
    val library by container.library.library.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmRemove by remember { mutableStateOf<SourceConfig?>(null) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val name = docId.substringAfter(':').substringAfterLast('/').ifBlank { "Phone" }
            container.addSource(FolderSourceConfig(name = name, treeUri = uri.toString()))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.Background),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionTitle("Sources")
            sources.forEach { source ->
                val count = library.songs.count { it.sourceId == source.id }
                SourceRow(
                    source = source,
                    songCount = count,
                    onRescan = { container.library.rescan(source.id, source.name) },
                    onRemove = { confirmRemove = source },
                )
            }

            AddSmbForm(container)

            OutlinedButton(
                onClick = { folderPicker.launch(null) },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Add phone folder", modifier = Modifier.padding(start = 8.dp))
            }

            SectionTitle("Sound")
            OutlinedButton(onClick = onOpenSound, modifier = Modifier.fillMaxWidth()) {
                Text("Equalizer, ReplayGain and speed")
            }

            SectionTitle("Lyrics")
            val online by container.settings.lyricsOnline.collectAsStateWithLifecycle()
            val autoSave by container.settings.lyricsAutoSave.collectAsStateWithLifecycle()
            SwitchRow(
                "Find lyrics online",
                "Ask LRCLIB when a song has no .lrc file and no lyrics in its tags.",
                online,
                container.settings::setLyricsOnline,
            )
            SwitchRow(
                "Save found lyrics",
                "Write them as a .lrc file next to the song, so they load without internet next time.",
                autoSave && online,
                container.settings::setLyricsAutoSave,
                enabled = online,
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    confirmRemove?.let { source ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove ${source.name}?") },
            text = { Text("The app forgets this source and its songs. Your music files are not touched.") },
            confirmButton = {
                TextButton(onClick = { container.removeSource(source); confirmRemove = null }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SourceRow(source: SourceConfig, songCount: Int, onRescan: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Palette.Surface1, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(Palette.Surface3, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Icon(
                if (source is SmbSourceConfig) Icons.Rounded.Dns else Icons.Rounded.PhoneAndroid,
                contentDescription = null,
                tint = if (source is SmbSourceConfig) Palette.Accent else Palette.Text,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(source.name, fontWeight = FontWeight.SemiBold)
            val detail = when (source) {
                is SmbSourceConfig -> "SMB · " + source.homeUrl + if (source.remoteUrl.isNotBlank()) " + Tailscale" else ""
                is FolderSourceConfig -> "Phone folder"
            }
            Text("$detail · $songCount songs", style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
        }
        IconButton(onClick = onRescan) { Icon(Icons.Rounded.Refresh, contentDescription = "Rescan ${source.name}") }
        IconButton(onClick = onRemove) { Icon(Icons.Rounded.Delete, contentDescription = "Remove ${source.name}") }
    }
}

private sealed interface TestResult {
    data object Running : TestResult
    data class Ok(val lines: List<String>) : TestResult
    data class Failed(val message: String) : TestResult
}

@Composable
private fun AddSmbForm(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("Home server") }
    var home by rememberSaveable { mutableStateOf("smb://") }
    var remote by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<TestResult?>(null) }

    val addressError = runCatching { SmbLocation.parse(home); if (remote.isNotBlank()) SmbLocation.parse(remote) }.exceptionOrNull()?.message
    val canSubmit = addressError == null && user.isNotBlank() && result !is TestResult.Running

    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).border(1.dp, Palette.Divider, RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Add network folder (SMB)", style = MaterialTheme.typography.titleMedium)
        Field("Name", name) { name = it }
        Field("Home address", home, placeholder = "smb://192.168.1.20/Music", keyboard = KeyboardType.Uri) { home = it; result = null }
        Field("Tailscale address (away from home, optional)", remote, placeholder = "smb://100.x.x.x/Music", keyboard = KeyboardType.Uri) { remote = it; result = null }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field("Username", user, modifier = Modifier.weight(1f)) { user = it; result = null }
            Field("Password", password, modifier = Modifier.weight(1f), password = true) { password = it; result = null }
        }
        if (home.length > "smb://".length && addressError != null) {
            Text(addressError, color = Palette.Error, style = MaterialTheme.typography.bodySmall)
        }

        when (val r = result) {
            null -> Unit
            TestResult.Running -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("Testing connection…", style = MaterialTheme.typography.bodySmall)
            }
            is TestResult.Ok -> Column(
                Modifier.fillMaxWidth().background(Palette.Surface1, RoundedCornerShape(10.dp)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                r.lines.forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(16.dp))
                        Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            is TestResult.Failed -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Palette.Error, modifier = Modifier.size(16.dp))
                Text(r.message, color = Palette.Error, style = MaterialTheme.typography.bodySmall)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = {
                    result = TestResult.Running
                    scope.launch { result = testSmb(home, remote, user, password) }
                },
                enabled = canSubmit,
                modifier = Modifier.weight(1f),
            ) { Text("Test connection") }
            Button(
                onClick = {
                    container.addSource(
                        SmbSourceConfig(
                            name = name.ifBlank { "Home server" },
                            homeUrl = home.trim(),
                            remoteUrl = remote.trim(),
                            username = user.trim(),
                            encryptedPassword = container.crypto.encrypt(password),
                        )
                    )
                    home = "smb://"; remote = ""; user = ""; password = ""; result = null
                },
                enabled = canSubmit,
                modifier = Modifier.weight(1f),
            ) { Text("Save source") }
        }
    }
}

/** Connects, lists the top folder, and checks the app can create and delete a file (needed for tags and lyrics). */
private suspend fun testSmb(home: String, remote: String, user: String, password: String): TestResult = withContext(Dispatchers.IO) {
    try {
        FileSystems.createSmb(home.trim(), remote.trim(), user.trim(), password).use { fs ->
            val root = fs.list("")
            val lines = mutableListOf<String>()
            lines += "Connected via ${fs.activeLocation}"
            val folders = root.count { it.isDirectory && !AudioFiles.isSkippedDir(it.name) }
            val audio = root.count { !it.isDirectory && AudioFiles.isAudio(it.name) }
            lines += "Top folder has $folders folders and $audio audio files"
            val probe = ".musicplayer/.write-test"
            try {
                fs.writeBytes(probe, "ok".toByteArray())
                fs.delete(probe)
            } catch (e: Exception) {
                return@withContext TestResult.Failed(
                    "Connected and can read, but can't write (needed for tags, lyrics and playlists): ${FriendlyErrors.describe(e)}"
                )
            }
            lines += "Write test passed: created and removed a test file"
            TestResult.Ok(lines)
        }
    } catch (e: Exception) {
        TestResult.Failed(FriendlyErrors.describe(e))
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    placeholder: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
        modifier = modifier,
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        fontSize = 11.sp,
        letterSpacing = 1.2.sp,
        color = Palette.TextMuted,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = if (enabled) Palette.Text else Palette.TextMuted)
            Text(body, style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
