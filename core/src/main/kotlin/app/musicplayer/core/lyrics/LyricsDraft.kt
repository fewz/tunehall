package app.musicplayer.core.lyrics

/** One line in the editor. [timeMs] is null until the line is synced. */
data class DraftLine(val timeMs: Long?, val text: String)

/**
 * Lyrics being edited. Unlike [Lyrics] it keeps untimed lines next to timed ones, so a song can be
 * synced one line at a time without losing the rest.
 */
data class LyricsDraft(
    val lines: List<DraftLine> = emptyList(),
    val offsetMs: Long = 0,
    /** LRC header tags such as ti, ar, al (kept as they were; `offset` is held in [offsetMs]). */
    val meta: Map<String, String> = emptyMap(),
) {
    val syncedCount: Int get() = lines.count { it.timeMs != null }
    val isFullySynced: Boolean get() = lines.isNotEmpty() && syncedCount == lines.size
    val isPartlySynced: Boolean get() = syncedCount in 1 until lines.size
    val isBlank: Boolean get() = lines.all { it.text.isBlank() }

    /** Sets the time of line [index]. */
    fun stamp(index: Int, timeMs: Long): LyricsDraft =
        if (index !in lines.indices) this
        else copy(lines = lines.toMutableList().also { it[index] = it[index].copy(timeMs = timeMs.coerceAtLeast(0)) })

    fun clearTime(index: Int): LyricsDraft =
        if (index !in lines.indices) this
        else copy(lines = lines.toMutableList().also { it[index] = it[index].copy(timeMs = null) })

    fun clearAllTimes(): LyricsDraft = copy(lines = lines.map { it.copy(timeMs = null) })

    fun withOffset(ms: Long): LyricsDraft = copy(offsetMs = ms)

    /** First line without a time at or after [from], or -1. */
    fun nextUnsynced(from: Int = 0): Int =
        (from.coerceAtLeast(0) until lines.size).firstOrNull { lines[it].timeMs == null } ?: -1

    /**
     * LRC text to save. Synced lines get their timestamp; lines not synced yet are written without one
     * (players show them only in plain mode, and the editor keeps them when the file is opened again).
     */
    fun toLrc(): String = buildString {
        for ((key, value) in meta) if (key != "offset") append("[$key:$value]\n")
        if (offsetMs != 0L) append("[offset:${if (offsetMs > 0) "+" else ""}$offsetMs]\n")
        for (line in lines) {
            line.timeMs?.let { append(Lrc.formatTime(it)) }
            append(line.text).append('\n')
        }
    }

    companion object {
        private val timeTag = Regex("""^\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val metaTag = Regex("""^\[([A-Za-z#]+):(.*)]$""")
        private val wordTag = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

        /** Reads LRC or plain text. Lines with several timestamps become one line per timestamp. */
        fun parse(text: String): LyricsDraft {
            val meta = LinkedHashMap<String, String>()
            val lines = ArrayList<DraftLine>()
            for (raw in text.removePrefix("﻿").lines()) {
                var rest = raw.trimEnd('\r').trim()
                val times = ArrayList<Long>()
                while (true) {
                    val m = timeTag.find(rest) ?: break
                    times += toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                    rest = rest.substring(m.range.last + 1)
                }
                if (times.isNotEmpty()) {
                    val lyric = rest.replace(wordTag, "").trim()
                    times.forEach { lines += DraftLine(it, lyric) }
                    continue
                }
                val m = metaTag.matchEntire(rest)
                if (m != null) meta[m.groupValues[1].lowercase()] = m.groupValues[2].trim()
                else lines += DraftLine(null, rest)
            }
            val offset = meta.remove("offset")?.trim()?.removePrefix("+")?.toLongOrNull() ?: 0L
            // Repeated choruses written as "[01:00][02:00]text" come out of order; put timed lines in time order
            // only when every line is timed (otherwise untimed lines would lose their place).
            val ordered = if (lines.isNotEmpty() && lines.all { it.timeMs != null }) lines.sortedBy { it.timeMs } else lines
            val trimmed = ordered.dropWhile { it.timeMs == null && it.text.isEmpty() }.dropLastWhile { it.timeMs == null && it.text.isEmpty() }
            return LyricsDraft(trimmed, offset, meta)
        }

        fun from(lyrics: Lyrics): LyricsDraft = LyricsDraft(
            lines = lyrics.lines.map { DraftLine(it.timeMs.takeIf { t -> lyrics.synced && t >= 0 }, it.text) },
            offsetMs = lyrics.offsetMs,
            meta = lyrics.meta - "offset",
        )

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
}
