package app.musicplayer.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.library.LibraryQuery
import app.musicplayer.ui.SongListArgs
import app.musicplayer.ui.common.EmptyState
import app.musicplayer.ui.common.SongRow
import app.musicplayer.ui.common.rememberSongMenu
import app.musicplayer.ui.library.playAllHeader
import app.musicplayer.ui.theme.Palette

/**
 * One search over title, artist, album, genres and tags, narrowed by genre chips (any of them)
 * and tag chips (any or all of them). Runs on the in-memory index, so it works offline.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(container: AppContainer, onOpenSongs: (SongListArgs) -> Unit) {
    val library by container.library.library.collectAsStateWithLifecycle()
    val favorites by container.stats.favorites.collectAsStateWithLifecycle()
    val playerState by container.player.state.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var genres by rememberSaveable { mutableStateOf(listOf<String>()) }
    var tags by rememberSaveable { mutableStateOf(listOf<String>()) }
    var matchAllTags by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    val focus = LocalFocusManager.current
    val openMenu = rememberSongMenu(container, onOpenSongs)

    val active = text.isNotBlank() || genres.isNotEmpty() || tags.isNotEmpty()
    val results = remember(library, text, genres, tags, matchAllTags) {
        if (!active) emptyList()
        else library.query(LibraryQuery(text = text, genres = genres.toSet(), tags = tags.toSet(), matchAllTags = matchAllTags))
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("Search", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text("Songs, artists, albums, genres, tags") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )

        fun toggled(list: List<String>, name: String) =
            if (list.any { it.equals(name, true) }) list.filterNot { it.equals(name, true) } else list + name

        if (library.genres.isNotEmpty() || library.tags.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (library.genres.isNotEmpty()) FilterButton("Genre", genres.size) { sheet = Sheet.Genres }
                if (library.tags.isNotEmpty()) FilterButton("Tags", tags.size) { sheet = Sheet.Tags }
                Spacer(Modifier.weight(1f))
                if (genres.isNotEmpty() || tags.isNotEmpty()) {
                    TextButton(onClick = { genres = emptyList(); tags = emptyList() }) { Text("Clear all") }
                }
            }
        }
        if (genres.isNotEmpty() || tags.isNotEmpty()) {
            FlowRow(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                genres.forEach { g -> ActiveChip(g) { genres = toggled(genres, g) } }
                tags.forEach { t -> ActiveChip("# $t") { tags = toggled(tags, t) } }
                if (tags.size > 1) {
                    Text(
                        if (matchAllTags) "Tags: match all" else "Tags: match any",
                        fontSize = 12.sp, color = Palette.TextMuted, modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }

        when (sheet) {
            Sheet.Genres -> FilterSheet(
                title = "Genres",
                noun = "genres",
                items = library.genres,
                selected = genres,
                resultCount = results.size,
                onToggle = { genres = toggled(genres, it) },
                onClear = { genres = emptyList() },
                onDismiss = { sheet = null },
            )
            Sheet.Tags -> FilterSheet(
                title = "Tags",
                noun = "tags",
                items = library.tags,
                selected = tags,
                resultCount = results.size,
                onToggle = { tags = toggled(tags, it) },
                onClear = { tags = emptyList() },
                onDismiss = { sheet = null },
                prefix = "# ",
                headerExtra = {
                    SingleChoiceSegmentedButtonRow {
                        SegmentedButton(!matchAllTags, { matchAllTags = false }, SegmentedButtonDefaults.itemShape(0, 2), icon = {}) { Text("Any", fontSize = 12.sp) }
                        SegmentedButton(matchAllTags, { matchAllTags = true }, SegmentedButtonDefaults.itemShape(1, 2), icon = {}) { Text("All", fontSize = 12.sp) }
                    }
                },
            )
            null -> Unit
        }

        when {
            !active -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState("Find anything", "Type to search, or pick genres and tags to build a mix.")
            }
            results.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState("No matches", "Try fewer filters, or switch tags to \"Any\".")
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                playAllHeader(container, results)
                itemsIndexed(results, key = { _, s -> s.key }) { i, song ->
                    SongRow(
                        song,
                        onClick = { container.player.playSongs(results, i) },
                        playing = song.key == playerState.currentKey,
                        favorite = song.key in favorites,
                        onMore = { openMenu(song) },
                    )
                }
            }
        }
    }
}

private enum class Sheet { Genres, Tags }

/** Opens a filter sheet; filled in with the count once something is picked. */
@Composable
private fun FilterButton(label: String, count: Int, onClick: () -> Unit) {
    FilterChip(
        selected = count > 0,
        onClick = onClick,
        label = { Text(if (count > 0) "$label · $count" else label) },
        trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp)) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = Palette.Accent,
            selectedLabelColor = Palette.OnAccent,
            selectedTrailingIconColor = Palette.OnAccent,
        ),
    )
}

/** A picked genre or tag; tapping it removes it. */
@Composable
private fun ActiveChip(label: String, onRemove: () -> Unit) {
    InputChip(
        selected = true,
        onClick = onRemove,
        label = { Text(label) },
        trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Remove $label", modifier = Modifier.size(16.dp)) },
        colors = InputChipDefaults.inputChipColors(selectedContainerColor = Palette.Surface3),
    )
}
