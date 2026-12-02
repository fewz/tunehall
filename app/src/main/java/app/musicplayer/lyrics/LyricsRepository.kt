package app.musicplayer.lyrics

import app.musicplayer.core.lyrics.LoadedLyrics
import app.musicplayer.core.lyrics.Lrc
import app.musicplayer.core.lyrics.LrcLibClient
import app.musicplayer.core.lyrics.LrcLibTrack
import app.musicplayer.core.lyrics.LyricsLoader
import app.musicplayer.core.lyrics.LyricsOrigin
import app.musicplayer.core.lyrics.LyricsResult
import app.musicplayer.core.lyrics.Lyrics
import app.musicplayer.core.lyrics.Romanizer
import app.musicplayer.core.lyrics.lrcText
import app.musicplayer.core.model.Song
import app.musicplayer.data.AppSettings
import app.musicplayer.fs.FileSystems
import app.musicplayer.library.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface LyricsState {
    val songKey: String?

    data object None : LyricsState { override val songKey: String? = null }
    data class Loading(override val songKey: String) : LyricsState
    data class Found(override val songKey: String, val loaded: LoadedLyrics) : LyricsState
    data class NotFound(override val songKey: String, val offline: Boolean) : LyricsState
    data class Failed(override val songKey: String, val message: String) : LyricsState
}

/** Lyrics for the song on screen, with a small in-memory cache so going back and forth is instant. */
class LyricsRepository(
    private val loader: LyricsLoader,
    private val lrcLib: LrcLibClient,
    private val fileSystems: FileSystems,
    private val library: LibraryRepository,
    private val settings: AppSettings,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<LyricsState>(LyricsState.None)
    val state: StateFlow<LyricsState> = _state.asStateFlow()

    private val cache = object : LinkedHashMap<String, LyricsState>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsState>?) = size > 40
    }
    private var job: Job? = null

    private val romanizer = Romanizer()
    private val romajiCache = object : LinkedHashMap<Lyrics, List<String>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Lyrics, List<String>>?) = size > 8
    }

    /**
     * Romaji for each line of [lyrics] (same order and count). Cached by content, so edited
     * or replaced lyrics get fresh romaji. The first call loads the dictionary (about a second).
     */
    suspend fun romaji(lyrics: Lyrics): Result<List<String>> = withContext(Dispatchers.Default) {
        synchronized(romajiCache) { romajiCache[lyrics] }?.let { return@withContext Result.success(it) }
        runCatching { romanizer.romanize(lyrics) }
            .onSuccess { synchronized(romajiCache) { romajiCache[lyrics] = it } }
    }

    fun loadFor(song: Song?, force: Boolean = false) {
        if (song == null) {
            job?.cancel()
            _state.value = LyricsState.None
            return
        }
        if (!force) {
            if (_state.value.songKey == song.key && _state.value !is LyricsState.Failed) return
            synchronized(cache) { cache[song.key] }?.let { _state.value = it; return }
        }
        job?.cancel()
        _state.value = LyricsState.Loading(song.key)
        job = scope.launch {
            val result = withContext(Dispatchers.IO) {
                val fs = fileSystems.get(song.sourceId) ?: return@withContext LyricsResult.Failed("Source is not available")
                loader.load(song, fs, settings.lyricsOnline.value, settings.lyricsAutoSave.value, force)
            }
            val state = when (result) {
                is LyricsResult.Found -> {
                    if (result.loaded.origin == LyricsOrigin.LrcLib && result.loaded.lrcPath != null) markHasLrc(song)
                    LyricsState.Found(song.key, result.loaded)
                }
                is LyricsResult.NotFound -> LyricsState.NotFound(song.key, result.offline)
                is LyricsResult.Failed -> LyricsState.Failed(song.key, result.message)
            }
            if (state !is LyricsState.Failed) synchronized(cache) { cache[song.key] = state }
            if (_state.value.songKey == song.key) _state.value = state
        }
    }

    /** Manual LRCLIB search. Throws on network errors. */
    suspend fun search(title: String, artist: String): List<LrcLibTrack> = withContext(Dispatchers.IO) {
        lrcLib.search(title.trim(), artist.trim().ifBlank { null })
            .filter { it.toLyrics() != null }
            .sortedBy { it.syncedLyrics.isNullOrBlank() }
    }

    /** Uses a search result for [song]: saves it as `Song.lrc` (the user picked it, so it is always saved). */
    suspend fun apply(song: Song, track: LrcLibTrack): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val lyrics = track.toLyrics() ?: error("This result has no lyrics")
            val fs = fileSystems.get(song.sourceId) ?: error("Source is not available")
            val path = loader.save(song, fs, track.lrcText())
            markHasLrc(song)
            val state = LyricsState.Found(song.key, LoadedLyrics(lyrics, LyricsOrigin.LrcLib, path))
            synchronized(cache) { cache[song.key] = state }
            if (_state.value.songKey == song.key) _state.value = state
            path
        }
    }

    /** Saves edited lyrics as `Song.lrc` (from the editor). */
    suspend fun saveText(song: Song, text: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val fs = fileSystems.get(song.sourceId) ?: error("Source is not available")
            val path = loader.save(song, fs, text)
            markHasLrc(song)
            val lyrics = Lrc.parse(text)
            val state = LyricsState.Found(song.key, LoadedLyrics(lyrics, LyricsOrigin.File, path, text))
            synchronized(cache) { cache[song.key] = state }
            if (_state.value.songKey == song.key) _state.value = state
            path
        }
    }

    /** What the editor starts from: the stored text if there is one, otherwise the shown lyrics. */
    fun currentText(songKey: String): String? {
        val found = (_state.value as? LyricsState.Found)?.takeIf { it.songKey == songKey } ?: return null
        return found.loaded.rawText ?: Lrc.format(found.loaded.lyrics)
    }

    private fun markHasLrc(song: Song) {
        if (!song.hasLrc) library.updateSong(song.copy(hasLrc = true))
    }
}
