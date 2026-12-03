package app.musicplayer.core

import app.musicplayer.core.library.Library
import app.musicplayer.core.library.NameMatch
import app.musicplayer.core.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NameMatchTest {

    private val names = listOf("Hollow Bones", "Low Tide Radio", "Night Bus Home", "low light sessions", "", "Below Zero")

    private fun rank(q: String, limit: Int = NameMatch.DEFAULT_LIMIT) = NameMatch.rank(q, names, limit) { it }

    @Test
    fun `blank query keeps order and drops blank names`() {
        assertEquals(listOf("Hollow Bones", "Low Tide Radio", "Night Bus Home", "low light sessions", "Below Zero"), rank("  "))
    }

    @Test
    fun `matches ignore case and put prefix matches first`() {
        assertEquals(listOf("Low Tide Radio", "low light sessions", "Hollow Bones", "Below Zero"), rank("LOW"))
    }

    @Test
    fun `no match gives empty list`() {
        assertEquals(emptyList<String>(), rank("zzz"))
    }

    @Test
    fun `limit caps the result`() {
        assertEquals(listOf("Low Tide Radio", "low light sessions"), rank("low", limit = 2))
    }

    @Test
    fun `exact match ignores case and spaces`() {
        assertTrue(NameMatch.isExact(" low tide radio ", names))
        assertFalse(NameMatch.isExact("low tide", names))
        assertFalse(NameMatch.isExact("   ", names))
    }

    @Test
    fun `album artists fall back to artist and merge casing`() {
        fun song(path: String, artist: String, albumArtist: String, album: String) =
            Song("s", path, 1, 1, path, artist = artist, album = album, albumArtist = albumArtist)
        val library = Library(
            listOf(
                song("a", "Harbor Lane", "", "Low Tide Radio"),
                song("b", "Guest", "harbor lane", "Low Tide Radio"),
                song("c", "Mira Okafor", "Various Artists", "Mix"),
                song("d", "", "", "Loose"),
            )
        )
        val byName = library.albumArtists.associateBy { it.name.lowercase() }
        assertEquals(setOf("harbor lane", "various artists"), byName.keys)
        assertEquals(1, byName.getValue("harbor lane").albumCount)
        assertEquals(2, byName.getValue("harbor lane").songCount)
    }
}
