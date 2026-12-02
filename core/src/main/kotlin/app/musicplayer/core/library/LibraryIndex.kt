package app.musicplayer.core.library

import app.musicplayer.core.model.Song
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The disposable index: a copy of the tags of every song, so the library shows instantly on start.
 * The music files stay the source of truth; deleting this file only costs one full rescan.
 */
@Serializable
data class LibraryIndex(
    val version: Int = CURRENT_VERSION,
    val sources: Map<String, List<Song>> = emptyMap(),
) {
    val allSongs: List<Song> get() = sources.values.flatten()

    fun withSource(sourceId: String, songs: List<Song>) = copy(sources = sources + (sourceId to songs))
    fun withoutSource(sourceId: String) = copy(sources = sources - sourceId)

    /**
     * Whether a source must be scanned when the app starts: only when it has never been scanned (no songs saved)
     * or its last scan was cut short (songs still waiting for their tags). Otherwise the saved index is used as is
     * and the source is only scanned again when the user asks (Refresh).
     */
    fun needsStartupScan(sourceId: String): Boolean {
        val songs = sources[sourceId]
        return songs.isNullOrEmpty() || songs.any { it.tagsPending }
    }

    companion object {
        const val CURRENT_VERSION = 1
    }
}

class IndexStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /** Returns an empty index if the file is missing, corrupt or from an older format version. */
    fun load(): LibraryIndex = try {
        if (!file.exists()) LibraryIndex()
        else json.decodeFromString(LibraryIndex.serializer(), file.readText())
            .takeIf { it.version == LibraryIndex.CURRENT_VERSION } ?: LibraryIndex()
    } catch (e: Exception) {
        LibraryIndex()
    }

    fun save(index: LibraryIndex) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(LibraryIndex.serializer(), index))
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
