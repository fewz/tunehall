package app.musicplayer.core.playlist

import app.musicplayer.core.fs.FsPaths
import app.musicplayer.core.fs.MusicFileSystem

/** A playlist file on one source. Song paths are relative to that source's root. */
data class Playlist(
    val sourceId: String,
    val path: String,
    val songPaths: List<String>,
) {
    val name: String get() = FsPaths.name(path).substringBeforeLast('.')
    val key: String get() = "$sourceId:$path"
}

/** `.m3u8` files in the source's `Playlists/` folder. Blocking. */
class PlaylistStore(
    private val sourceId: String,
    private val fs: MusicFileSystem,
    val dir: String = DEFAULT_DIR,
) {
    fun list(): List<String> {
        if (!fs.exists(dir)) return emptyList()
        return fs.list(dir)
            .filter { !it.isDirectory && isPlaylistFile(it.name) }
            .map { it.path }
            .sortedBy { it.lowercase() }
    }

    fun load(path: String): Playlist =
        Playlist(sourceId, path, M3u.parse(fs.readBytes(path).decodeToString(), path))

    fun save(playlist: Playlist, titles: Map<String, String> = emptyMap()) {
        fs.writeBytes(playlist.path, M3u.write(playlist.songPaths, playlist.path, titles).toByteArray())
    }

    fun create(name: String, songPaths: List<String> = emptyList()): Playlist {
        val playlist = Playlist(sourceId, uniquePath(name), songPaths)
        save(playlist)
        return playlist
    }

    fun rename(playlist: Playlist, newName: String, titles: Map<String, String> = emptyMap()): Playlist {
        if (FsPaths.join(dir, fileName(newName)) == playlist.path) return playlist
        val renamed = playlist.copy(path = uniquePath(newName))
        save(renamed, titles)
        fs.delete(playlist.path)
        return renamed
    }

    fun delete(playlist: Playlist) = fs.delete(playlist.path)

    private fun uniquePath(name: String): String {
        val base = fileName(name).removeSuffix(".m3u8")
        var candidate = FsPaths.join(dir, "$base.m3u8")
        var n = 2
        while (fs.exists(candidate)) candidate = FsPaths.join(dir, "$base (${n++}).m3u8")
        return candidate
    }

    companion object {
        const val DEFAULT_DIR = "Playlists"

        fun isPlaylistFile(name: String): Boolean =
            name.endsWith(".m3u8", ignoreCase = true) || name.endsWith(".m3u", ignoreCase = true)

        /** Makes a playlist name safe as a file name on Windows, Linux and Android. */
        fun fileName(name: String): String =
            name.trim().replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").trim('.', ' ').ifBlank { "Playlist" } + ".m3u8"
    }
}
