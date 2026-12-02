package app.musicplayer.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.fs.FsPaths
import app.musicplayer.ui.SongListArgs
import app.musicplayer.ui.common.EmptyState
import app.musicplayer.ui.common.ListRow
import app.musicplayer.ui.common.SongRow
import app.musicplayer.ui.common.rememberSongMenu
import app.musicplayer.ui.theme.Palette

/** Browse a source the way it is laid out on disk. Built from the index, so it needs no network. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(
    container: AppContainer,
    sourceId: String,
    dir: String,
    onBack: () -> Unit,
    onOpenFolder: (sourceId: String, dir: String) -> Unit,
    onOpenSongs: (SongListArgs) -> Unit,
) {
    val library by container.library.library.collectAsStateWithLifecycle()
    val sources by container.sources.collectAsStateWithLifecycle()
    val favorites by container.stats.favorites.collectAsStateWithLifecycle()
    val playerState by container.player.state.collectAsStateWithLifecycle()
    val listing = remember(library, sourceId, dir) { library.folder(sourceId, dir) }
    val openMenu = rememberSongMenu(container, onOpenSongs)
    val title = if (dir.isEmpty()) sources.firstOrNull { it.id == sourceId }?.name ?: "Folders" else FsPaths.name(dir)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.Background),
            )
        },
    ) { padding ->
        if (listing.folders.isEmpty() && listing.songs.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState("Empty folder", "No music was found here in the last scan.")
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            items(listing.folders, key = { "d:" + it.path }) { f ->
                ListRow(
                    title = f.name,
                    subtitle = "${f.songCount} song${if (f.songCount == 1) "" else "s"}",
                    lead = { FolderIcon() },
                    onClick = { onOpenFolder(sourceId, f.path) },
                )
            }
            if (listing.songs.isNotEmpty()) playAllHeader(container, listing.songs)
            itemsIndexed(listing.songs, key = { _, s -> s.key }) { i, song ->
                SongRow(
                    song,
                    onClick = { container.player.playSongs(listing.songs, i) },
                    playing = song.key == playerState.currentKey,
                    favorite = song.key in favorites,
                    onMore = { openMenu(song) },
                )
            }
        }
    }
}

@Composable
fun FolderIcon() {
    Box(Modifier.size(48.dp).background(Palette.Surface3, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Folder, contentDescription = null, tint = Palette.TextMuted)
    }
}
