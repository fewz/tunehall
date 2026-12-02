package app.musicplayer.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import app.musicplayer.core.model.Song
import app.musicplayer.ui.LocalNavActions
import app.musicplayer.ui.SongListArgs
import app.musicplayer.ui.common.EmptyState
import app.musicplayer.ui.common.SongRow
import app.musicplayer.ui.common.rememberSongMenu
import app.musicplayer.ui.playlists.SmartList
import app.musicplayer.ui.theme.Palette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongListScreen(
    container: AppContainer,
    args: SongListArgs,
    onBack: () -> Unit,
    onOpenSongs: (SongListArgs) -> Unit,
) {
    val library by container.library.library.collectAsStateWithLifecycle()
    val stats by container.stats.stats.collectAsStateWithLifecycle()
    val favorites by container.stats.favorites.collectAsStateWithLifecycle()
    val playerState by container.player.state.collectAsStateWithLifecycle()
    val smart = SmartList.fromId(args.special)
    val songs = remember(library, args, if (smart != null) stats else null) {
        smart?.songs(library, stats) ?: library.query(args.query())
    }
    val openMenu = rememberSongMenu(container, onOpenSongs)
    val nav = LocalNavActions.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(args.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (songs.isNotEmpty()) {
                        IconButton(onClick = { nav.openTagEditor(songs) }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit tags of all ${songs.size} songs")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.Background),
            )
        },
    ) { padding ->
        if (songs.isEmpty() && smart != null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(smart.title, emptyText(smart))
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            playAllHeader(container, songs)
            itemsIndexed(songs, key = { _, s -> s.key }) { i, song ->
                SongRow(
                    song,
                    onClick = { container.player.playSongs(songs, i) },
                    showAlbum = args.album == null,
                    playing = song.key == playerState.currentKey,
                    favorite = song.key in favorites,
                    onMore = { openMenu(song) },
                )
            }
        }
    }
}

private fun emptyText(list: SmartList) = when (list) {
    SmartList.Favorites -> "Tap the heart on the player, or use a song's menu, to add favorites."
    SmartList.RecentlyAdded -> "No songs yet."
    SmartList.MostPlayed, SmartList.RecentlyPlayed -> "Songs show up here after they've played for 30 seconds."
}

/** "N songs · Shuffle · Play all" row used at the top of song lists. */
fun LazyListScope.playAllHeader(container: AppContainer, songs: List<Song>, extra: String = "") {
    item(key = "header") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "${songs.size} song${if (songs.size == 1) "" else "s"}$extra",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.TextMuted,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { container.player.playSongs(songs, shuffle = true) }, enabled = songs.isNotEmpty()) {
                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", modifier = Modifier.size(18.dp))
            }
            Button(onClick = { container.player.playSongs(songs) }, enabled = songs.isNotEmpty()) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Play all", modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}
