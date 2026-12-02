package app.musicplayer.core

import app.musicplayer.core.library.IndexStore
import app.musicplayer.core.library.LibraryIndex
import app.musicplayer.core.model.Song
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IndexStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `save and load round-trip`() {
        val store = IndexStore(tmp.root.resolve("library-index.json"))
        val index = LibraryIndex().withSource(
            "home",
            listOf(Song("home", "a/b.flac", 5, 10, "B", genres = listOf("Rock"), tags = listOf("chill"), year = 1999)),
        )
        store.save(index)
        assertEquals(index, store.load())
    }

    @Test
    fun `missing or corrupt file gives an empty index`() {
        val file = tmp.root.resolve("library-index.json")
        assertEquals(LibraryIndex(), IndexStore(file).load())
        file.writeText("{not json")
        assertEquals(LibraryIndex(), IndexStore(file).load())
    }
}
