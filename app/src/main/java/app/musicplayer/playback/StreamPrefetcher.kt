package app.musicplayer.playback

import android.util.Log
import app.musicplayer.core.fs.BlockCache
import app.musicplayer.core.model.Song
import app.musicplayer.data.SmbSourceConfig
import app.musicplayer.fs.FileSystems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

/**
 * Downloads the playing song (then the next one) into the [BlockCache] in the background, so seeking
 * anywhere in it is instant once the download is done. Only for songs on a network share.
 */
class StreamPrefetcher(
    private val fileSystems: FileSystems,
    private val cache: BlockCache,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null
    @Volatile
    private var keys: List<String> = emptyList()

    /** Caches [songs] in order, starting at [startPositionBytes] in the first one. Replaces any earlier request. */
    fun prefetch(songs: List<Song>, startPositionBytes: Long = 0) {
        val wanted = songs.filter { fileSystems.config(it.sourceId) is SmbSourceConfig }
        val newKeys = wanted.map { it.key + "@" + MediaItems.version(it) }
        // Same songs as the running (or finished) request: nothing new to do.
        if (newKeys == keys && job?.isCancelled == false) return
        job?.cancel()
        keys = newKeys
        if (wanted.isEmpty()) return
        job = scope.launch(Dispatchers.IO) {
            for ((i, song) in wanted.withIndex()) {
                try {
                    fetch(song, if (i == 0) startPositionBytes else 0)
                } catch (e: Exception) {
                    ensureActive()
                    // Network trouble: the player will report it if it matters; stop reading ahead.
                    Log.d(TAG, "Prefetch of ${song.path} stopped: ${e.message}")
                    keys = emptyList() // so the next request tries again
                    return@launch
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        keys = emptyList()
    }

    private suspend fun fetch(song: Song, startPositionBytes: Long) {
        val fs = fileSystems.get(song.sourceId) ?: return
        cache.open(song.key, MediaItems.version(song)) { fs.openReader(song.path) }.use { handle ->
            if (handle.isComplete) return
            val count = handle.blockCount
            val first = (startPositionBytes / cache.blockSize).toInt().coerceIn(0, maxOf(count - 1, 0))
            // From where playback is to the end, then the start (in case the user seeks back).
            for (block in (first until count) + (0 until first)) {
                coroutineContext.ensureActive()
                handle.ensure(block)
            }
        }
    }

    private companion object {
        const val TAG = "StreamPrefetcher"
    }
}
