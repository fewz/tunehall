package app.musicplayer.core.stats

import app.musicplayer.core.fs.MusicFileSystem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.FileNotFoundException

@Serializable
data class SongStats(
    val favorite: Boolean = false,
    /** When [favorite] last changed; the newer change wins when two phones' files are merged. */
    val favoriteChangedAt: Long = 0,
    val playCount: Int = 0,
    val lastPlayed: Long = 0,
) {
    fun mergedWith(other: SongStats) = SongStats(
        favorite = if (favoriteChangedAt >= other.favoriteChangedAt) favorite else other.favorite,
        favoriteChangedAt = maxOf(favoriteChangedAt, other.favoriteChangedAt),
        // Max, not sum: without a shared base we can't tell new plays from ones already counted.
        playCount = maxOf(playCount, other.playCount),
        lastPlayed = maxOf(lastPlayed, other.lastPlayed),
    )
}

/**
 * Favorites and play counts for one source, keyed by song path. Stored on the source itself in
 * `.musicplayer/stats.json` so every phone using the share sees the same favorites.
 */
@Serializable
data class StatsFile(
    val version: Int = 1,
    val songs: Map<String, SongStats> = emptyMap(),
) {
    operator fun get(path: String): SongStats = songs[path] ?: SongStats()

    val favorites: Set<String> get() = songs.filterValues { it.favorite }.keys

    fun withFavorite(path: String, favorite: Boolean, now: Long) =
        copy(songs = songs + (path to this[path].copy(favorite = favorite, favoriteChangedAt = now)))

    fun withPlay(path: String, now: Long) =
        copy(songs = songs + (path to this[path].let { it.copy(playCount = it.playCount + 1, lastPlayed = now) }))

    fun mergedWith(other: StatsFile): StatsFile {
        val keys = songs.keys + other.songs.keys
        return StatsFile(version, keys.associateWith { k -> this[k].mergedWith(other[k]) })
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun decode(text: String): StatsFile = json.decodeFromString(serializer(), text)
        fun encode(stats: StatsFile): String = json.encodeToString(serializer(), stats)
    }
}

/** Reads and writes `.musicplayer/stats.json` on a source. Blocking. */
class StatsStore(private val fs: MusicFileSystem) {

    /** Missing file = empty stats. A corrupt file is moved aside (never silently overwritten). */
    fun load(): StatsFile {
        val bytes = try {
            fs.readBytes(PATH)
        } catch (_: FileNotFoundException) {
            return StatsFile()
        } catch (e: Exception) {
            if (!fs.exists(PATH)) return StatsFile()
            throw e
        }
        return try {
            StatsFile.decode(bytes.decodeToString())
        } catch (e: Exception) {
            fs.writeBytes("$PATH.corrupt-${System.currentTimeMillis()}", bytes)
            StatsFile()
        }
    }

    /** Re-reads the file, merges [local] into it, writes the result only if it changed, and returns it. */
    fun saveMerged(local: StatsFile): StatsFile {
        val remote = load()
        val merged = remote.mergedWith(local)
        if (merged != remote) fs.writeBytes(PATH, StatsFile.encode(merged).toByteArray())
        return merged
    }

    companion object {
        const val PATH = ".musicplayer/stats.json"
    }
}
