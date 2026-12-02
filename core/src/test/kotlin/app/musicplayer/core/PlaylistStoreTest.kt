package app.musicplayer.core

import app.musicplayer.core.playlist.PlaylistStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistStoreTest {
    private val fs = MemoryFileSystem()
    private val store = PlaylistStore("home", fs)

    @Test
    fun `create, list, load and save`() {
        assertEquals(emptyList<String>(), store.list())
        val p = store.create("Rainy day", listOf("Harbor Lane/Low Tide Radio/04 Northern Lights.flac"))
        assertEquals("Playlists/Rainy day.m3u8", p.path)
        assertEquals("Rainy day", p.name)

        fs.put("Playlists/notes.txt")
        fs.put("Playlists/Old.m3u")
        assertEquals(listOf("Playlists/Old.m3u", "Playlists/Rainy day.m3u8"), store.list())

        val loaded = store.load(p.path)
        assertEquals(p.songPaths, loaded.songPaths)
        assertTrue(fs.readBytes(p.path).decodeToString().contains("../Harbor Lane/Low Tide Radio/04 Northern Lights.flac"))

        store.save(loaded.copy(songPaths = loaded.songPaths + "x.mp3"))
        assertEquals(2, store.load(p.path).songPaths.size)
    }

    @Test
    fun `names are made unique and safe`() {
        assertEquals("Playlists/Rock_Pop.m3u8", store.create("Rock/Pop").path)
        assertEquals("Playlists/Rock_Pop (2).m3u8", store.create("Rock/Pop").path)
        assertEquals("Playlist.m3u8", PlaylistStore.fileName("  ..  "))
    }

    @Test
    fun `rename moves the file, delete removes it`() {
        val p = store.create("Old name", listOf("a.flac"))
        val renamed = store.rename(p, "New name")
        assertEquals("Playlists/New name.m3u8", renamed.path)
        assertFalse(fs.exists(p.path))
        assertEquals(listOf("a.flac"), store.load(renamed.path).songPaths)
        assertEquals(renamed, store.rename(renamed, "New name"))

        store.delete(renamed)
        assertEquals(emptyList<String>(), store.list())
    }
}
