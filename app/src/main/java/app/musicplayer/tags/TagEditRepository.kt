package app.musicplayer.tags

import android.util.Log
import app.musicplayer.core.fs.FriendlyErrors
import app.musicplayer.core.library.Library
import app.musicplayer.core.model.Song
import app.musicplayer.core.model.SongTags
import app.musicplayer.core.fs.FileEntry
import app.musicplayer.core.tags.BatchEdit
import app.musicplayer.fs.FileSystems
import app.musicplayer.library.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Outcome of one save job: how many songs were saved, and why the others failed (file name to reason). */
data class TagSaveResult(val saved: Int, val failures: List<Pair<String, String>>)

/** Progress of the tag write queue. */
data class TagWriteState(val done: Int = 0, val total: Int = 0, val current: String? = null) {
    val running: Boolean get() = done < total
}

/**
 * Background queue for tag writes. Jobs run one at a time (each copies a whole song over the network),
 * keep running when the editor is closed, and update the library index as each song is saved.
 */
class TagEditRepository(
    private val writer: TagWriter,
    private val reader: TagLibTagReader,
    private val fileSystems: FileSystems,
    private val library: LibraryRepository,
    private val scope: CoroutineScope,
    /** Called with a song's key after its file may have been rewritten (drops it from the stream cache). */
    private val onFileWritten: (String) -> Unit = {},
) {
    private val queueLock = Mutex()
    private val _state = MutableStateFlow(TagWriteState())
    val state: StateFlow<TagWriteState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** Songs picked for the editor (kept here because a long list doesn't fit in a navigation route). */
    var selection: List<String> = emptyList()

    /** Fresh tags and cover straight from the file (the index doesn't keep composer or covers). */
    suspend fun readFromFile(song: Song): Pair<SongTags, ByteArray?> = withContext(Dispatchers.IO) {
        val fs = fileSystems.get(song.sourceId) ?: error("Source is not available")
        val entry = FileEntry(song.path, song.fileName, false, song.size, song.modified)
        val tags = reader.read(fs, entry)
        val cover = runCatching { reader.frontCover(fs, song.path)?.data }.getOrNull()
        tags to cover
    }

    /**
     * Adds a job to the queue. [lyrics] (when set) is embedded in the file as well.
     * [notify] is asked at the end whether to post the result as a snackbar (false while a screen shows it itself).
     */
    fun enqueue(
        songs: List<Song>,
        edit: BatchEdit,
        cover: CoverChange? = null,
        lyrics: String? = null,
        notify: () -> Boolean = { true },
        onDone: (TagSaveResult) -> Unit = {},
    ) {
        if (songs.isEmpty() || (edit.isEmpty && cover == null && lyrics == null)) return
        _state.update { it.copy(total = it.total + songs.size) }
        scope.launch(Dispatchers.IO) {
            queueLock.withLock {
                val failures = ArrayList<Pair<String, String>>()
                for (song in songs) {
                    _state.update { it.copy(current = song.title) }
                    // Use the latest index entry: an earlier job may have just changed this song.
                    val latest = library.library.value.find(song.key) ?: song
                    try {
                        val fs = fileSystems.get(latest.sourceId) ?: error("Source is not available")
                        val saved = writer.write(fs, latest, edit.forSong(latest), cover, lyrics)
                        library.updateSong(saved)
                    } catch (e: Exception) {
                        Log.w(TAG, "Couldn't save tags of ${latest.path}", e)
                        failures += latest.fileName to FriendlyErrors.describe(e)
                    } finally {
                        onFileWritten(latest.key)
                    }
                    _state.update { it.copy(done = it.done + 1) }
                }
                // Queue empty: reset the counters for the next batch.
                _state.update { s -> if (s.done >= s.total) TagWriteState() else s.copy(current = null) }
                val result = TagSaveResult(songs.size - failures.size, failures)
                withContext(Dispatchers.Main) {
                    if (notify()) {
                        val ok = result.saved
                        _messages.tryEmit(
                            when {
                                failures.isEmpty() -> "Saved tags of $ok song${if (ok == 1) "" else "s"}"
                                songs.size == 1 -> "Couldn't save ${failures[0].first}: ${failures[0].second}"
                                else -> "Saved $ok of ${songs.size} songs; ${failures.size} failed (${failures[0].second})"
                            },
                        )
                    }
                    onDone(result)
                }
            }
        }
    }

    /** Songs for the current [selection], from the index. */
    fun selectedSongs(library: Library): List<Song> = selection.mapNotNull(library::find)

    private companion object {
        const val TAG = "TagEdit"
    }
}
