package app.musicplayer.ui.lyrics

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.fs.FsPaths
import app.musicplayer.core.lyrics.LoadedLyrics
import app.musicplayer.core.lyrics.Lyrics
import app.musicplayer.core.lyrics.LyricsOrigin
import app.musicplayer.core.lyrics.Romaji
import app.musicplayer.lyrics.LyricsState
import app.musicplayer.playback.PlayerState
import app.musicplayer.ui.common.formatDuration
import app.musicplayer.ui.theme.Palette
import kotlinx.coroutines.delay

/** Full-screen lyrics for the playing song: synced lines follow playback; tap a line to jump there. */
@Composable
fun LyricsScreen(container: AppContainer, onClose: () -> Unit, onSearch: () -> Unit, onEdit: () -> Unit) {
    val player by container.player.state.collectAsStateWithLifecycle()
    val library by container.library.library.collectAsStateWithLifecycle()
    val lyricsState by container.lyrics.state.collectAsStateWithLifecycle()
    val song = player.currentKey?.let(library::find)
    val romajiOn by container.settings.lyricsRomaji.collectAsStateWithLifecycle()

    LaunchedEffect(song?.key) { container.lyrics.loadFor(song) }

    val shown = (lyricsState as? LyricsState.Found)?.takeIf { it.songKey == song?.key }?.loaded?.lyrics
    val japanese = remember(shown) { shown != null && Romaji.isJapanese(shown) }
    val romaji by produceState<RomajiUi>(RomajiUi.Off, shown, romajiOn, japanese) {
        if (shown == null || !romajiOn || !japanese) {
            value = RomajiUi.Off
            return@produceState
        }
        value = RomajiUi.Loading
        value = container.lyrics.romaji(shown).fold({ RomajiUi.Ready(shown, it) }, { RomajiUi.Failed })
    }

    // Smooth position between the player's 500 ms updates.
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(player.isPlaying) {
        while (player.isPlaying) {
            now = SystemClock.elapsedRealtime()
            delay(100)
        }
        now = SystemClock.elapsedRealtime()
    }
    val position = player.positionAt(now)

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.PlayerBackground)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close lyrics") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(player.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(player.artist, fontSize = 12.sp, color = Palette.TextMuted, maxLines = 1)
            }
            if (japanese) {
                IconButton(onClick = { container.settings.setLyricsRomaji(!romajiOn) }) {
                    if (romaji == RomajiUi.Loading) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = Palette.Accent, strokeWidth = 2.dp)
                    } else {
                        Icon(
                            Icons.Rounded.Translate,
                            contentDescription = if (romajiOn) "Show original lyrics" else "Show romaji",
                            tint = if (romajiOn) Palette.Accent else LocalContentColor.current,
                        )
                    }
                }
            }
            IconButton(onClick = { container.lyrics.loadFor(song, force = true) }, enabled = song != null) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reload lyrics")
            }
            IconButton(onClick = onEdit, enabled = song != null && lyricsState !is LyricsState.Loading) {
                Icon(Icons.Rounded.Edit, contentDescription = "Edit lyrics")
            }
        }

        (lyricsState as? LyricsState.Found)?.takeIf { it.songKey == song?.key }?.let { found ->
            Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                Text(
                    originLabel(found.loaded) + if (romaji == RomajiUi.Failed) " · couldn't make romaji" else "",
                    fontSize = 12.sp,
                    color = Palette.Text.copy(alpha = 0.8f),
                    modifier = Modifier.background(Palette.Surface2, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val state = lyricsState.takeIf { it.songKey == song?.key }
            when {
                song == null -> Message("Nothing playing", "Start a song to see its lyrics.")
                state == null || state is LyricsState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Palette.Accent)
                }
                state is LyricsState.Found -> LyricsLines(
                    state.loaded,
                    (romaji as? RomajiUi.Ready)?.takeIf { it.lyrics == state.loaded.lyrics }?.lines,
                    position,
                ) { container.player.seekTo(it) }
                state is LyricsState.NotFound -> Message(
                    "No lyrics found",
                    if (state.offline) "Online lookup is off in Settings. You can still search manually."
                    else "There's no .lrc file, nothing in the tags, and no match on LRCLIB.",
                )
                state is LyricsState.Failed -> Message("Couldn't load lyrics", (state as LyricsState.Failed).message)
            }
        }

        Progress(player, position)

        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onSearch, enabled = song != null) {
                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Search lyrics", fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = container.player::previous) { Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous") }
                FilledIconButton(
                    onClick = container.player::togglePlay,
                    modifier = Modifier.size(56.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Palette.Accent, contentColor = Palette.OnAccent),
                ) {
                    Icon(
                        if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (player.isPlaying) "Pause" else "Play",
                    )
                }
                IconButton(onClick = container.player::next) { Icon(Icons.Rounded.SkipNext, contentDescription = "Next") }
            }
        }
    }
}

