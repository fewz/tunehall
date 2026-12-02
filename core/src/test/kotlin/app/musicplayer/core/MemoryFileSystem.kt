package app.musicplayer.core

import app.musicplayer.core.fs.FileEntry
import app.musicplayer.core.fs.FsPaths
import app.musicplayer.core.fs.MusicFileSystem
import app.musicplayer.core.fs.RandomAccessReader
import java.io.FileNotFoundException

/** In-memory file system for tests. */
class MemoryFileSystem : MusicFileSystem {
    data class Item(val data: ByteArray, val modified: Long)

    val files = LinkedHashMap<String, Item>()

    fun put(path: String, content: String = "x", modified: Long = 1L) {
        files[path] = Item(content.toByteArray(), modified)
    }

    override fun list(dir: String): List<FileEntry> {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        val out = LinkedHashMap<String, FileEntry>()
        for ((path, item) in files) {
            if (!path.startsWith(prefix)) continue
            val rest = path.removePrefix(prefix)
            val name = rest.substringBefore('/')
            if (rest.contains('/')) {
                out.putIfAbsent(name, FileEntry(FsPaths.join(dir, name), name, true, 0, 0))
            } else {
                out[name] = FileEntry(path, name, false, item.data.size.toLong(), item.modified)
            }
        }
        return out.values.toList()
    }

    override fun openReader(path: String): RandomAccessReader {
        val data = files[path]?.data ?: throw FileNotFoundException(path)
        return object : RandomAccessReader {
            override val size: Long = data.size.toLong()
            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                if (position >= size) return -1
                val n = minOf(length.toLong(), size - position).toInt()
                System.arraycopy(data, position.toInt(), buffer, offset, n)
                return n
            }
            override fun close() {}
        }
    }

    override fun exists(path: String) = files.containsKey(path) || files.keys.any { it.startsWith("$path/") }

    override fun writeBytes(path: String, data: ByteArray) {
        files[path] = Item(data, System.currentTimeMillis())
    }

    override fun delete(path: String) {
        files.remove(path)
    }
}
