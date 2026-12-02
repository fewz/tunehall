package app.musicplayer.ui.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.playlist.Playlist
import app.musicplayer.data.SourceConfig
import app.musicplayer.ui.SongListArgs
import app.musicplayer.ui.common.EmptyState
import app.musicplayer.ui.common.ListRow
import app.musicplayer.ui.theme.Palette
import kotlinx.coroutines.launch

@Composable
fun PlaylistsScreen(
    container: AppContainer,
    onOpenSongs: (SongListArgs) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
) {
    val playlists by container.playlists.playlists.collectAsStateWithLifecycle()
    val sources by container.sources.collectAsStateWithLifecycle()
    val library by container.library.library.collectAsStateWithLifecycle()
    val stats by container.stats.stats.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Playlists", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { creating = true }, enabled = sources.isNotEmpty()) {
                Icon(Icons.Rounded.Add, contentDescription = "New playlist")
            }
        }

        LazyColumn(Modifier.fillMaxSize()) {
            item { Label("SMART LISTS") }
            items(SmartList.entries, key = { it.id }) { smart ->
                val count = remember(library, stats) { smart.songs(library, stats).size }
                ListRow(
                    title = smart.title,
                    subtitle = "$count song${if (count == 1) "" else "s"}",
                    lead = { IconTile(smart.icon, Palette.Accent.copy(alpha = 0.18f), Palette.Accent) },
                    onClick = { onOpenSongs(SongListArgs(title = smart.title, special = smart.id)) },
                )
            }

            item { Label("PLAYLISTS") }
            if (playlists.isEmpty()) {
                item {
                    EmptyState(
                        "No playlists yet",
                        "Playlists are saved as .m3u8 files in the Playlists folder of each source, so other players can open them too.",
                        action = {
                            TextButton(onClick = { creating = true }, enabled = sources.isNotEmpty()) { Text("New playlist") }
                        },
                    )
                }
            }
            items(playlists, key = { it.key }) { p ->
                val sourceName = sources.firstOrNull { it.id == p.sourceId }?.name.orEmpty()
                ListRow(
                    title = p.name,
                    subtitle = buildString {
                        append("${p.songPaths.size} song${if (p.songPaths.size == 1) "" else "s"}")
                        if (sources.size > 1) append(" · $sourceName")
                    },
                    lead = { IconTile(Icons.AutoMirrored.Rounded.QueueMusic, Palette.Surface3, Palette.Text) },
                    onClick = { onOpenPlaylist(p) },
                )
            }
        }
    }

    if (creating) {
        NewPlaylistDialog(
            sources = sources,
            onDismiss = { creating = false },
            container = container,
            onCreated = { creating = false; onOpenPlaylist(it) },
        )
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        fontSize = 11.sp,
        letterSpacing = 1.2.sp,
        color = Palette.TextMuted,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun IconTile(icon: ImageVector, background: Color, tint: Color) {
    Box(Modifier.size(48.dp).background(background, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint)
    }
}

/** A playlist lives on one source, because its entries are paths on that source. */
@Composable
private fun NewPlaylistDialog(
    sources: List<SourceConfig>,
    container: AppContainer,
    onDismiss: () -> Unit,
    onCreated: (Playlist) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var sourceId by remember { mutableStateOf(sources.firstOrNull()?.id) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (sources.size > 1) {
                    Text("Save on", color = Palette.TextMuted, fontSize = 13.sp)
                    sources.forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().selectable(selected = sourceId == s.id, onClick = { sourceId = s.id }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = sourceId == s.id, onClick = null)
                            Text(s.name, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && sourceId != null,
                onClick = {
                    val id = sourceId ?: return@TextButton
                    scope.launch {
                        container.playlists.create(id, name.trim())?.let(onCreated) ?: onDismiss()
                    }
                },
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
