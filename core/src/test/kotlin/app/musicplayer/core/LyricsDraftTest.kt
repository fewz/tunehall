package app.musicplayer.core

import app.musicplayer.core.lyrics.DraftLine
import app.musicplayer.core.lyrics.Lrc
import app.musicplayer.core.lyrics.LyricsDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsDraftTest {

    @Test
    fun `plain text becomes untimed lines, blank edges trimmed`() {
        val d = LyricsDraft.parse("\n\nFirst line\n\nSecond line\n\n")
        assertEquals(listOf(DraftLine(null, "First line"), DraftLine(null, ""), DraftLine(null, "Second line")), d.lines)
        assertEquals(0, d.syncedCount)
    }

    @Test
    fun `sync one line at a time keeps the rest`() {
        var d = LyricsDraft.parse("[ar:Harbor Lane]\nOne\nTwo\nThree")
        d = d.stamp(0, 1_000)
        assertTrue(d.isPartlySynced)
        assertEquals(1, d.nextUnsynced())
        d = d.stamp(1, 4_250)

        val text = d.toLrc()
        assertEquals("[ar:Harbor Lane]\n[00:01.00]One\n[00:04.25]Two\nThree\n", text)

        // Reopening the saved file gives back the same draft, including the unsynced line.
        assertEquals(d, LyricsDraft.parse(text))
    }

    @Test
    fun `fully synced draft reads back in the player`() {
        val d = LyricsDraft.parse("A\nB").stamp(0, 500).stamp(1, 2_000).withOffset(-300)
        assertTrue(d.isFullySynced)
        val lyrics = Lrc.parse(d.toLrc())
        assertTrue(lyrics.synced)
        assertEquals(-300L, lyrics.offsetMs)
        assertEquals(listOf(500L, 2_000L), lyrics.lines.map { it.timeMs })
    }

    @Test
    fun `repeated timestamps expand and sort`() {
        val d = LyricsDraft.parse("[00:30.00][01:30.00]Chorus\n[00:10.00]Verse")
        assertEquals(listOf(10_000L, 30_000L, 90_000L), d.lines.map { it.timeMs })
        assertEquals(listOf("Verse", "Chorus", "Chorus"), d.lines.map { it.text })
    }

    @Test
    fun `positive offset is written with a plus sign and clear works`() {
        val d = LyricsDraft.parse("[offset:+200]\n[00:01.00]Hi")
        assertEquals(200L, d.offsetMs)
        assertTrue(d.toLrc().startsWith("[offset:+200]\n"))
        val cleared = d.clearAllTimes()
        assertFalse(cleared.isPartlySynced)
        assertEquals(0, cleared.syncedCount)
        assertEquals(-1, d.nextUnsynced())
    }
}