private sealed interface RomajiUi {
    data object Off : RomajiUi
    data object Loading : RomajiUi
    data object Failed : RomajiUi
    data class Ready(val lyrics: Lyrics, val lines: List<String>) : RomajiUi
}

private fun originLabel(loaded: LoadedLyrics): String {
    val kind = if (loaded.lyrics.synced) "Synced" else "Plain"
    val file = loaded.lrcPath?.let { FsPaths.name(it) }
    return when (loaded.origin) {
        LyricsOrigin.File -> "$kind · $file"
        LyricsOrigin.Embedded -> "$kind · from the file's tags"
        LyricsOrigin.LrcLib -> if (file != null) "$kind · LRCLIB · saved as $file" else "$kind · LRCLIB · not saved"
    }
}

@Composable
private fun LyricsLines(loaded: LoadedLyrics, romaji: List<String>?, positionMs: Long, onSeek: (Long) -> Unit) {
    val lyrics = loaded.lyrics
    // Romaji takes the main line; the original goes small underneath. Lines without Japanese show once.
    fun romajiFor(i: Int, text: String) = romaji?.getOrNull(i)?.takeIf { it.isNotBlank() && it != text }
    val active = lyrics.indexAt(positionMs)
    val listState = rememberLazyListState()
    // After the user scrolls by hand, leave the list alone for a few seconds.
    var userScrolledAt by remember { mutableLongStateOf(0L) }
    var autoScrolling by remember { mutableStateOf(false) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && !autoScrolling) userScrolledAt = SystemClock.elapsedRealtime()
    }
    LaunchedEffect(active, lyrics) {
        if (!lyrics.synced || active < 0) return@LaunchedEffect
        if (SystemClock.elapsedRealtime() - userScrolledAt < 4_000) return@LaunchedEffect
        autoScrolling = true
        try {
            listState.animateScrollToItem(active)
        } finally {
            autoScrolling = false
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Padding puts the active line about a third of the way down, with room to scroll past the last line.
        val top = if (lyrics.synced) maxHeight * 0.3f else 24.dp
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = top, bottom = maxHeight * 0.5f),
        ) {
            itemsIndexed(lyrics.lines) { i, line ->
                val roman = romajiFor(i, line.text)
                if (!lyrics.synced) {
                    Column(Modifier.padding(vertical = 3.dp)) {
                        Text(
                            roman ?: line.text.ifEmpty { " " },
                            fontSize = 20.sp,
                            lineHeight = 28.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (roman != null) Text(line.text, fontSize = 14.sp, lineHeight = 20.sp, color = Palette.TextMuted)
                    }
                    return@itemsIndexed
                }
                val isActive = i == active
                val color by animateColorAsState(
                    when {
                        isActive -> Palette.Text
                        i < active -> Palette.TextMuted.copy(alpha = 0.55f)
                        else -> Palette.TextMuted
                    },
                    label = "lyric-color",
                )
                val scale by animateFloatAsState(if (isActive) 1f else 0.88f, label = "lyric-scale")
                if (line.text.isEmpty()) {
                    // Instrumental gap: a short spacer with a dot so the timing is still visible.
                    Text("•  •  •", color = color, fontSize = 18.sp, modifier = Modifier.padding(vertical = 10.dp))
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                            }
                            .clickable {
                                userScrolledAt = 0
                                onSeek((line.timeMs - lyrics.offsetMs).coerceAtLeast(0))
                            }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(roman ?: line.text, color = color, fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                        if (roman != null) {
                            Text(
                                line.text,
                                color = color.copy(alpha = color.alpha * 0.7f),
                                fontSize = 16.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Progress(player: PlayerState, positionMs: Long) {
    Column(Modifier.padding(horizontal = 24.dp)) {
        val fraction = if (player.durationMs > 0) (positionMs.toFloat() / player.durationMs).coerceIn(0f, 1f) else 0f
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(4.dp),
            color = Palette.Accent,
            trackColor = Palette.Surface3,
            drawStopIndicator = {},
        )
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(formatDuration(positionMs), style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted, modifier = Modifier.weight(1f))
            Text(formatDuration(player.durationMs), style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
        }
    }
}

@Composable
private fun Message(title: String, body: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Palette.TextMuted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
}
