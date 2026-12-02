package app.musicplayer.core

import app.musicplayer.core.playlist.M3u
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class M3uTest {

    @Test
    fun `parses entries relative to the playlist folder`() {
        val text = """
            #EXTM3U
            #EXTINF:222,Harbor Lane - Northern Lights
            ../Harbor Lane/Low Tide Radio/04 Northern Lights.flac
            ..\Juno Vale\Glass Orchard\01 Fruit of Glass.mp3
            https://example.com/stream.mp3
            C:\Music\absolute.mp3
            ./Local.mp3
        """.trimIndent()
        assertEquals(
            listOf(
                "Harbor Lane/Low Tide Radio/04 Northern Lights.flac",
                "Juno Vale/Glass Orchard/01 Fruit of Glass.mp3",
                "Playlists/Local.mp3",
            ),
            M3u.parse(text, "Playlists/Rainy day.m3u8"),
        )
    }

    @Test
    fun `writes relative paths`() {
        val out = M3u.write(
            listOf("Harbor Lane/Low Tide Radio/04 Northern Lights.flac", "Playlists/Local.mp3"),
            "Playlists/Rainy day.m3u8",
            mapOf("Playlists/Local.mp3" to "Local"),
        )
        assertEquals(
            "#EXTM3U\n../Harbor Lane/Low Tide Radio/04 Northern Lights.flac\n#EXTINF:-1,Local\nLocal.mp3\n",
            out,
        )
    }

    @Test
    fun `write then parse returns the same paths`() {
        val songs = listOf("a/b/c.flac", "a/d.mp3", "e.ogg")
        assertEquals(songs, M3u.parse(M3u.write(songs, "x/y/list.m3u8"), "x/y/list.m3u8"))
        assertEquals(songs, M3u.parse(M3u.write(songs, "list.m3u8"), "list.m3u8"))
    }

    @Test
    fun `refuses paths above the source root`() {
        assertNull(M3u.normalize("../outside.mp3"))
        assertEquals(emptyList<String>(), M3u.parse("../../x.mp3", "Playlists/p.m3u8"))
    }
}
