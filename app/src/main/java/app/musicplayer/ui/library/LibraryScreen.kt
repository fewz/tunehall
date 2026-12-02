package app.musicplayer.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.library.AlbumSort
import app.musicplayer.core.library.Library
import app.musicplayer.core.library.SongSort
import app.musicplayer.library.ScanState
import app.musicplayer.ui.SongListArgs
import app.musicplayer.ui.common.ArtBox
import app.musicplayer.ui.common.SongArt
import app.musicplayer.ui.common.EmptyState
import app.musicplayer.ui.common.ListRow
import app.musicplayer.ui.common.SongRow
import app.musicplayer.ui.common.rememberSongMenu
import app.musicplayer.ui.theme.Palette

private enum class LibraryTab(val label: String) { Songs("Songs"), Albums("Albums"), Artists("Artists"), Genres("Genres"), Tags("Tags"), Folders("Folders") }

@Composable
fun LibraryScreen(
    container: AppContainer,
    onOpenSongs: (SongListArgs) -> Unit,
    onOpenSources: () -> Unit,
    onOpenFolder: (sourceId: String, dir: String) -> Unit,
) {
    val fullLibrary by container.library.library.collectAsStateWithLifecycle()
    val sources by container.sources.collectAsStateWithLifecycle()
    val scanState by container.library.scanState.collectAsStateWithLifecycle()
    val playerState by container.player.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(LibraryTab.Albums) }
    var sourceFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var songSort by rememberSaveable { mutableStateOf(SongSort.Title) }
    var albumSort by rememberSaveable { mutableStateOf(AlbumSort.Name) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    val favorites by container.stats.favorites.collectAsStateWithLifecycle()
    val openMenu = rememberSongMenu(container, onOpenSongs)

    val library = remember(fullLibrary, sourceFilter) {
        if (sourceFilter == null) fullLibrary else Library(fullLibrary.songs.filter { it.sourceId == sourceFilter })
    }
    val sortedSongs = remember(library, songSort) { Library.sortSongs(library.songs, songSort) }
    val sortedAlbums = remember(library, albumSort) { Library.sortAlbums(library.albums, albumSort) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Library", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (tab == LibraryTab.Songs || tab == LibraryTab.Albums) {
                Box {
                    IconButton(onClick = { sortMenuOpen = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort") }
                    DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                        if (tab == LibraryTab.Songs) {
                            SongSort.entries.forEach { o ->
                                SortItem(o.label, o == songSort) { songSort = o; sortMenuOpen = false }
                            }
                        } else {
                            AlbumSort.entries.forEach { o ->
                                SortItem(o.label, o == albumSort) { albumSort = o; sortMenuOpen = false }
                            }
                        }
                    }
                }
            }
            IconButton(onClick = { container.rescanAll() }) { Icon(Icons.Rounded.Refresh, contentDescription = "Rescan all sources") }
            IconButton(onClick = onOpenSources) { Icon(Icons.Rounded.Dns, contentDescription = "Sources") }
        }

        ScanBanner(scanState, onDismiss = container.library::dismissScanState)

        if (sources.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                item {
                    FilterChip(sourceFilter == null, { sourceFilter = null }, { Text("All sources") }, colors = chipColors())
                }
                items(sources, key = { it.id }) { s ->
                    FilterChip(sourceFilter == s.id, { sourceFilter = s.id }, { Text(s.name) }, colors = chipColors())
                }
            }
        }

        PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 12.dp, containerColor = Palette.Background) {
            LibraryTab.entries.forEach { t ->
                Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label, fontWeight = FontWeight.SemiBold) })
            }
        }

        if (fullLibrary.songs.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (sources.isEmpty()) {
                    EmptyState(
                        "No music yet",
                        "Add your home server's Music share or a folder on this phone.",
                        action = { Button(onClick = onOpenSources) { Text("Add a source") } },
                    )
                } else {
                    EmptyState("Library is empty", "Scanning your sources, or no audio files were found.")
                }
            }
            return@Column
        }

        when (tab) {
            LibraryTab.Songs -> LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(sortedSongs, key = { _, s -> s.key }) { i, song ->
                    SongRow(
                        song,
                        onClick = { container.player.playSongs(sortedSongs, i) },
                        playing = song.key == playerState.currentKey,
                        favorite = song.key in favorites,
                        onMore = { openMenu(song) },
                    )
                }
            }

            LibraryTab.Albums -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(sortedAlbums, key = { it.artist + "\u0000" + it.name }) { album ->
                    Column(
                        Modifier.clickable {
                            onOpenSongs(SongListArgs(title = album.name, album = album.name, albumArtist = album.artist))
                        },
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                            SongArt(
                                album.songs.firstOrNull { !it.tagsPending }, album.name, 160.dp,
                                shape = RoundedCornerShape(12.dp),
                                fontSize = 30.sp,
                                fill = true,
                            )
                        }
                        Column {
                            Text(album.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(album.artist, style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted, maxLines = 1)
                        }
                    }
                }
            }

            LibraryTab.Artists -> LazyColumn(Modifier.fillMaxSize()) {
                items(library.artists, key = { it.name }) { artist ->
                    ListRow(
                        title = artist.name,
                        subtitle = "${artist.albumCount} album${if (artist.albumCount == 1) "" else "s"} · ${artist.songCount} songs",
                        lead = { ArtBox(artist.name, artist.name, 48.dp, shape = CircleShape) },
                        onClick = { onOpenSongs(SongListArgs(title = artist.name, artist = artist.name)) },
                    )
                }
            }

            LibraryTab.Genres -> FacetList(library.genres.map { it.name to it.songCount }, "G") { name ->
                onOpenSongs(SongListArgs(title = name, genre = name))
            }

            LibraryTab.Tags -> if (library.tags.isEmpty()) {
                EmptyState("No custom tags yet", "Tags you add in the tag editor (or that are already in your files' TAGS field) show up here.")
            } else {
                FacetList(library.tags.map { it.name to it.songCount }, "#") { name ->
                    onOpenSongs(SongListArgs(title = "# $name", tag = name))
                }
            }

            LibraryTab.Folders -> LazyColumn(Modifier.fillMaxSize()) {
                items(sources.filter { sourceFilter == null || it.id == sourceFilter }, key = { it.id }) { s ->
                    val count = library.songs.count { it.sourceId == s.id }
                    ListRow(
                        title = s.name,
                        subtitle = "$count songs",
                        lead = { FolderIcon() },
                        onClick = { onOpenFolder(s.id, "") },
                    )
                }
            }
        }
    }
}

