package app.musicplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import app.musicplayer.AppContainer
import app.musicplayer.core.tags.ReplayGainMode
import app.musicplayer.playback.PlayerState
import app.musicplayer.playback.SleepTimer
import app.musicplayer.ui.common.ArtBox
import app.musicplayer.ui.common.SongArt
import app.musicplayer.ui.LocalNavActions
import app.musicplayer.ui.common.formatDuration
import app.musicplayer.ui.theme.Palette

@Composable
fun MiniPlayer(
    state: PlayerState,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    art: @Composable () -> Unit = { ArtBox(state.album.ifBlank { state.title }, state.album.ifBlank { state.title }, 44.dp) },
) {
    Surface(
        color = Palette.Surface2,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth(),
    ) {
        Column {
            val progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                trackColor = Palette.Outline,
                drawStopIndicator = {},
            )
            Row(Modifier.padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clickable(onClick = onOpen),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    art()
                    Column {
                        Text(state.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(state.artist, style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted, maxLines = 1)
                    }
                }
                IconButton(onClick = onTogglePlay) {
                    Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (state.isPlaying) "Pause" else "Play")
                }
                IconButton(onClick = onNext) { Icon(Icons.Rounded.SkipNext, contentDescription = "Next") }
            }
        }
    }
}

