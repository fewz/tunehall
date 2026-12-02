package app.musicplayer.core

import app.musicplayer.core.fs.BlockCache
import app.musicplayer.core.fs.RandomAccessReader
import app.musicplayer.core.library.LibraryIndex
import app.musicplayer.core.model.Song
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import kotlin.random.Random

class BlockCacheTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val caches = ArrayList<BlockCache>()

    @After
    fun closeCaches() = caches.forEach { it.close() }

    /** A "network" file that counts how often it is opened and read. */
    private class Remote(var data: ByteArray) {
        var opens = 0
        var reads = 0

        fun open(): RandomAccessReader {
            opens++
            val bytes = data
            return object : RandomAccessReader {
                override val size = bytes.size.toLong()
                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    reads++
                    if (position >= size) return -1
                    val n = minOf(length.toLong(), size - position).toInt()
                    System.arraycopy(bytes, position.toInt(), buffer, offset, n)
                    return n
                }
                override fun close() {}
            }
        }
    }

    private fun cache(maxBytes: Long = Long.MAX_VALUE, idleCloseMs: Long = 60_000) =
        BlockCache(tmp.root.resolve("stream"), maxBytes, blockSize = 1024, idleCloseMs = idleCloseMs).also { caches += it }

    private fun RandomAccessReader.readAll(chunk: Int = 100): ByteArray {
        val out = ByteArray(size.toInt())
        var pos = 0
        while (pos < out.size) {
            val n = read(pos.toLong(), out, pos, minOf(chunk, out.size - pos))
            assertTrue(n > 0)
            pos += n
        }
        return out
    }

    @Test
    fun `small reads are served from whole blocks`() {
        val remote = Remote(Random(1).nextBytes(5_000))
        val cache = cache()
        val bytes = cache.open("s:a.flac", "1-5000", remote::open).use { it.readAll(chunk = 100) }
        assertArrayEquals(remote.data, bytes)
        // 5 blocks of 1024 bytes (the last one shorter), not 50 reads of 100 bytes.
        assertEquals(5, remote.reads)
        assertEquals(1, remote.opens)
        assertEquals(1f, cache.cachedFraction("s:a.flac", "1-5000"))
    }

    @Test
    fun `seeking back and reopening does not touch the network again`() {
        val remote = Remote(Random(2).nextBytes(3_000))
        val cache = cache()
        cache.open("s:a.flac", "v1", remote::open).use { it.readAll() }
        val reads = remote.reads
        val buf = ByteArray(10)
        // The player reopens the file on every seek.
        repeat(5) { i ->
            cache.open("s:a.flac", "v1", remote::open).use { it.read(i * 500L, buf, 0, buf.size) }
            assertArrayEquals(remote.data.copyOfRange(i * 500, i * 500 + 10), buf)
        }
        assertEquals(reads, remote.reads)
        assertEquals(1, remote.opens)
    }

    @Test
    fun `network handle is reused across reopens while blocks are missing`() {
        val remote = Remote(Random(3).nextBytes(10_000))
        val cache = cache()
        val buf = ByteArray(10)
        // Binary-search style seeks: each one opens the song again at a new place.
        for (pos in listOf(5_000L, 2_500L, 7_500L, 6_000L, 9_000L)) {
            cache.open("s:a.flac", "v1", remote::open).use { it.read(pos, buf, 0, buf.size) }
        }
        assertEquals(1, remote.opens)
    }

    @Test
    fun `cache survives a restart`() {
        val remote = Remote(Random(4).nextBytes(2_500))
        cache().apply { open("s:a.flac", "v1", remote::open).use { it.readAll() } }.close()
        val reads = remote.reads
        val bytes = cache().open("s:a.flac", "v1", remote::open).use { it.readAll() }
        assertArrayEquals(remote.data, bytes)
        assertEquals(reads, remote.reads)
    }

    @Test
    fun `a new version or an invalidated song is fetched again`() {
        val remote = Remote(Random(5).nextBytes(2_000))
        val cache = cache()
        cache.open("s:a.flac", "v1", remote::open).use { it.readAll() }

        remote.data = Random(6).nextBytes(2_100)
        assertArrayEquals(remote.data, cache.open("s:a.flac", "v2", remote::open).use { it.readAll() })

        remote.data = Random(7).nextBytes(2_200)
        cache.invalidate("s:a.flac")
        assertEquals(0f, cache.cachedFraction("s:a.flac", "v2"))
        assertArrayEquals(remote.data, cache.open("s:a.flac", "v2", remote::open).use { it.readAll() })
    }

    @Test(expected = IOException::class)
    fun `a file that changed size on the server is not mixed with old blocks`() {
        val remote = Remote(Random(8).nextBytes(4_000))
        val cache = cache(idleCloseMs = 0)
        val buf = ByteArray(10)
        cache.open("s:a.flac", "v1", remote::open).use { it.read(0, buf, 0, buf.size) }
        cache.close()
        remote.data = Random(9).nextBytes(4_500)
        cache().open("s:a.flac", "v1", remote::open).use { it.read(3_000, buf, 0, buf.size) }
    }

    @Test
    fun `prefetching one handle fills the cache for another`() {
        val remote = Remote(Random(10).nextBytes(4_096))
        val cache = cache()
        cache.open("s:a.flac", "v1", remote::open).use { h ->
            for (b in 0 until h.blockCount) h.ensure(b)
            assertTrue(h.isComplete)
        }
        val reads = remote.reads
        cache.open("s:a.flac", "v1", remote::open).use { h ->
            assertFalse(h.ensure(2))
            h.readAll()
        }
        assertEquals(reads, remote.reads)
    }

    @Test
    fun `least recently used songs are deleted over the limit`() {
        val cache = cache(maxBytes = 2_500)
        val remotes = (0 until 3).map { Remote(Random(20 + it).nextBytes(1_000)) }
        remotes.forEachIndexed { i, r ->
            cache.open("s:$i.flac", "v1", r::open).use { it.readAll() }
            Thread.sleep(20) // distinct "last used" times
        }
        cache.close()
        val fresh = cache(maxBytes = 2_500)
        fresh.evictNow()
        assertEquals(0f, fresh.cachedFraction("s:0.flac", "v1"))
        assertEquals(1f, fresh.cachedFraction("s:1.flac", "v1"))
        assertEquals(1f, fresh.cachedFraction("s:2.flac", "v1"))
    }

    @Test
    fun `startup scan only for new or interrupted sources`() {
        val done = Song("a", "x.flac", 1, 1, "X")
        val index = LibraryIndex()
            .withSource("scanned", listOf(done))
            .withSource("interrupted", listOf(done, done.copy(path = "y.flac", tagsPending = true)))
            .withSource("empty", emptyList())
        assertFalse(index.needsStartupScan("scanned"))
        assertTrue(index.needsStartupScan("interrupted"))
        assertTrue(index.needsStartupScan("empty"))
        assertTrue(index.needsStartupScan("never-seen"))
    }
}
