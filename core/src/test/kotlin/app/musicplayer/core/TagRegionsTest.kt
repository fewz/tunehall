package app.musicplayer.core

import app.musicplayer.core.fs.RandomAccessReader
import app.musicplayer.core.fs.TagRegions
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TagRegionsTest {
    private val mb = 1024 * 1024

    private fun reader(data: ByteArray) = object : RandomAccessReader {
        var bytesRead = 0L
        override val size = data.size.toLong()
        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= size) return -1
            val n = minOf(length.toLong(), size - position).toInt()
            System.arraycopy(data, position.toInt(), buffer, offset, n)
            bytesRead += n
            return n
        }
        override fun close() {}
    }

    private fun covered(ranges: List<LongRange>, from: Long, until: Long) =
        ranges.any { it.first <= from && it.last >= until - 1 }

    @Test
    fun `MP3 with a large ID3v2 tag gets the whole tag, head and tail, but not the audio`() {
        val data = ByteArray(20 * mb)
        val tagBody = 1_000_000
        "ID3".toByteArray().copyInto(data)
        data[3] = 4
        // Synchsafe size.
        data[6] = ((tagBody shr 21) and 0x7F).toByte(); data[7] = ((tagBody shr 14) and 0x7F).toByte()
        data[8] = ((tagBody shr 7) and 0x7F).toByte(); data[9] = (tagBody and 0x7F).toByte()
        val ranges = TagRegions.plan(reader(data))
        assertTrue(covered(ranges, 0, 10L + tagBody + 1000))
        assertTrue(covered(ranges, data.size - 128L, data.size.toLong()))
        assertTrue(ranges.none { it.first <= 10L * mb && it.last >= 10L * mb })
    }

    @Test
    fun `FLAC metadata blocks are walked to the last one`() {
        val data = ByteArray(30 * mb)
        "fLaC".toByteArray().copyInto(data)
        var pos = 4
        fun block(type: Int, len: Int, last: Boolean) {
            data[pos] = ((if (last) 0x80 else 0) or type).toByte()
            data[pos + 1] = (len shr 16).toByte(); data[pos + 2] = (len shr 8).toByte(); data[pos + 3] = len.toByte()
            pos += 4 + len
        }
        block(0, 34, false)   // STREAMINFO
        block(4, 2000, false) // VORBIS_COMMENT
        block(6, 3 * mb, true) // PICTURE, bigger than the head edge
        val ranges = TagRegions.plan(reader(data))
        assertTrue(covered(ranges, 0, pos.toLong()))
        assertTrue(ranges.none { it.first <= 20L * mb && it.last >= 20L * mb })
    }

    @Test
    fun `MP4 copies moov at the end but skips mdat`() {
        val data = ByteArray(40 * mb)
        val bb = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        bb.putInt(0, 24); "ftypM4A ".toByteArray().copyInto(data, 4)
        val mdatSize = 39 * mb
        bb.putInt(24, mdatSize); "mdat".toByteArray().copyInto(data, 28)
        val moovAt = 24 + mdatSize
        val moovSize = data.size - moovAt
        bb.putInt(moovAt, moovSize); "moov".toByteArray().copyInto(data, moovAt + 4)
        val ranges = TagRegions.plan(reader(data))
        assertTrue(covered(ranges, moovAt.toLong(), data.size.toLong()))
        assertTrue(ranges.none { it.first <= 20L * mb && it.last >= 20L * mb })
    }

    @Test
    fun `WAV keeps chunks around the audio data`() {
        val data = ByteArray(12 * mb)
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        "RIFF".toByteArray().copyInto(data); bb.putInt(4, data.size - 8); "WAVE".toByteArray().copyInto(data, 8)
        "fmt ".toByteArray().copyInto(data, 12); bb.putInt(16, 16)
        val dataAt = 36
        val audio = 8 * mb
        "data".toByteArray().copyInto(data, dataAt); bb.putInt(dataAt + 4, audio)
        val listAt = dataAt + 8 + audio
        "LIST".toByteArray().copyInto(data, listAt); bb.putInt(listAt + 4, data.size - listAt - 8)
        val ranges = TagRegions.plan(reader(data))
        assertTrue(covered(ranges, listAt.toLong(), data.size.toLong()))
        assertTrue(ranges.none { it.first <= 6L * mb && it.last >= 6L * mb })
    }

    @Test
    fun `sparse copy has the same size and the planned bytes`() {
        val data = ByteArray(10 * mb) { (it % 251).toByte() }
        val r = reader(data)
        val file = File.createTempFile("tagregions", ".bin")
        try {
            TagRegions.copySparse(r, file)
            assertEquals(data.size.toLong(), file.length())
            val copy = file.readBytes()
            assertArrayEquals(data.copyOfRange(0, 1000), copy.copyOfRange(0, 1000))
            assertArrayEquals(data.copyOfRange(data.size - 1000, data.size), copy.copyOfRange(data.size - 1000, data.size))
            assertEquals(0.toByte(), copy[5 * mb])
            assertTrue("read ${r.bytesRead}", r.bytesRead < 2 * mb)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `small files are copied whole and ranges merge`() {
        assertEquals(listOf(0L until 1000L), TagRegions.plan(reader(ByteArray(1000))))
        assertEquals(listOf(0L..20L, 30L..40L), TagRegions.merge(listOf(10L..20L, 0L..12L, 30L..40L)))
    }
}
