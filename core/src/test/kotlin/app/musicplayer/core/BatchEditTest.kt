package app.musicplayer.core

import app.musicplayer.core.model.Song
import app.musicplayer.core.tags.BatchEdit
import app.musicplayer.core.tags.ListChange
import app.musicplayer.core.tags.TagMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchEditTest {
    private val a = Song("s", "a.flac", 1, 1, "A", genres = listOf("Rock", "Indie"), tags = listOf("chill"))
    private val b = Song("s", "b.flac", 1, 1, "B", genres = listOf("Jazz"), tags = emptyList())

    @Test
    fun `adding and removing keeps each song's other values`() {
        val edit = BatchEdit(genres = ListChange(add = listOf("Live"), remove = setOf("rock")), tags = ListChange(add = listOf("Chill")))
        val ea = edit.forSong(a)
        val eb = edit.forSong(b)
        assertEquals(listOf("Indie", "Live"), ea.genres)
        assertEquals(listOf("chill"), ea.tags) // already there, case-insensitive
        assertEquals(listOf("Jazz", "Live"), eb.genres)
        assertEquals(listOf("Chill"), eb.tags)
    }

    @Test
    fun `untouched fields stay null so files keep their values`() {
        val edit = BatchEdit(album = "Low Tide Radio").forSong(a)
        assertEquals("Low Tide Radio", edit.album)
        assertNull(edit.title)
        assertNull(edit.genres)

        val map = TagMapping.applyEdit(mapOf("TITLE" to arrayOf("Keep me"), "REPLAYGAIN_TRACK_GAIN" to arrayOf("-6 dB")), edit)
        assertEquals("Keep me", map["TITLE"]!!.single())
        assertEquals("-6 dB", map["REPLAYGAIN_TRACK_GAIN"]!!.single())
        assertEquals("Low Tide Radio", map["ALBUM"]!!.single())
    }

    @Test
    fun `validation catches bad numbers`() {
        assertTrue(BatchEdit(year = "1997", track = "4/12", disc = "1").validate().isEmpty())
        assertEquals(3, BatchEdit(year = "97s", track = "four", disc = "1-2").validate().size)
        assertTrue(BatchEdit().isEmpty)
    }
}
