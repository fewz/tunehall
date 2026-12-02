package app.musicplayer.ui.common

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musicplayer.artwork.ArtworkRepository
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import app.musicplayer.core.model.Song

/** Where covers come from; provided once at the top of the UI. */
val LocalArtwork = staticCompositionLocalOf<ArtworkRepository?> { null }

/**
 * The song's embedded cover art. Shows the coloured initials box while loading or when the file has no cover.
 * [fill] makes it take the whole space given by [modifier] instead of [size].
 */
@Composable
fun SongArt(
    song: Song?,
    fallbackLabel: String,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    fontSize: TextUnit = (size.value / 3).sp,
    fill: Boolean = false,
) {
    val seed = song?.album?.ifBlank { null } ?: fallbackLabel
    val artwork = LocalArtwork.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    // Songs still waiting for their tags get the placeholder; their cover is read once tags are in.
    val usable = song?.takeIf { !it.tagsPending }
    var bitmap by remember(usable?.key, usable?.modified) { mutableStateOf<Bitmap?>(usable?.let { artwork?.peek(it, px) }) }
    LaunchedEffect(usable?.key, usable?.modified) {
        if (usable != null && artwork != null && bitmap == null) bitmap = artwork.bitmap(usable, px)
    }
    val boxModifier = if (fill) modifier.fillMaxSize() else modifier.size(size)
    Crossfade(bitmap, animationSpec = tween(250), modifier = boxModifier.clip(shape), label = "art") { b ->
        if (b != null) {
            Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize()) {
                ArtBox(seed, seed, size, modifier = Modifier.fillMaxSize(), shape = shape, fontSize = fontSize)
            }
        }
    }
}
