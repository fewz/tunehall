package app.musicplayer.core

import app.musicplayer.core.tags.TagEdit
import app.musicplayer.core.tags.TagMapping
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TagMappingTest {

    @Test
    fun `reads multi-valued genres and custom tags`() {
        val tags = TagMapping.fromPropertyMap(
            mapOf(
                "TITLE" to arrayOf("Northern Lights"),
                "ARTIST" to arrayOf("Harbor Lane"),
                "GENRE" to arrayOf("Indie; Folk", "indie"),
                "tags" to arrayOf("chill", "rainy day"),
                "DATE" to arrayOf("2023-05-01"),
                "TRACKNUMBER" to arrayOf("4/12"),
                "DISCNUMBER" to arrayOf("1"),
            ),
            durationMs = 222_000,
        )
        assertEquals("Northern Lights", tags.title)
        assertEquals(listOf("Indie", "Folk"), tags.genres)
        assertEquals(listOf("chill", "rainy day"), tags.tags)
        assertEquals(2023, tags.year)
        assertEquals(4, tags.track)
        assertEquals(1, tags.disc)
        assertEquals(222_000L, tags.durationMs)
    }

    @Test
    fun `edit sets, removes and keeps unknown fields`() {
        val existing = mapOf(
            "TITLE" to arrayOf("Old"),
            "DATE" to arrayOf("2020"),
            "REPLAYGAIN_TRACK_GAIN" to arrayOf("-6.5 dB"),
            "TAGS" to arrayOf("old tag"),
        )
        val out = TagMapping.applyEdit(
            existing,
            TagEdit(title = "New", year = "", genres = listOf("Indie", " indie ", "Folk"), tags = listOf("chill")),
        )
        assertArrayEquals(arrayOf("New"), out["TITLE"])
        assertFalse(out.containsKey("DATE"))
        assertArrayEquals(arrayOf("Indie", "Folk"), out["GENRE"])
        assertArrayEquals(arrayOf("chill"), out["TAGS"])
        assertArrayEquals(arrayOf("-6.5 dB"), out["REPLAYGAIN_TRACK_GAIN"])
    }

    @Test
    fun `custom tags key is configurable`() {
        val tags = TagMapping.fromPropertyMap(mapOf("MOOD" to arrayOf("calm")), 0, customTagsKey = "MOOD")
        assertEquals(listOf("calm"), tags.tags)
        val out = TagMapping.applyEdit(emptyMap(), TagEdit(tags = listOf("x", "y")), customTagsKey = "mood")
        assertArrayEquals(arrayOf("x", "y"), out["MOOD"])
    }
}
