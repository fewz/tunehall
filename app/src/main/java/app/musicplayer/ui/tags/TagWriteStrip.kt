package app.musicplayer.ui.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musicplayer.tags.TagWriteState
import app.musicplayer.ui.theme.Palette

/** Thin "Saving tags 3 of 12" bar shown above the mini player while the write queue runs. */
@Composable
fun TagWriteStrip(state: TagWriteState) {
    Column(Modifier.fillMaxWidth().background(Palette.Surface1).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(
            "Saving tags ${state.done + 1} of ${state.total}" + (state.current?.let { " · $it" } ?: ""),
            fontSize = 12.sp,
            color = Palette.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LinearProgressIndicator(
            progress = { if (state.total > 0) state.done.toFloat() / state.total else 0f },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            color = Palette.Accent,
            trackColor = Palette.Surface3,
            drawStopIndicator = {},
        )
    }
}
