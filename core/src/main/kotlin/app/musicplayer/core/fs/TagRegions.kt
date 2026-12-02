package app.musicplayer.core.fs

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Works out which byte ranges of an audio file hold its tags and stream info, so a network file can be
 * copied into a local *sparse* file (same size, only those ranges filled in) that TagLib can read like the
 * real thing. Audio data in between stays as holes and is never downloaded.
 *
 * Understands ID3v2 (MP3, also in front of FLAC), FLAC metadata blocks, MP4/M4A atoms and RIFF/AIFF chunks.
 * Always adds the first and last [EDGE] bytes (ID3v1, APEv2, Ogg comment and last page).
 */
object TagRegions {
    const val EDGE = 256 * 1024
    /** Files this small are just copied whole. */
    const val SMALL_FILE = 2L * 1024 * 1024
    /** Upper limit for one tag region (huge embedded artwork). */
    const val MAX_REGION = 32L * 1024 * 1024
    /** Audio after the tag, for the first frames / Xing header TagLib reads for the duration. */
    private const val AFTER_TAG = 64 * 1024

    fun plan(reader: RandomAccessReader): List<LongRange> {
        val size = reader.size
        if (size <= 0) return emptyList()
        if (size <= SMALL_FILE) return listOf(0 until size)

        val ranges = ArrayList<LongRange>()
        fun add(start: Long, length: Long) {
            val s = start.coerceIn(0, size)
            val e = (start + length.coerceAtMost(MAX_REGION)).coerceIn(0, size)
            if (e > s) ranges += s until e
        }
        add(0, EDGE.toLong())
        add(size - EDGE, EDGE.toLong())

        val p = Peeker(reader)
        var pos = 0L
        // One or more ID3v2 tags in front (some files have two).
        while (true) {
            val h = p.bytes(pos, 10) ?: break
            if (!(h[0] == 'I'.code.toByte() && h[1] == 'D'.code.toByte() && h[2] == '3'.code.toByte())) break
            val footer = if (h[5].toInt() and 0x10 != 0) 10 else 0
            val tagSize = 10L + synchsafe(h, 6) + footer
            add(pos, tagSize + AFTER_TAG)
            pos += tagSize
        }

        val magic = p.bytes(pos, 12)
        when {
            magic == null -> {}
            magic.ascii(0, 4) == "fLaC" -> flac(p, pos + 4, ::add)
            magic.ascii(4, 4) == "ftyp" -> mp4(p, pos, size, ::add)
            magic.ascii(0, 4) == "RIFF" && magic.ascii(8, 4) == "WAVE" -> chunks(p, pos + 12, size, littleEndian = true, ::add)
            magic.ascii(0, 4) == "FORM" && magic.ascii(8, 4).startsWith("AIF") -> chunks(p, pos + 12, size, littleEndian = false, ::add)
        }
        return merge(ranges)
    }

    /** Copies [path]'s tag regions into [target] as a sparse file of the same size. */
    fun copySparse(fs: MusicFileSystem, path: String, target: File) {
        fs.openReader(path).use { reader -> copySparse(reader, target) }
    }

    fun copySparse(reader: RandomAccessReader, target: File) {
        val regions = plan(reader)
        RandomAccessFile(target, "rw").use { out ->
            out.setLength(reader.size)
            val buf = ByteArray(256 * 1024)
            for (r in regions) {
                var pos = r.first
                while (pos <= r.last) {
                    val want = minOf(buf.size.toLong(), r.last - pos + 1).toInt()
                    val n = reader.read(pos, buf, 0, want)
                    if (n <= 0) throw IOException("Unexpected end of file at $pos of ${reader.size}")
                    out.seek(pos)
                    out.write(buf, 0, n)
                    pos += n
                }
            }
        }
    }

