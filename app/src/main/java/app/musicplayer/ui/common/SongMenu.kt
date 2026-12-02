package app.musicplayer.ui.common

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.library.Library
import app.musicplayer.core.model.Song
import app.musicplayer.ui.LocalNavActions
import app.musicplayer.ui.SongListArgs
import app.musicplayer.ui.theme.Palette
import kotlinx.coroutines.launch

@Stable
class SongMenuState {
    var song by mutableStateOf<Song?>(null)
    var addToPlaylist by mutableStateOf<List<Song>?>(null)
}

/**
 * Hosts the song options sheet and the "add to playlist" dialog for one screen.
 * Returns a function that opens the sheet for a song.
 */
@Composable
fun rememberSongMenu(container: AppContainer, onOpenSongs: (SongListArgs) -> Unit): (Song) -> Unit {
    val state = remember { SongMenuState() }
    state.song?.let { song ->
        SongMenuSheet(container, song, onDismiss = { state.song = null }, onAddToPlaylist = { state.addToPlaylist = listOf(song) }, onOpenSongs = onOpenSongs)
    }
    state.addToPlaylist?.let { songs ->
        AddToPlaylistDialog(container, songs, onDismiss = { state.addToPlaylist = null })
    }
    return remember(state) { { song: Song -> state.song = song } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongMenuSheet(
    container: AppContainer,
    song: Song,
    onDismiss: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenSongs: (SongListArgs) -> Unit,
) {
    val favorites by container.stats.favorites.collectAsStateWithLifecycle()
    val isFavorite = song.key in favorites
    val context = LocalContext.current
    val nav = LocalNavActions.current

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Palette.Surface2) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Row(
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SongArt(song, song.album.ifBlank { song.title }, 48.dp)
                Column(Modifier.weight(1f)) {
                    Text(song.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.TextMuted,
                        maxLines = 1,
                    )
                }
            }
            HorizontalDivider(color = Palette.Divider)
            MenuItem(Icons.Rounded.PlaylistPlay, "Play next") {
                container.player.playNext(listOf(song)); onDismiss()
                Toast.makeText(context, "Playing next", Toast.LENGTH_SHORT).show()
            }
            MenuItem(Icons.AutoMirrored.Rounded.QueueMusic, "Add to queue") {
                container.player.addToQueue(listOf(song)); onDismiss()
                Toast.makeText(context, "Added to queue", Toast.LENGTH_SHORT).show()
            }
            MenuItem(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist…") { onDismiss(); onAddToPlaylist() }
            MenuItem(
                if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (isFavorite) "Remove from favorites" else "Add to favorites",
            ) { container.stats.toggleFavorite(song); onDismiss() }
            MenuItem(Icons.Rounded.Edit, "Edit tags") { onDismiss(); nav.openTagEditor(listOf(song)) }
            if (song.album.isNotBlank()) {
                MenuItem(Icons.Rounded.Album, "Go to album") {
                    onDismiss()
                    onOpenSongs(SongListArgs(title = song.album, album = song.album, albumArtist = song.effectiveAlbumArtist.ifBlank { Library.UNKNOWN_ARTIST }))
                }
            }
            if (song.artist.isNotBlank()) {
                MenuItem(Icons.Rounded.Person, "Go to artist") {
                    onDismiss()
                    onOpenSongs(SongListArgs(title = song.artist, artist = song.artist))
                }
            }
        }
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Palette.TextMuted)
        Text(label)
    }
}

/** Pick a playlist on the same source as the songs, or create a new one. */
@Composable
fun AddToPlaylistDialog(container: AppContainer, songs: List<Song>, onDismiss: () -> Unit) {
    val all by container.playlists.playlists.collectAsStateWithLifecycle()
    val sourceId = songs.firstOrNull()?.sourceId
    val playlists = all.filter { it.sourceId == sourceId }
    var newName by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (playlists.isEmpty()) {
                    Text("No playlists on this source yet.", color = Palette.TextMuted, style = MaterialTheme.typography.bodySmall)
                }
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(playlists, key = { it.key }) { p ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                container.playlists.addSongs(p, songs)
                                Toast.makeText(context, "Added to ${p.name}", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(p.name, modifier = Modifier.weight(1f))
                            Text("${p.songPaths.size}", color = Palette.TextMuted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = newName.isNotBlank() && sourceId != null,
                onClick = {
                    val name = newName.trim()
                    scope.launch {
                        val created = container.playlists.create(sourceId!!, name, songs)
                        if (created != null) Toast.makeText(context, "Created ${created.name}", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                },
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
