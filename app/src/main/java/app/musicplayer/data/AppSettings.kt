package app.musicplayer.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Small on/off preferences. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    private val _lyricsOnline = MutableStateFlow(prefs.getBoolean(KEY_LYRICS_ONLINE, true))
    /** Look up lyrics on LRCLIB when a song has none locally. */
    val lyricsOnline: StateFlow<Boolean> = _lyricsOnline.asStateFlow()

    private val _lyricsAutoSave = MutableStateFlow(prefs.getBoolean(KEY_LYRICS_AUTOSAVE, true))
    /** Save lyrics found online as `Song.lrc` next to the song. */
    val lyricsAutoSave: StateFlow<Boolean> = _lyricsAutoSave.asStateFlow()

    private val _lyricsRomaji = MutableStateFlow(prefs.getBoolean(KEY_LYRICS_ROMAJI, false))
    /** Show Japanese lyrics as romaji (with the original under each line). */
    val lyricsRomaji: StateFlow<Boolean> = _lyricsRomaji.asStateFlow()

    fun setLyricsRomaji(on: Boolean) {
        prefs.edit().putBoolean(KEY_LYRICS_ROMAJI, on).apply()
        _lyricsRomaji.value = on
    }

    fun setLyricsOnline(on: Boolean) {
        prefs.edit().putBoolean(KEY_LYRICS_ONLINE, on).apply()
        _lyricsOnline.value = on
    }

    fun setLyricsAutoSave(on: Boolean) {
        prefs.edit().putBoolean(KEY_LYRICS_AUTOSAVE, on).apply()
        _lyricsAutoSave.value = on
    }

    private companion object {
        const val KEY_LYRICS_ONLINE = "lyrics_online"
        const val KEY_LYRICS_AUTOSAVE = "lyrics_autosave"
        const val KEY_LYRICS_ROMAJI = "lyrics_romaji"
    }
}
