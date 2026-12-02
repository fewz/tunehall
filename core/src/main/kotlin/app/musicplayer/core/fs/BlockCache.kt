package app.musicplayer.core.fs

import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.BitSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Disk cache for songs streamed from a network share, so seeking does not wait for the network.
 *
 * Each song is cached as a file of the same size, filled in [blockSize] pieces as they are needed (by the
 * player) or read ahead (by a prefetcher). Reads of a cached block never touch the network; a missing block
 * is fetched in one large request instead of the many small reads the player's extractors make. Seeking a
 * FLAC or Ogg file without a seek table (a binary search over the file) therefore costs a few block fetches
 * the first time and nothing afterwards.
 *
 * Network file handles are kept open for [idleCloseMs] after the last reader closes, so the player reopening
 * the file on every seek does not open it again on the server.
 *
 * Songs are named by their key plus a version (modified time and size), so a file changed on the server gets
 * a new cache entry after a rescan. [invalidate] drops a song right away (after the app itself rewrote it).
 * The least recently used songs are deleted when the cache grows over [maxBytes].
 */
class BlockCache(
    private val dir: File,
    private val maxBytes: Long,
    val blockSize: Int = DEFAULT_BLOCK_SIZE,
    private val idleCloseMs: Long = 30_000,
) : Closeable {
    private val entries = HashMap<String, Entry>() // guarded by this
    private val creating = ConcurrentHashMap<String, Any>()
    private val timer = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "block-cache").apply { isDaemon = true }
    }

    init {
        timer.execute { runCatching { dir.mkdirs(); evict() } }
    }

    /**
     * Opens [songKey] at [version]. [upstream] opens the real file; it is only called when a block is missing
     * (or to learn the file's size the first time), and the reader it returns is reused while the song is open.
     */
    fun open(songKey: String, version: String, upstream: () -> RandomAccessReader): Handle {
        val name = entryName(songKey, version)
        val lock = creating.computeIfAbsent(name) { Any() }
        synchronized(lock) {
            synchronized(this) {
                entries[name]?.let { e ->
                    e.acquire(upstream)
                    return Handle(e)
                }
            }
            val e = load(name, upstream)
            synchronized(this) {
                entries[name] = e
                e.acquire(upstream)
            }
            return Handle(e)
        }
    }

    /** Forgets every cached version of [songKey] (call after the file was rewritten). Open readers keep working. */
    fun invalidate(songKey: String) {
        val prefix = keyHash(songKey) + "_"
        synchronized(this) {
            for ((name, e) in entries.entries.toList()) {
                if (!name.startsWith(prefix)) continue
                entries.remove(name)
                e.markStale()
                // An idle entry still has its files open; close it now (nobody is reading it).
                e.closeIfIdle()
            }
            dir.listFiles()?.filter { it.name.startsWith(prefix) }?.forEach { it.delete() }
        }
    }

    /** How much of a song is cached, 0..1 (for tests and diagnostics). */
    fun cachedFraction(songKey: String, version: String): Float {
        val name = entryName(songKey, version)
        synchronized(this) { entries[name] }?.let { return it.fraction() }
        val header = readHeader(File(dir, "$name$BLOCKS")) ?: return 0f
        val count = blockCount(header.first)
        return if (count == 0) 1f else header.second.cardinality().toFloat() / count
    }

    override fun close() {
        val all = synchronized(this) { entries.values.toList().also { entries.clear() } }
        all.forEach { it.closeNow() }
        timer.shutdownNow()
    }

    private fun blockCount(size: Long): Int = ((size + blockSize - 1) / blockSize).toInt()

    /** Reads a cache entry from disk, or starts a new one (opening the real file to learn its size). */
    private fun load(name: String, upstream: () -> RandomAccessReader): Entry {
        dir.mkdirs()
        val data = File(dir, "$name$DATA")
        val blocks = File(dir, "$name$BLOCKS")
        val header = if (data.exists()) readHeader(blocks)?.takeIf { data.length() == it.first } else null
        if (header != null) return Entry(name, header.first, data, blocks, header.second)
        data.delete()
        blocks.delete()
        val reader = upstream()
        return try {
            Entry(name, reader.size, data, blocks, BitSet()).also { e ->
                e.writeHeader()
                e.giveBack(reader)
            }
        } catch (t: Throwable) {
            runCatching { reader.close() }
            throw t
        }
    }

    private fun readHeader(file: File): Pair<Long, BitSet>? = try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readInt() != MAGIC || input.readInt() != blockSize) return null
            val size = input.readLong()
            size to BitSet.valueOf(input.readBytes())
        }
    } catch (_: Exception) {
        null
    }

    internal fun evictNow() = evict()

    /** Deletes the least recently used songs that are not open until the cache fits in [maxBytes]. */
    private fun evict() {
        val inUse = synchronized(this) { entries.keys.toSet() }
        val songs = dir.listFiles { f -> f.name.endsWith(DATA) }.orEmpty()
            .map { it to File(dir, it.name.removeSuffix(DATA) + BLOCKS) }
        var total = songs.sumOf { it.first.length() }
        if (total <= maxBytes) return
        for ((data, blocks) in songs.sortedBy { it.second.lastModified() }) {
            if (total <= maxBytes) break
            if (data.name.removeSuffix(DATA) in inUse) continue
            total -= data.length()
            data.delete()
            blocks.delete()
        }
    }

    private fun entryName(songKey: String, version: String): String =
        keyHash(songKey) + "_" + version.replace(Regex("[^A-Za-z0-9-]"), "").ifEmpty { "0" }

    private fun keyHash(songKey: String): String =
        MessageDigest.getInstance("SHA-1").digest(songKey.toByteArray())
            .take(10).joinToString("") { "%02x".format(it) }

    /** One cached song, shared by every open [Handle] of it. */
    internal inner class Entry(
        val name: String,
        val size: Long,
        private val dataFile: File,
        private val blocksFile: File,
        private val present: BitSet, // guarded by itself
    ) {
        val blockCount = blockCount(size)
        private val channel: FileChannel = RandomAccessFile(dataFile, "rw").apply {
            if (length() != size) setLength(size)
        }.channel
        private val blockLocks = ConcurrentHashMap<Int, Any>()
        private val idleReaders = ArrayDeque<RandomAccessReader>() // guarded by this
        private var upstream: () -> RandomAccessReader = { throw IOException("Not open") }
        private var refs = 0 // guarded by the cache
        private var closeTask: ScheduledFuture<*>? = null // guarded by the cache

        @Volatile
        private var stale = false

        init {
            blocksFile.setLastModified(System.currentTimeMillis())
        }

        /** Called with the cache locked. */
        fun acquire(upstream: () -> RandomAccessReader) {
            this.upstream = upstream
            refs++
            closeTask?.cancel(false)
            closeTask = null
        }

        /** Called with the cache locked: the last handle closed, so close the entry a while later. */
        fun release() {
            if (--refs > 0) return
            if (stale) {
                closeNow()
                return
            }
            closeTask = runCatching { timer.schedule({
                val close = synchronized(this@BlockCache) {
                    (refs == 0 && entries[name] === this).also { if (it) entries.remove(name) }
                }
                if (close) {
                    closeNow()
                    runCatching { evict() }
                }
            }, idleCloseMs, TimeUnit.MILLISECONDS) }.getOrNull()
        }

        /** Called with the cache locked. */
        fun closeIfIdle() {
            if (refs > 0) return
            closeTask?.cancel(false)
            closeTask = null
            closeNow()
        }

        fun has(block: Int): Boolean = synchronized(present) { present[block] }

        fun fraction(): Float = if (blockCount == 0) 1f else synchronized(present) { present.cardinality() }.toFloat() / blockCount

        fun lockFor(block: Int): Any = blockLocks.computeIfAbsent(block) { Any() }

        /** A network reader for this file: an idle one if there is one, else a newly opened one. */
        fun takeReader(): RandomAccessReader {
            synchronized(this) { idleReaders.removeFirstOrNull() }?.let { return it }
            val reader = upstream()
            if (reader.size != size) {
                runCatching { reader.close() }
                // The file changed on the server since this entry was made: start over next time it is opened.
                synchronized(this@BlockCache) {
                    if (entries[name] === this) entries.remove(name)
                    markStale()
                    dataFile.delete()
                    blocksFile.delete()
                }
                throw IOException("The song changed on the server. Refresh the source to play the new version.")
            }
            return reader
        }

        fun giveBack(reader: RandomAccessReader) {
            val keep = synchronized(this) {
                (!stale && idleReaders.size < MAX_IDLE_READERS).also { if (it) idleReaders.addLast(reader) }
            }
            if (!keep) runCatching { reader.close() }
        }

        fun readCached(position: Long, buffer: ByteArray, offset: Int, length: Int) {
            val buf = ByteBuffer.wrap(buffer, offset, length)
            var pos = position
            while (buf.hasRemaining()) {
                val n = channel.read(buf, pos)
                if (n <= 0) throw IOException("Cache file is shorter than expected")
                pos += n
            }
        }

        fun store(block: Int, data: ByteArray, length: Int) {
            val buf = ByteBuffer.wrap(data, 0, length)
            var pos = block.toLong() * blockSize
            while (buf.hasRemaining()) pos += channel.write(buf, pos)
            synchronized(present) { present.set(block) }
            if (!stale) runCatching { writeHeader() }
        }

        fun writeHeader() = synchronized(present) {
            DataOutputStream(blocksFile.outputStream().buffered()).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(blockSize)
                out.writeLong(size)
                out.write(present.toByteArray())
            }
        }

        fun markStale() {
            stale = true
        }

        fun closeNow() {
            val readers = synchronized(this) { idleReaders.toList().also { idleReaders.clear() } }
            readers.forEach { runCatching { it.close() } }
            runCatching { channel.close() }
        }
    }

    /** One reader of a cached song. Not thread-safe: use one per thread, like any [RandomAccessReader]. */
    inner class Handle internal constructor(private val entry: Entry) : RandomAccessReader {
        override val size: Long get() = entry.size
        val blockCount: Int get() = entry.blockCount
        val isComplete: Boolean get() = entry.fraction() >= 1f
        private var reader: RandomAccessReader? = null
        private var buffer: ByteArray? = null
        private var closed = false

        fun isCached(block: Int): Boolean = entry.has(block)

        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            check(!closed) { "Reader is closed" }
            if (position >= size) return -1
            if (length == 0) return 0
            val block = (position / blockSize).toInt()
            ensure(block)
            val blockEnd = min(size, (block + 1L) * blockSize)
            val n = min(length.toLong(), blockEnd - position).toInt()
            entry.readCached(position, buffer, offset, n)
            return n
        }

        /** Makes sure [block] is on disk, fetching it if needed. Returns true if it had to be fetched. */
        fun ensure(block: Int): Boolean {
            if (entry.has(block)) return false
            synchronized(entry.lockFor(block)) {
                // Another reader (the prefetcher, say) may have fetched it while we waited.
                if (entry.has(block)) return false
                fetch(block)
                return true
            }
        }

        private fun fetch(block: Int) {
            val r = reader ?: entry.takeReader().also { reader = it }
            val start = block.toLong() * blockSize
            val length = min(blockSize.toLong(), size - start).toInt()
            val buf = buffer ?: ByteArray(blockSize).also { buffer = it }
            var got = 0
            while (got < length) {
                val n = r.read(start + got, buf, got, length - got)
                if (n <= 0) throw IOException("Unexpected end of file at ${start + got} of $size")
                got += n
            }
            entry.store(block, buf, length)
        }

        override fun close() {
            if (closed) return
            closed = true
            reader?.let(entry::giveBack)
            reader = null
            synchronized(this@BlockCache) { entry.release() }
        }
    }

    companion object {
        const val DEFAULT_BLOCK_SIZE = 128 * 1024
        private const val MAX_IDLE_READERS = 2
        private const val MAGIC = 0x4D50_4243 // "MPBC"
        private const val DATA = ".data"
        private const val BLOCKS = ".blocks"
    }
}