    private fun flac(p: Peeker, start: Long, add: (Long, Long) -> Unit) {
        var pos = start
        repeat(256) {
            val h = p.bytes(pos, 4) ?: return
            val last = h[0].toInt() and 0x80 != 0
            val length = ((h[1].toLong() and 0xFF) shl 16) or ((h[2].toLong() and 0xFF) shl 8) or (h[3].toLong() and 0xFF)
            add(pos, 4 + length)
            pos += 4 + length
            if (last) {
                add(pos, AFTER_TAG.toLong())
                return
            }
        }
    }

    private fun mp4(p: Peeker, start: Long, size: Long, add: (Long, Long) -> Unit) {
        var pos = start
        repeat(512) {
            if (pos + 8 > size) return
            val h = p.bytes(pos, 16) ?: p.bytes(pos, 8) ?: return
            var atomSize = u32(h, 0, littleEndian = false)
            val type = h.ascii(4, 4)
            var header = 8L
            if (atomSize == 1L && h.size >= 16) {
                atomSize = u64(h, 8); header = 16
            } else if (atomSize == 0L) {
                atomSize = size - pos
            }
            if (atomSize < header) return
            // Audio samples stay out; everything else (moov with the tags, free, etc.) comes in.
            add(pos, if (type == "mdat") header else atomSize)
            pos += atomSize
        }
    }

    private fun chunks(p: Peeker, start: Long, size: Long, littleEndian: Boolean, add: (Long, Long) -> Unit) {
        var pos = start
        repeat(512) {
            if (pos + 8 > size) return
            val h = p.bytes(pos, 8) ?: return
            val id = h.ascii(0, 4)
            val length = u32(h, 4, littleEndian)
            val isAudio = id == "data" || id == "SSND"
            add(pos, if (isAudio) 8 + minOf(length, AFTER_TAG.toLong()) else 8 + length)
            pos += 8 + length + (length and 1)
        }
    }

    /** Merges overlapping or touching ranges. */
    internal fun merge(ranges: List<LongRange>): List<LongRange> {
        val sorted = ranges.sortedBy { it.first }
        val out = ArrayList<LongRange>()
        for (r in sorted) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.last + 1) {
                out[out.lastIndex] = last.first..maxOf(last.last, r.last)
            } else out += r
        }
        return out
    }

    private fun synchsafe(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0x7F) shl 21) or ((b[o + 1].toLong() and 0x7F) shl 14) or
            ((b[o + 2].toLong() and 0x7F) shl 7) or (b[o + 3].toLong() and 0x7F)

    private fun u32(b: ByteArray, o: Int, littleEndian: Boolean): Long {
        val x = IntArray(4) { b[o + it].toInt() and 0xFF }
        return if (littleEndian) (x[0].toLong() or (x[1].toLong() shl 8) or (x[2].toLong() shl 16) or (x[3].toLong() shl 24))
        else ((x[0].toLong() shl 24) or (x[1].toLong() shl 16) or (x[2].toLong() shl 8) or x[3].toLong())
    }

    private fun u64(b: ByteArray, o: Int): Long = (u32(b, o, false) shl 32) or u32(b, o + 4, false)

    private fun ByteArray.ascii(o: Int, n: Int): String =
        if (o + n > size) "" else String(this, o, n, Charsets.ISO_8859_1)

    /** Small header reads, served from one cached block so walking atoms costs few round trips. */
    private class Peeker(private val reader: RandomAccessReader) {
        private var blockStart = -1L
        private var block = ByteArray(0)

        fun bytes(pos: Long, n: Int): ByteArray? {
            if (pos < 0 || pos + n > reader.size) return null
            if (blockStart < 0 || pos < blockStart || pos + n > blockStart + block.size) {
                val len = minOf(64L * 1024, reader.size - pos).toInt()
                val buf = ByteArray(len)
                var got = 0
                while (got < len) {
                    val r = reader.read(pos + got, buf, got, len - got)
                    if (r <= 0) break
                    got += r
                }
                if (got < n) return null
                blockStart = pos
                block = if (got == len) buf else buf.copyOf(got)
            }
            val o = (pos - blockStart).toInt()
            return block.copyOfRange(o, o + n)
        }
    }
}
