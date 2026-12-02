package app.musicplayer.stats

import android.content.Context
import app.musicplayer.core.model.Song
import app.musicplayer.core.stats.SongStats
import app.musicplayer.core.stats.StatsFile
import app.musicplayer.core.stats.StatsStore
import app.musicplayer.fs.FileSystems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Favorites and play counts. The truth is `.musicplayer/stats.json` on each source; a copy is kept in
 * app storage so changes made while the share is unreachable are not lost and get merged later.
 */
class StatsRepository(
    context: Context,
    private val fileSystems: FileSystems,
    private val scope: CoroutineScope,
) {
    private val cacheDir = File(context.filesDir, "stats").apply { mkdirs() }
    private val lock = Mutex()
    private val flushJobs = HashMap<String, Job>()

    private val _stats = MutableStateFlow<Map<String, StatsFile>>(emptyMap())
    val stats: StateFlow<Map<String, StatsFile>> = _stats.asStateFlow()

    /** Song keys (`sourceId:path`) of all favorites. */
    val favorites: StateFlow<Set<String>> = _stats
        .map { all -> all.flatMap { (id, s) -> s.favorites.map { "$id:$it" } }.toSet() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    fun statsFor(song: Song): SongStats = _stats.value[song.sourceId]?.get(song.path) ?: SongStats()

    fun load(sourceId: String) = scope.launch {
        val cached = withContext(Dispatchers.IO) { readCache(sourceId) }
        _stats.update { it + (sourceId to (it[sourceId] ?: StatsFile()).mergedWith(cached)) }
        flush(sourceId)
    }

    fun remove(sourceId: String) {
        flushJobs.remove(sourceId)?.cancel()
        _stats.update { it - sourceId }
        File(cacheDir, "$sourceId.json").delete()
    }

    fun toggleFavorite(song: Song) {
        val now = System.currentTimeMillis()
        change(song.sourceId) { it.withFavorite(song.path, !it[song.path].favorite, now) }
    }

    /** Called by the playback service once a song has played long enough to count. */
    fun recordPlay(songKey: String) {
        val sourceId = songKey.substringBefore(':', "")
        val path = songKey.substringAfter(':', "")
        if (sourceId.isEmpty() || path.isEmpty()) return
        val now = System.currentTimeMillis()
        change(sourceId) { it.withPlay(path, now) }
    }

    private fun change(sourceId: String, transform: (StatsFile) -> StatsFile) {
        _stats.update { it + (sourceId to transform(it[sourceId] ?: StatsFile())) }
        scope.launch(Dispatchers.IO) { writeCache(sourceId) }
        flushJobs[sourceId]?.cancel()
        flushJobs[sourceId] = scope.launch {
            delay(FLUSH_DELAY_MS) // batch quick changes into one write over the network
            flush(sourceId)
        }
    }

    private suspend fun flush(sourceId: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val fs = fileSystems.get(sourceId) ?: return@withLock
            val local = _stats.value[sourceId] ?: StatsFile()
            try {
                val merged = StatsStore(fs).saveMerged(local)
                _stats.update { it + (sourceId to merged.mergedWith(it[sourceId] ?: StatsFile())) }
                writeCache(sourceId)
            } catch (_: Exception) {
                // Share unreachable: the local copy is kept and merged on the next change or app start.
            }
        }
    }

    private fun readCache(sourceId: String): StatsFile = runCatching {
        File(cacheDir, "$sourceId.json").takeIf { it.exists() }?.readText()?.let(StatsFile::decode)
    }.getOrNull() ?: StatsFile()

    private fun writeCache(sourceId: String) {
        val stats = _stats.value[sourceId] ?: return
        val file = File(cacheDir, "$sourceId.json")
        val tmp = File(cacheDir, "$sourceId.json.tmp")
        tmp.writeText(StatsFile.encode(stats))
        tmp.renameTo(file)
    }

    companion object {
        private const val FLUSH_DELAY_MS = 5_000L
    }
}