@Composable
fun NowPlayingScreen(
    container: AppContainer,
    onClose: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSound: () -> Unit,
) {
    val state by container.player.state.collectAsStateWithLifecycle()
    val library by container.library.library.collectAsStateWithLifecycle()
    val song = state.currentKey?.let(library::find)
    val source = song?.let { s -> container.sources.value.firstOrNull { it.id == s.sourceId } }

    // While dragging the slider, show the drag position instead of the live one.
    var dragPosition by remember { mutableStateOf<Float?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.PlayerBackground)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close player") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("PLAYING FROM", fontSize = 11.sp, letterSpacing = 1.2.sp, color = Palette.TextMuted, fontWeight = FontWeight.SemiBold)
                Text(state.album.ifBlank { source?.name.orEmpty() }, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            val favorites by container.stats.favorites.collectAsStateWithLifecycle()
            val isFavorite = song != null && song.key in favorites
            IconButton(onClick = { song?.let(container.stats::toggleFavorite) }, enabled = song != null) {
                Icon(
                    if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                    tint = if (isFavorite) Palette.Accent else Palette.Text,
                )
            }
        }

        Box(Modifier.padding(horizontal = 24.dp, vertical = 14.dp).fillMaxWidth().aspectRatio(1f).clickable(enabled = state.hasMedia, onClick = onOpenLyrics)) {
            SongArt(
                song, state.album.ifBlank { state.title }, 340.dp,
                shape = RoundedCornerShape(18.dp),
                fontSize = 72.sp,
                fill = true,
            )
        }

        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(state.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(state.artist, fontSize = 15.sp, color = Palette.TextMuted)
            if (song != null && (song.genres.isNotEmpty() || song.tags.isNotEmpty())) {
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    song.genres.forEach { Chip(it, filled = true) }
                    song.tags.forEach { Chip("# $it", filled = false) }
                }
            }
        }

        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            val duration = state.durationMs.coerceAtLeast(1)
            val shown = dragPosition ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
            Slider(
                value = shown,
                onValueChange = { dragPosition = it },
                onValueChangeFinished = {
                    dragPosition?.let { container.player.seekTo((it * duration).toLong()) }
                    dragPosition = null
                },
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                Text(formatDuration((shown * duration).toLong()), style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted, modifier = Modifier.weight(1f))
                Text(formatDuration(state.durationMs), style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = container.player::toggleShuffle) {
                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = if (state.shuffle) Palette.Accent else Palette.TextMuted)
            }
            IconButton(onClick = container.player::previous, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(32.dp))
            }
            FilledIconButton(
                onClick = container.player::togglePlay,
                modifier = Modifier.size(76.dp),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Palette.Accent, contentColor = Palette.OnAccent),
            ) {
                Icon(
                    if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(36.dp),
                )
            }
            IconButton(onClick = container.player::next, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(32.dp))
            }
            IconButton(onClick = container.player::cycleRepeat) {
                Icon(
                    if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = when (state.repeatMode) {
                        Player.REPEAT_MODE_ONE -> "Repeat one"
                        Player.REPEAT_MODE_ALL -> "Repeat all"
                        else -> "Repeat off"
                    },
                    tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) Palette.TextMuted else Palette.Accent,
                )
            }
        }

        val sleep by container.sleepTimer.timer.collectAsStateWithLifecycle()
        val audio by container.audioSettings.config.collectAsStateWithLifecycle()
        var sleepDialog by remember { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            PlayerAction(Icons.Rounded.Lyrics, "Lyrics", enabled = state.hasMedia, onClick = onOpenLyrics)
            PlayerAction(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", enabled = state.hasMedia, onClick = onOpenQueue)
            PlayerAction(
                Icons.Rounded.Bedtime,
                sleepLabel(sleep),
                active = sleep != SleepTimer.Off,
                onClick = { sleepDialog = true },
            )
            PlayerAction(
                Icons.Rounded.GraphicEq,
                if (audio.speed != 1f) "%.2g×".format(audio.speed) else "Sound",
                active = audio.eqEnabled || audio.speed != 1f || audio.replayGain != ReplayGainMode.Off,
                onClick = onOpenSound,
            )
            val nav = LocalNavActions.current
            PlayerAction(
                Icons.Rounded.Sell,
                "Edit tags",
                enabled = song != null && !song.tagsPending,
                onClick = { song?.let { nav.openTagEditor(listOf(it)) } },
            )
        }
        if (sleepDialog) SleepTimerDialog(container, onDismiss = { sleepDialog = false })

        val info = listOfNotNull(
            song?.fileName?.substringAfterLast('.', "")?.uppercase()?.takeIf { it.isNotEmpty() },
            source?.name,
        ).joinToString(" · ")
        if (info.isNotEmpty()) {
            Text(info, style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        }
        if (state.isBuffering) {
            Text("Buffering…", style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        state.error?.let { err ->
            Text(
                "Playback error: $err",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(16.dp).clickable { container.player.clearError() },
            )
        }
    }
}

@Composable
private fun Chip(text: String, filled: Boolean) {
    val shape = RoundedCornerShape(12.dp)
    Text(
        text,
        fontSize = 12.sp,
        color = Color(0xFFC9CFD9),
        modifier = (if (filled) Modifier.background(Color(0xFF1F2737), shape) else Modifier.border(1.dp, Color(0xFF343E52), shape))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun PlayerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val tint = when {
            !enabled -> Palette.TextMuted.copy(alpha = 0.5f)
            active -> Palette.Accent
            else -> Palette.Text
        }
        Icon(icon, contentDescription = null, tint = tint)
        Text(label, fontSize = 11.sp, color = if (active) Palette.Accent else Palette.TextMuted, modifier = Modifier.padding(top = 2.dp))
    }
}

private fun sleepLabel(timer: SleepTimer): String = when (timer) {
    SleepTimer.Off -> "Sleep"
    SleepTimer.EndOfSong -> "End of song"
    is SleepTimer.At -> {
        val min = (timer.remainingMs + 59_999) / 60_000
        if (min >= 60) "${min / 60}h ${min % 60}m" else "$min min"
    }
}

@Composable
private fun SleepTimerDialog(container: app.musicplayer.AppContainer, onDismiss: () -> Unit) {
    val timer by container.sleepTimer.timer.collectAsStateWithLifecycle()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep timer") },
        text = {
            Column {
                if (timer != SleepTimer.Off) {
                    Text("Now: ${sleepLabel(timer)}. Music fades out over the last 15 seconds.", fontSize = 13.sp, color = Palette.TextMuted, modifier = Modifier.padding(bottom = 8.dp))
                }
                listOf(15, 30, 45, 60, 90).forEach { m ->
                    Text(
                        "$m minutes",
                        modifier = Modifier.fillMaxWidth().clickable { container.sleepTimer.startMinutes(m); onDismiss() }.padding(vertical = 12.dp),
                    )
                }
                Text(
                    "End of this song",
                    modifier = Modifier.fillMaxWidth().clickable { container.sleepTimer.endOfSong(); onDismiss() }.padding(vertical = 12.dp),
                )
            }
        },
        confirmButton = {
            if (timer != SleepTimer.Off) {
                androidx.compose.material3.TextButton(onClick = { container.sleepTimer.cancel(); onDismiss() }) { Text("Turn off") }
            }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
