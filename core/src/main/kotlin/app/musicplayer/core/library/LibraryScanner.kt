package app.musicplayer.core.library

import app.musicplayer.core.fs.FileEntry
import app.musicplayer.core.fs.FsPaths
import app.musicplayer.core.fs.MusicFileSystem
import app.musicplayer.core.model.Song
import app.musicplayer.core.model.SongTags

/** Reads tags from one file. The Android app implements this with TagLib. */
fun interface TagReader {
    fun read(fs: MusicFileSystem, entry: FileEntry): SongTags
}

object AudioFiles {
    val extensions = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "aif", "aiff", "wv", "ape", "alac")

    fun isAudio(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in extensions

    /** Folders never scanned: hidden folders (including the app's own `.musicplayer`) and NAS system folders. */
    fun isSkippedDir(name: String): Boolean =
        name.startsWith('.') || name.startsWith('@') || name.equals("#recycle", ignoreCase = true) || name == "\$RECYCLE.BIN"
}

/**
 * Builds a source's song list. Only files that are new, or whose size or modified date changed,
 * are opened to read tags; everything else is reused from [LibraryScanner.scan]'s `previous` list.
 */
class LibraryScanner(private val tagReader: TagReader) {

    data class Progress(val filesFound: Int, val tagsRead: Int, val tagsToRead: Int)

    data class Result(
        val songs: List<Song>,
        val added: Int,
        val updated: Int,
        val removed: Int,
        val failed: List<String>,
    )

    /**
     * @param onPartial called during the scan (at most every [partialIntervalMs]) with the song list so far,
     *   so the library can be shown and played before the scan ends. New files appear first with their file
     *   name as title ([Song.tagsPending]); their tags fill in as they are read.
     */
    fun scan(
        sourceId: String,
        fs: MusicFileSystem,
        previous: List<Song>,
        onProgress: (Progress) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        onPartial: (List<Song>) -> Unit = {},
        partialIntervalMs: Long = 1_000,
        clock: () -> Long = { System.nanoTime() / 1_000_000 },
    ): Result {
        val prev = previous.associateBy { it.path }
        val audio = ArrayList<FileEntry>()
        val lrcFiles = HashSet<String>()

        var lastEmit = clock()
        var changedSinceEmit = false
        fun maybeEmit(build: () -> List<Song>) {
            if (!changedSinceEmit) return
            val now = clock()
            if (now - lastEmit < partialIntervalMs) return
            lastEmit = now
            changedSinceEmit = false
            onPartial(build())
        }

        fun hasLrc(entry: FileEntry) = Song.lrcPathFor(entry.path).lowercase() in lrcFiles
        fun isUnchanged(old: Song?, entry: FileEntry) =
            old != null && !old.tagsPending && old.size == entry.size && old.modified == entry.modified
        // Until tags are read, the folder name stands in for the album so the Albums tab isn't one big "Unknown album".
        fun placeholder(entry: FileEntry) = songFrom(sourceId, entry, SongTags(), hasLrc(entry))
            .copy(album = FsPaths.name(FsPaths.parent(entry.path)), tagsPending = true)

        // 1. Walk the folders. Files not in the index yet are shown right away under their file name.
        val newPlaceholders = ArrayList<Song>()
        val pending = ArrayDeque<String>().apply { add("") }
        while (pending.isNotEmpty()) {
            if (isCancelled()) throw InterruptedException("Scan cancelled")
            val dir = pending.removeFirst()
            for (entry in fs.list(dir)) {
                when {
                    entry.isDirectory -> if (!AudioFiles.isSkippedDir(entry.name)) pending.add(entry.path)
                    AudioFiles.isAudio(entry.name) -> audio.add(entry)
                    entry.name.endsWith(".lrc", ignoreCase = true) -> lrcFiles.add(entry.path.lowercase())
                }
            }
            onProgress(Progress(audio.size, 0, 0))
            // Placeholders for this folder's new files (its .lrc files are known by now).
            for (i in audio.size - 1 downTo 0) {
                val entry = audio[i]
                if (FsPaths.parent(entry.path) != dir) break
                if (entry.path !in prev) {
                    newPlaceholders.add(placeholder(entry))
                    changedSinceEmit = true
                }
            }
            maybeEmit { previous + newPlaceholders }
        }

        // 2. Read tags of new and changed files; the rest is reused from the index.
        val toRead = audio.count { !isUnchanged(prev[it.path], it) }
        val out = ArrayList<Song>(audio.size)
        val failed = ArrayList<String>()
        var added = 0
        var updated = 0
        var read = 0

        for ((index, entry) in audio.withIndex()) {
            if (isCancelled()) throw InterruptedException("Scan cancelled")
            val lrc = hasLrc(entry)
            val old = prev[entry.path]
            if (isUnchanged(old, entry)) {
                out.add(if (old!!.hasLrc == lrc) old else old.copy(hasLrc = lrc))
                continue
            }
            val song = try {
                songFrom(sourceId, entry, tagReader.read(fs, entry), lrc)
            } catch (e: Exception) {
                failed.add(entry.path)
                old?.copy(hasLrc = lrc, tagsPending = false) ?: songFrom(sourceId, entry, SongTags(), lrc)
            }
            if (old == null) added++ else updated++
            out.add(song)
            read++
            changedSinceEmit = true
            if (read % 10 == 0 || read == toRead) onProgress(Progress(audio.size, read, toRead))
            maybeEmit {
                // Done so far, then the rest as it was (old entry, or a placeholder for new files).
                out + audio.subList(index + 1, audio.size).map { e -> prev[e.path] ?: placeholder(e) }
            }
        }

        val kept = out.mapTo(HashSet()) { it.path }
        val removed = prev.keys.count { it !in kept }
        return Result(out, added, updated, removed, failed)
    }

    companion object {
        fun songFrom(sourceId: String, entry: FileEntry, tags: SongTags, hasLrc: Boolean): Song = Song(
            sourceId = sourceId,
            path = entry.path,
            modified = entry.modified,
            size = entry.size,
            title = tags.title ?: entry.name.substringBeforeLast('.'),
            artist = tags.artist.orEmpty(),
            album = tags.album.orEmpty(),
            albumArtist = tags.albumArtist.orEmpty(),
            genres = tags.genres,
            tags = tags.tags,
            year = tags.year,
            track = tags.track,
            disc = tags.disc,
            durationMs = tags.durationMs,
            hasLrc = hasLrc,
        )
    }
}
