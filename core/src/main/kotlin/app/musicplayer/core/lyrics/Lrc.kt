package app.musicplayer.core.lyrics

/** One lyric line. [timeMs] is -1 for unsynced lyrics. */
data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(
    val lines: List<LyricLine>,
    val synced: Boolean,
    /** LRC `[offset:]` in ms. Positive = lyrics appear earlier. */
    val offsetMs: Long = 0,
    val meta: Map<String, String> = emptyMap(),
) {
    /** Index of the line to highlight at [positionMs], or -1 before the first line / for unsynced lyrics. */
    fun indexAt(positionMs: Long): Int {
        if (!synced || lines.isEmpty()) return -1
        val t = positionMs + offsetMs
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= t) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }
}

/** Parser and writer for `.lrc` files (synced or plain). */
object Lrc {
    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val metaTag = Regex("""^\[([A-Za-z#]+):(.*)]$""")
    private val wordTag = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

    fun parse(text: String): Lyrics {
        val timed = ArrayList<LyricLine>()
        val plain = ArrayList<String>()
        val meta = LinkedHashMap<String, String>()

        for (rawLine in text.removePrefix("﻿").lines()) {
            val line = rawLine.trimEnd('\r')
            var rest = line.trimStart()
            val times = ArrayList<Long>()
            while (true) {
                val m = timeTag.find(rest)?.takeIf { it.range.first == 0 } ?: break
                times.add(toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3]))
                rest = rest.substring(m.range.last + 1)
            }
            if (times.isNotEmpty()) {
                val lyric = rest.replace(wordTag, "").trim()
                times.forEach { timed.add(LyricLine(it, lyric)) }
                continue
            }
            val m = metaTag.matchEntire(line.trim())
            if (m != null) {
                meta[m.groupValues[1].lowercase()] = m.groupValues[2].trim()
            } else {
                plain.add(line.trim())
            }
        }

        val offset = meta["offset"]?.trim()?.removePrefix("+")?.toLongOrNull() ?: 0L
        if (timed.isNotEmpty()) {
            return Lyrics(timed.sortedBy { it.timeMs }, synced = true, offsetMs = offset, meta = meta)
        }
        val trimmed = plain.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }
        return Lyrics(trimmed.map { LyricLine(-1, it) }, synced = false, offsetMs = offset, meta = meta)
    }

    fun format(lyrics: Lyrics): String = buildString {
        for (key in listOf("ti", "ar", "al", "by")) lyrics.meta[key]?.let { append("[$key:$it]\n") }
        if (lyrics.offsetMs != 0L) append("[offset:${lyrics.offsetMs}]\n")
        for (line in lyrics.lines) {
            if (lyrics.synced && line.timeMs >= 0) append(formatTime(line.timeMs))
            append(line.text).append('\n')
        }
    }

    /** `[mm:ss.xx]` */
    fun formatTime(ms: Long): String {
        val total = ms.coerceAtLeast(0)
        val m = total / 60_000
        val s = (total / 1000) % 60
        val cs = (total % 1000) / 10
        return "[%02d:%02d.%02d]".format(m, s, cs)
    }

    private fun toMs(min: String, sec: String, frac: String): Long {
        val fracMs = when (frac.length) {
            0 -> 0
            1 -> frac.toInt() * 100
            2 -> frac.toInt() * 10
            else -> frac.take(3).toInt()
        }
        return min.toLong() * 60_000 + sec.toLong() * 1000 + fracMs
    }
}
