package app.musicplayer.core.playlist

import app.musicplayer.core.fs.FsPaths

/**
 * `.m3u8` playlists. Entries are stored relative to the playlist's own folder so the file
 * also works in other players and on other computers that mount the same share.
 */
object M3u {

    /** Returns song paths relative to the source root. URLs and absolute paths are skipped. */
    fun parse(text: String, playlistPath: String): List<String> {
        val dir = FsPaths.parent(playlistPath)
        return text.removePrefix("﻿").lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.replace('\\', '/') }
            .filter { !it.contains("://") && !it.startsWith("/") && !(it.length > 1 && it[1] == ':') }
            .mapNotNull { normalize(FsPaths.join(dir, it)) }
    }

    fun write(songPaths: List<String>, playlistPath: String, titles: Map<String, String> = emptyMap()): String {
        val dir = FsPaths.parent(playlistPath)
        return buildString {
            append("#EXTM3U\n")
            for (path in songPaths) {
                titles[path]?.let { append("#EXTINF:-1,").append(it).append('\n') }
                append(relativize(dir, path)).append('\n')
            }
        }
    }

    /** Resolves `.` and `..`. Returns null if the path climbs above the source root. */
    fun normalize(path: String): String? {
        val out = ArrayList<String>()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> {}
                ".." -> if (out.isEmpty()) return null else out.removeAt(out.size - 1)
                else -> out.add(part)
            }
        }
        return out.joinToString("/")
    }

    fun relativize(fromDir: String, target: String): String {
        val from = fromDir.split('/').filter { it.isNotEmpty() }
        val to = target.split('/').filter { it.isNotEmpty() }
        var common = 0
        while (common < from.size && common < to.size - 1 && from[common] == to[common]) common++
        return (List(from.size - common) { ".." } + to.drop(common)).joinToString("/")
    }
}