@Composable
private fun FacetList(items: List<Pair<String, Int>>, symbol: String, onClick: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(items, key = { it.first.lowercase() }) { (name, count) ->
            ListRow(
                title = name,
                subtitle = "$count song${if (count == 1) "" else "s"}",
                lead = {
                    Box(
                        Modifier.size(48.dp).background(Palette.Surface3, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) { Text(if (symbol == "#") "#" else name.take(1).uppercase(), fontWeight = FontWeight.Bold) }
                },
                onClick = { onClick(name) },
            )
        }
    }
}

@Composable
private fun ScanBanner(state: ScanState, onDismiss: () -> Unit) {
    when (state) {
        ScanState.Idle -> Unit
        is ScanState.Scanning -> Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
            val text = if (state.tagsToRead > 0) "Reading tags ${state.tagsRead} of ${state.tagsToRead}"
            else "Looking for music… ${state.filesFound} files found"
            Text("${state.sourceName}: $text", style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
            if (state.tagsToRead > 0) {
                LinearProgressIndicator(
                    progress = { state.tagsRead.toFloat() / state.tagsToRead },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
        is ScanState.Done -> BannerRow(
            "${state.sourceName}: ${state.songs} songs" +
                (if (state.added + state.updated + state.removed > 0) " (${state.added} new, ${state.updated} changed, ${state.removed} removed)" else "") +
                (if (state.failed > 0) ", ${state.failed} unreadable" else ""),
            onDismiss,
        )
        is ScanState.Failed -> BannerRow("${state.sourceName}: scan failed — ${state.message}", onDismiss, error = true)
    }
}

@Composable
private fun BannerRow(text: String, onDismiss: () -> Unit, error: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (error) Palette.Error else Palette.TextMuted,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "Dismiss") }
    }
}

@Composable
private fun SortItem(label: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = if (selected) Palette.Accent else Palette.Text) },
        trailingIcon = { if (selected) Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = Palette.Accent) },
        onClick = onClick,
    )
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = Palette.Accent,
    selectedLabelColor = Palette.OnAccent,
)
