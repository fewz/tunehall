package app.musicplayer.library

import app.musicplayer.core.fs.FriendlyErrors
import app.musicplayer.core.library.IndexStore
import app.musicplayer.core.library.Library
import app.musicplayer.core.library.LibraryIndex
import app.musicplayer.core.library.LibraryScanner
import app.musicplayer.core.model.Song
import app.musicplayer.fs.FileSystems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

sealed interface ScanState {
    data object Idle : ScanState
    data class Scanning(val sourceName: String, val filesFound: Int, val tagsRead: Int, val tagsToRead: Int) : ScanState
    data class Done(val sourceName: String, val songs: Int, val added: Int, val updated: Int, val removed: Int, val failed: Int) : ScanState
    data class Failed(val sourceName: String, val message: String) : ScanState
}

/** Loads the index on start, rescans sources and saves the index after each scan. */
class LibraryRepository(
    private val indexStore: IndexStore,
    private val fileSystems: FileSystems,
    private val scanner: LibraryScanner,
    private val scope: CoroutineScope,
) {
    private val index = MutableStateFlow(LibraryIndex())
    private val loaded = Job()
    private val scanLock = Mutex()

    val library: StateFlow<Library> = index.map { Library(it.allSongs) }
        .stateIn(scope, SharingStarted.Eagerly, Library(emptyList()))

    private val _scanState = MutableStateFlow<ScanState>(ScanState.Idle)
    val scanState: StateFlow<ScanState> = _scanState.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            index.value = indexStore.load()
            loaded.complete()
        }
    }

    suspend fun awaitLoaded() = loaded.join()

    fun songCount(sourceId: String): Int = index.value.sources[sourceId]?.size ?: 0

    /** See [LibraryIndex.needsStartupScan]. Call after [awaitLoaded]. */
    fun needsStartupScan(sourceId: String): Boolean = index.value.needsStartupScan(sourceId)

    fun rescan(sourceId: String, sourceName: String) = scope.launch(Dispatchers.IO) {
        loaded.join()
        scanLock.withLock {
            val fs = fileSystems.get(sourceId) ?: return@withLock
            _scanState.value = ScanState.Scanning(sourceName, 0, 0, 0)
            var lastSave = System.currentTimeMillis()
            try {
                val result = scanner.scan(
                    sourceId,
                    fs,
                    index.value.sources[sourceId].orEmpty(),
                    onProgress = { _scanState.value = ScanState.Scanning(sourceName, it.filesFound, it.tagsRead, it.tagsToRead) },
                    // Show songs as they are found, so they can be browsed and played during a long first scan.
                    onPartial = { songs ->
                        index.update { it.withSource(sourceId, songs) }
                        // Save now and then, so a scan cut short (app closed) doesn't start from zero.
                        if (System.currentTimeMillis() - lastSave > PARTIAL_SAVE_MS) {
                            lastSave = System.currentTimeMillis()
                            runCatching { indexStore.save(index.value) }
                        }
                    },
                )
                index.update { it.withSource(sourceId, result.songs) }
                indexStore.save(index.value)
                _scanState.value = ScanState.Done(sourceName, result.songs.size, result.added, result.updated, result.removed, result.failed.size)
            } catch (e: Exception) {
                // Keep what was found so far (placeholders get their tags read on the next scan).
                runCatching { indexStore.save(index.value) }
                _scanState.value = ScanState.Failed(sourceName, FriendlyErrors.describe(e))
            }
        }
    }

    fun removeSource(sourceId: String) = scope.launch(Dispatchers.IO) {
        loaded.join()
        scanLock.withLock {
            index.update { it.withoutSource(sourceId) }
            indexStore.save(index.value)
        }
    }

    /** Replaces one song in the index (e.g. after its `.lrc` was written) and saves the index. */
    fun updateSong(updated: Song) = scope.launch(Dispatchers.IO) {
        loaded.join()
        index.update { idx ->
            val songs = idx.sources[updated.sourceId] ?: return@update idx
            idx.withSource(updated.sourceId, songs.map { if (it.path == updated.path) updated else it })
        }
        runCatching { indexStore.save(index.value) }
    }

    fun dismissScanState() {
        if (_scanState.value !is ScanState.Scanning) _scanState.value = ScanState.Idle
    }

    private companion object {
        const val PARTIAL_SAVE_MS = 20_000L
    }
}
