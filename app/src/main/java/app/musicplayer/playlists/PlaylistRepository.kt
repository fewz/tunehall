package app.musicplayer.playlists

import app.musicplayer.core.model.Song
import app.musicplayer.core.playlist.Playlist
import app.musicplayer.core.playlist.PlaylistStore
import app.musicplayer.fs.FileSystems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Playlists are `.m3u8` files in each source's `Playlists/` folder. A playlist belongs to one source,
 * because its entries are paths on that source.
 */
class PlaylistRepository(
    private val fileSystems: FileSystems,
    private val scope: CoroutineScope,
    /** "Artist - Title" for a song, written as #EXTINF so other players show nice names. */
    private val titleOf: (sourceId: String, path: String) -> String?,
) {
    private val lock = Mutex()
    private val bySource = MutableStateFlow<Map<String, List<Playlist>>>(emptyMap())

    val playlists: StateFlow<List<Playlist>> = bySource
        .map { m -> m.values.flatten().sortedBy { it.name.lowercase() } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    fun find(key: String): Playlist? = playlists.value.firstOrNull { it.key == key }

    private fun store(sourceId: String): PlaylistStore =
        PlaylistStore(sourceId, fileSystems.get(sourceId) ?: error("Source is not available"))

    fun refresh(sourceId: String) = scope.launch(Dispatchers.IO) {
        try {
            val store = store(sourceId)
            val list = store.list().mapNotNull { runCatching { store.load(it) }.getOrNull() }
            bySource.update { it + (sourceId to list) }
        } catch (e: Exception) {
            _errors.tryEmit("Couldn't load playlists: ${e.message}")
        }
    }

    fun remove(sourceId: String) = bySource.update { it - sourceId }

    suspend fun create(sourceId: String, name: String, songs: List<Song> = emptyList()): Playlist? =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    val paths = songs.filter { it.sourceId == sourceId }.map { it.path }
                    val created = store(sourceId).create(name, paths)
                    if (paths.isNotEmpty()) store(sourceId).save(created, titles(created))
                    bySource.update { it + (sourceId to (it[sourceId].orEmpty() + created)) }
                    created
                } catch (e: Exception) {
                    _errors.tryEmit("Couldn't create playlist: ${e.message}")
                    null
                }
            }
        }

    /** Songs from another source than the playlist's are skipped (their paths would mean nothing there). */
    fun addSongs(playlist: Playlist, songs: List<Song>) {
        val paths = songs.filter { it.sourceId == playlist.sourceId }.map { it.path }
        if (paths.size < songs.size) _errors.tryEmit("Only songs from the same source as the playlist can be added")
        if (paths.isNotEmpty()) mutate(playlist) { it.copy(songPaths = it.songPaths + paths) }
    }

    fun removeAt(playlist: Playlist, index: Int) = mutate(playlist) {
        it.copy(songPaths = it.songPaths.toMutableList().apply { if (index in indices) removeAt(index) })
    }

    fun move(playlist: Playlist, from: Int, to: Int) = mutate(playlist) {
        val list = it.songPaths.toMutableList()
        if (from in list.indices && to in list.indices) list.add(to, list.removeAt(from))
        it.copy(songPaths = list)
    }

    fun rename(playlist: Playlist, newName: String, onDone: (Playlist) -> Unit = {}) = scope.launch(Dispatchers.IO) {
        lock.withLock {
            try {
                val renamed = store(playlist.sourceId).rename(playlist, newName, titles(playlist))
                replace(playlist.path, playlist.sourceId, renamed)
                withContext(Dispatchers.Main) { onDone(renamed) }
            } catch (e: Exception) {
                _errors.tryEmit("Couldn't rename playlist: ${e.message}")
            }
        }
    }

    fun delete(playlist: Playlist) = scope.launch(Dispatchers.IO) {
        lock.withLock {
            try {
                store(playlist.sourceId).delete(playlist)
                bySource.update { m -> m + (playlist.sourceId to m[playlist.sourceId].orEmpty().filterNot { it.path == playlist.path }) }
            } catch (e: Exception) {
                _errors.tryEmit("Couldn't delete playlist: ${e.message}")
            }
        }
    }

    /** Updates the UI right away, then re-reads the file (another phone may have changed it), applies the change and saves. */
    private fun mutate(playlist: Playlist, transform: (Playlist) -> Playlist) {
        replace(playlist.path, playlist.sourceId, transform(playlist))
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                try {
                    val store = store(playlist.sourceId)
                    val fresh = runCatching { store.load(playlist.path) }.getOrDefault(playlist)
                    val updated = transform(fresh)
                    store.save(updated, titles(updated))
                    replace(playlist.path, playlist.sourceId, updated)
                } catch (e: Exception) {
                    _errors.tryEmit("Couldn't save playlist: ${e.message}")
                    refresh(playlist.sourceId)
                }
            }
        }
    }

    private fun replace(oldPath: String, sourceId: String, updated: Playlist) = bySource.update { m ->
        m + (sourceId to m[sourceId].orEmpty().map { if (it.path == oldPath) updated else it })
    }

    private fun titles(p: Playlist): Map<String, String> =
        p.songPaths.mapNotNull { path -> titleOf(p.sourceId, path)?.let { path to it } }.toMap()
}
