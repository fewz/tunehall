package app.musicplayer.ui

import androidx.compose.runtime.staticCompositionLocalOf
import app.musicplayer.core.model.Song

/** Navigation actions any screen or sheet can use without passing callbacks through every layer. */
class NavActions(val openTagEditor: (List<Song>) -> Unit)

val LocalNavActions = staticCompositionLocalOf { NavActions(openTagEditor = {}) }
