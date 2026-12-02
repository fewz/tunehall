package app.musicplayer.core

import app.musicplayer.core.lyrics.Lrc
import app.musicplayer.core.lyrics.LyricLine
import app.musicplayer.core.lyrics.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcTest {

    @Test
    fun `parses synced lines, metadata and offset`() {
        val lyrics = Lrc.parse(
            """
            [ti:Northern Lights]
            [ar:Harbor Lane]
            [offset:+250]
            [00:58.20]We left the porch light on for you
            [01:04.5]The road was wide
            [01:11.100]I counted cars
            """.trimIndent()
        )
        assertTrue(lyrics.synced)
        assertEquals(250L, lyrics.offsetMs)
        assertEquals("Northern Lights", lyrics.meta["ti"])
        assertEquals(
            listOf(
                LyricLine(58_200, "We left the porch light on for you"),
                LyricLine(64_500, "The road was wide"),
                LyricLine(71_100, "I counted cars"),
            ),
            lyrics.lines,
        )
    }

    @Test
    fun `line with several timestamps is repeated and sorted`() {
        val lyrics = Lrc.parse("[00:10.00][00:30.00]Chorus\n[00:20.00]Verse")
        assertEquals(listOf(10_000L, 20_000L, 30_000L), lyrics.lines.map { it.timeMs })
        assertEquals(listOf("Chorus", "Verse", "Chorus"), lyrics.lines.map { it.text })
    }

    @Test
    fun `strips word-level timestamps`() {
        val lyrics = Lrc.parse("[00:01.00]<00:01.00>Hello <00:01.50>world")
        assertEquals("Hello world", lyrics.lines.single().text)
    }

    @Test
    fun `plain text becomes unsynced lyrics`() {
        val lyrics = Lrc.parse("\nFirst line\nSecond line\n\n")
        assertFalse(lyrics.synced)
        assertEquals(listOf("First line", "Second line"), lyrics.lines.map { it.text })
        assertEquals(-1, lyrics.indexAt(10_000))
    }

    @Test
    fun `indexAt finds the current line and applies the offset`() {
        val lyrics = Lyrics(listOf(LyricLine(1000, "a"), LyricLine(2000, "b"), LyricLine(3000, "c")), synced = true)
        assertEquals(-1, lyrics.indexAt(500))
        assertEquals(0, lyrics.indexAt(1000))
        assertEquals(1, lyrics.indexAt(2999))
        assertEquals(2, lyrics.indexAt(10_000))
        assertEquals(1, lyrics.copy(offsetMs = 600).indexAt(1500))
    }

    @Test
    fun `format and parse round-trip`() {
        val original = Lyrics(
            listOf(LyricLine(58_200, "One"), LyricLine(64_450, "Two")),
            synced = true,
            offsetMs = -100,
            meta = mapOf("ti" to "Song", "ar" to "Artist"),
        )
        val text = Lrc.format(original)
        assertEquals("[ti:Song]\n[ar:Artist]\n[offset:-100]\n[00:58.20]One\n[01:04.45]Two\n", text)
        val parsed = Lrc.parse(text)
        assertEquals(original.lines, parsed.lines)
        assertEquals(original.offsetMs, parsed.offsetMs)
    }
}
