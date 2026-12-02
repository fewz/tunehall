package app.musicplayer.core

import app.musicplayer.core.stats.StatsFile
import app.musicplayer.core.stats.StatsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsTest {

    @Test
    fun `newer favorite change wins, counts take the max`() {
        val phoneA = StatsFile()
            .withFavorite("a.flac", true, now = 100)
            .withPlay("a.flac", now = 100).withPlay("a.flac", now = 150).withPlay("a.flac", now = 160)
        val phoneB = StatsFile()
            .withFavorite("a.flac", false, now = 200)
            .withPlay("a.flac", now = 300)
            .withFavorite("b.flac", true, now = 50)

        val merged = phoneA.mergedWith(phoneB)
        assertFalse(merged["a.flac"].favorite)
        assertEquals(3, merged["a.flac"].playCount)
        assertEquals(300L, merged["a.flac"].lastPlayed)
        assertEquals(setOf("b.flac"), merged.favorites)
        assertEquals(merged, phoneB.mergedWith(phoneA))
    }

    @Test
    fun `store merges with what is already on the share`() {
        val fs = MemoryFileSystem()
        val store = StatsStore(fs)
        assertEquals(StatsFile(), store.load())

        store.saveMerged(StatsFile().withFavorite("other-phone.flac", true, 10))
        val result = store.saveMerged(StatsFile().withFavorite("mine.flac", true, 20))

        assertEquals(setOf("other-phone.flac", "mine.flac"), result.favorites)
        assertEquals(result, store.load())
        assertTrue(fs.files.keys.contains(StatsStore.PATH))
    }

    @Test
    fun `nothing is written when the share already has everything`() {
        val fs = MemoryFileSystem()
        val store = StatsStore(fs)
        val local = StatsFile().withFavorite("a.flac", true, 10)
        store.saveMerged(local)
        val before = fs.files.getValue(StatsStore.PATH)

        store.saveMerged(local) // same data again: no new write
        assertTrue(before === fs.files.getValue(StatsStore.PATH))

        store.saveMerged(StatsFile()) // empty local copy (new phone): the share's data is kept as is
        assertTrue(before === fs.files.getValue(StatsStore.PATH))
        assertEquals(setOf("a.flac"), store.load().favorites)
    }

    @Test
    fun `corrupt file is kept aside instead of overwritten`() {
        val fs = MemoryFileSystem()
        fs.put(StatsStore.PATH, "{broken")
        assertEquals(StatsFile(), StatsStore(fs).load())
        assertTrue(fs.files.keys.any { it.startsWith("${StatsStore.PATH}.corrupt-") })
    }
}
