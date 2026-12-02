package app.musicplayer.ui.playlists

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.fs.FsPaths
import app.musicplayer.core.model.Song
import app.musicplayer.ui.SongListArgs
import app.musicplayer.ui.common.EmptyState
import app.musicplayer.ui.common.SongRow
import app.musicplayer.ui.common.rememberSongMenu
import app.musicplayer.ui.library.playAllHeader
import app.musicplayer.ui.theme.Palette

/** One entry of an .m3u8 file: the song if it's in the library, otherwise just its path. */
private data class Entry(val index: Int, val path: String, val song: Song?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(
    container: AppContainer,
    playlistKey: String,
    onBack: () -> Unit,
    onOpenSongs: (SongListArgs) -> Unit,
) {
    val playlists by container.playlists.playlists.collectAsStateWithLifecycle()
    val library by container.library.library.collectAsStateWithLifecycle()
    val favorites by container.stats.favorites.collectAsStateWithLifecycle()
    val playerState by container.player.state.collectAsStateWithLifecycle()
    // Renaming changes the key (it is the file path), so follow the new key once the rename is done.
    var key by rememberSaveable { mutableStateOf(playlistKey) }
    val playlist = playlists.firstOrNull { it.key == key }
    var editing by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val openMenu = rememberSongMenu(container, onOpenSongs)

    val entries = remember(playlist, library) {
        playlist?.songPaths?.mapIndexed { i, path -> Entry(i, path, library.find(playlist.sourceId, path)) }.orEmpty()
    }
    val songs = remember(entries) { entries.mapNotNull { it.song } }
    val missing = entries.size - songs.size

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(playlist?.name ?: "Playlist", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (playlist != null) {
                        if (editing) {
                            IconButton(onClick = { editing = false }) { Icon(Icons.Rounded.Check, contentDescription = "Done editing") }
                        } else {
                            IconButton(onClick = { editing = true }) { Icon(Icons.Rounded.Edit, contentDescription = "Edit order") }
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Playlist options") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; renaming = true })
                                DropdownMenuItem(text = { Text("Delete") }, onClick = { menuOpen = false; deleting = true })
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.Background),
            )
        },
    ) { padding ->
        if (playlist == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState("Playlist not found", "It may have been deleted or renamed on another device.")
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            playAllHeader(container, songs, extra = if (missing > 0) " · $missing not in library" else "")
            if (entries.isEmpty()) {
                item { EmptyState("Empty playlist", "Add songs from any song's menu (⋮ or long-press).") }
            }
            itemsIndexed(entries, key = { i, e -> "$i:${e.path}" }) { i, entry ->
                val song = entry.song
                val editControls: (@Composable () -> Unit)? = if (editing) {
                    {
                        Row {
                            IconButton(onClick = { container.playlists.move(playlist, i, i - 1) }, enabled = i > 0) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up")
                            }
                            IconButton(onClick = { container.playlists.move(playlist, i, i + 1) }, enabled = i < entries.lastIndex) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down")
                            }
                            IconButton(onClick = { container.playlists.removeAt(playlist, i) }) {
                                Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = "Remove from playlist", tint = Palette.Error)
                            }
                        }
                    }
                } else null

                if (song != null) {
                    SongRow(
                        song,
                        onClick = { if (!editing) container.player.playSongs(songs, songs.indexOf(song).coerceAtLeast(0)) },
                        playing = song.key == playerState.currentKey,
                        favorite = song.key in favorites,
                        onMore = if (editing) null else ({ openMenu(song) }),
                        trailing = editControls,
                    )
                } else {
                    MissingRow(entry.path, editControls)
                }
            }
        }
    }

    if (renaming && playlist != null) {
        var name by remember { mutableStateOf(playlist.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename playlist") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    renaming = false
                    container.playlists.rename(playlist, name.trim()) { key = it.key }
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }

    if (deleting && playlist != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete \"${playlist.name}\"?") },
            text = { Text("This deletes ${FsPaths.name(playlist.path)} from the share. The songs themselves are not touched.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    container.playlists.delete(playlist)
                    onBack()
                }) { Text("Delete", color = Palette.Error) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun MissingRow(path: String, trailing: (@Composable () -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(FsPaths.name(path), color = Palette.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Not in library: $path", style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}
