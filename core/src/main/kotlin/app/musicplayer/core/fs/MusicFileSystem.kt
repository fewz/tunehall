package app.musicplayer.core.fs

import java.io.Closeable
import java.io.File
import java.io.IOException

data class FileEntry(
    /** Path relative to the source root, '/' separated, no leading slash. */
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: Long,
)

/** Random-access reads, used for streaming (seeking) and for reading tags without downloading whole files. */
interface RandomAccessReader : Closeable {
    val size: Long

    /** Reads up to [length] bytes at [position]. Returns the number of bytes read, or -1 at end of file. */
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

/**
 * The only thing that differs between a phone folder and a network (SMB) folder.
 * Everything else (scanning, tags, lyrics, playlists) is written once on top of this.
 * All calls are blocking: call them from a background thread.
 */
interface MusicFileSystem : Closeable {
    fun list(dir: String): List<FileEntry>
    fun openReader(path: String): RandomAccessReader
    fun exists(path: String): Boolean

    /** Writes a whole file, creating parent folders. Implementations write to a temp file and rename where they can. */
    fun writeBytes(path: String, data: ByteArray)

    /** Replaces [path] with the contents of [local] (used after editing tags in a local temp copy). */
    fun uploadFile(path: String, local: File) = writeBytes(path, local.readBytes())

    fun delete(path: String)

    /** Size and modified time of one file, or null if it doesn't exist. */
    fun stat(path: String): FileEntry? = list(FsPaths.parent(path)).firstOrNull { it.path == path }

    fun readBytes(path: String): ByteArray = openReader(path).use { it.readFully() }

    fun downloadTo(path: String, target: File) {
        openReader(path).use { reader ->
            target.outputStream().use { out ->
                val buf = ByteArray(1 shl 20)
                var pos = 0L
                while (pos < reader.size) {
                    val n = reader.read(pos, buf, 0, buf.size)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    pos += n
                }
                if (pos != reader.size) throw IOException("Short read for $path: $pos of ${reader.size}")
            }
        }
    }

    override fun close() {}
}

fun RandomAccessReader.readFully(): ByteArray {
    require(size <= Int.MAX_VALUE) { "File too large to read into memory" }
    val out = ByteArray(size.toInt())
    var pos = 0
    while (pos < out.size) {
        val n = read(pos.toLong(), out, pos, out.size - pos)
        if (n <= 0) throw IOException("Unexpected end of file at $pos of ${out.size}")
        pos += n
    }
    return out
}

object FsPaths {
    fun join(dir: String, name: String): String = if (dir.isEmpty()) name else "$dir/$name"
    fun parent(path: String): String = path.substringBeforeLast('/', "")
    fun name(path: String): String = path.substringAfterLast('/')
}
