package app.musicplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.ui.common.SongArt
import app.musicplayer.ui.common.formatDuration
import app.musicplayer.ui.theme.Palette
import kotlin.math.roundToInt

private val RowHeight = 64.dp

/** The play queue: tap to jump, drag the handle to reorder, × to remove. */
@Composable
fun QueueScreen(container: AppContainer, onBack: () -> Unit) {
    val queue by container.player.queue.collectAsStateWithLifecycle()
    val library by container.library.library.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val rowPx = with(LocalDensity.current) { RowHeight.toPx() }

    var dragging by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        if (queue.current > 0) listState.scrollToItem((queue.current - 1).coerceAtLeast(0))
    }

    Column(Modifier.fillMaxSize().background(Palette.Background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Column(Modifier.weight(1f)) {
                Text("Queue", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                val upcoming = (queue.keys.size - queue.current - 1).coerceAtLeast(0)
                Text("${queue.keys.size} songs · $upcoming up next", fontSize = 12.sp, color = Palette.TextMuted)
            }
            TextButton(onClick = container.player::clearUpcoming, enabled = queue.current < queue.keys.lastIndex) { Text("Clear up next") }
        }

        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(queue.keys, key = { i, k -> "$i/$k" }) { index, key ->
                val song = library.find(key)
                val isDragged = index == dragging
                // While dragging, rows between the start and the target slide out of the way.
                val target = if (dragging >= 0) (dragging + (dragOffset / rowPx).roundToInt()).coerceIn(0, queue.keys.lastIndex) else -1
                val shift = when {
                    dragging < 0 || isDragged -> 0f
                    index in (dragging + 1)..target -> -rowPx
                    index in target until dragging -> rowPx
                    else -> 0f
                }
                Row(
                    Modifier
                        .zIndex(if (isDragged) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragged) dragOffset else shift }
                        .fillMaxWidth()
                        .height(RowHeight)
                        .background(
                            when {
                                isDragged -> Palette.Surface3
                                index == queue.current -> Palette.Surface2
                                else -> Palette.Background
                            }
                        )
                        .clickable { container.player.skipTo(index) }
                        .padding(start = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .padding(start = 8.dp)
                            .pointerInput(index, queue.keys.size) {
                                detectDragGestures(
                                    onDragStart = { dragging = index; dragOffset = 0f },
                                    onDrag = { change, amount -> change.consume(); dragOffset += amount.y },
                                    onDragEnd = {
                                        val to = (dragging + (dragOffset / rowPx).roundToInt()).coerceIn(0, queue.keys.lastIndex)
                                        if (to != dragging) container.player.move(dragging, to)
                                        dragging = -1; dragOffset = 0f
                                    },
                                    onDragCancel = { dragging = -1; dragOffset = 0f },
                                )
                            },
                    ) { Icon(Icons.Rounded.DragHandle, contentDescription = "Drag to reorder", tint = Palette.TextMuted) }
                    val title = song?.title ?: key.substringAfterLast('/')
                    SongArt(song, title, 44.dp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            color = if (index == queue.current) Palette.Accent else Palette.Text,
                            fontWeight = if (index == queue.current) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(song?.artist?.ifBlank { null }, song?.durationMs?.takeIf { it > 0 }?.let(::formatDuration)).joinToString(" · "),
                            fontSize = 12.sp, color = Palette.TextMuted, maxLines = 1,
                        )
                    }
                    if (index != queue.current) {
                        IconButton(onClick = { container.player.removeAt(index) }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove from queue", tint = Palette.TextMuted)
                        }
                    }
                }
            }
        }
    }
}
