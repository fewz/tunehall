package app.musicplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val Background = Color(0xFF0E1014)
    val PlayerBackground = Color(0xFF121826)
    val Surface1 = Color(0xFF151920)
    val Surface2 = Color(0xFF1B1F27)
    val Surface3 = Color(0xFF232A36)
    val Outline = Color(0xFF343A45)
    val Divider = Color(0xFF232831)
    val Text = Color(0xFFECEEF2)
    val TextMuted = Color(0xFF9AA3B2)
    val Accent = Color(0xFF6EE7C8)
    val OnAccent = Color(0xFF0B1F1A)
    val Error = Color(0xFFF28B82)

    /** Flat placeholder artwork colours (from the design). */
    val Art = listOf(
        Color(0xFF2F4B7C), Color(0xFF7A3E48), Color(0xFF3E6B53),
        Color(0xFF7D5F27), Color(0xFF4B3F7A), Color(0xFF2F6B73),
    )
}

private val colors = darkColorScheme(
    primary = Palette.Accent,
    onPrimary = Palette.OnAccent,
    primaryContainer = Palette.Surface3,
    onPrimaryContainer = Palette.Text,
    secondary = Palette.Accent,
    onSecondary = Palette.OnAccent,
    secondaryContainer = Color(0xFF26303A),
    onSecondaryContainer = Palette.Text,
    background = Palette.Background,
    onBackground = Palette.Text,
    surface = Palette.Background,
    onSurface = Palette.Text,
    surfaceVariant = Palette.Surface2,
    onSurfaceVariant = Palette.TextMuted,
    surfaceContainerLowest = Palette.Background,
    surfaceContainerLow = Palette.Surface1,
    surfaceContainer = Palette.Surface2,
    surfaceContainerHigh = Palette.Surface3,
    surfaceContainerHighest = Palette.Surface3,
    outline = Palette.Outline,
    outlineVariant = Palette.Divider,
    error = Palette.Error,
)

@Composable
fun MusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
