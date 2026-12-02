package app.musicplayer.core

import app.musicplayer.core.library.LibraryScanner
import app.musicplayer.core.library.TagReader
import app.musicplayer.core.model.SongTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LibraryScannerTest {

    private val reads = mutableListOf<String>()
    private val reader = TagReader { _, entry ->
        reads.add(entry.path)
        if (entry.name.startsWith("broken")) throw IOException("bad file")
        SongTags(title = "T:" + entry.name, artist = "A", genres = listOf("Rock"), durationMs = 1000)
    }
    private val scanner = LibraryScanner(reader)

    private fun fs() = MemoryFileSystem().apply {
        put("Harbor Lane/Low Tide Radio/04 Northern Lights.flac")
        put("Harbor Lane/Low Tide Radio/04 Northern Lights.lrc")
        put("Harbor Lane/Low Tide Radio/cover.jpg")
        put("Juno Vale/01 Fruit.MP3")
        put(".musicplayer/stats.json")
        put("@eaDir/thumb.flac")
        put("broken.ogg")
    }

    @Test
    fun `first scan reads every audio file and skips hidden folders`() {
        val result = scanner.scan("src", fs(), emptyList())
        assertEquals(
            setOf("Harbor Lane/Low Tide Radio/04 Northern Lights.flac", "Juno Vale/01 Fruit.MP3", "broken.ogg"),
            result.songs.map { it.path }.toSet(),
        )
        assertEquals(3, result.added)
        assertEquals(listOf("broken.ogg"), result.failed)
        val northern = result.songs.first { it.path.endsWith("Northern Lights.flac") }
        assertTrue(northern.hasLrc)
        assertEquals("T:04 Northern Lights.flac", northern.title)
        assertEquals("broken", result.songs.first { it.path == "broken.ogg" }.title)
    }

    @Test
    fun `songs show up while scanning, before their tags are read`() {
        val partials = mutableListOf<List<app.musicplayer.core.model.Song>>()
        val result = scanner.scan("src", fs(), emptyList(), onPartial = { partials += it }, partialIntervalMs = 0)

        // The first update comes from the folder walk, before any tags were read: file names only.
        val first = partials.first()
        assertTrue(first.isNotEmpty())
        assertTrue(first.all { it.tagsPending })
        first.forEach { assertEquals(it.fileName.substringBeforeLast('.'), it.title) }

        // Later updates fill in tags while keeping every song visible.
        val afterWalk = partials.dropWhile { list -> list.all { it.tagsPending } }
        assertTrue(afterWalk.isNotEmpty())
        afterWalk.forEach { assertEquals(3, it.size) }
        assertTrue(afterWalk.first().any { !it.tagsPending } && afterWalk.first().any { it.tagsPending })

        // The final result has everything read.
        assertTrue(result.songs.none { it.tagsPending })
    }

    @Test
    fun `an interrupted scan's placeholders are read next time`() {
        val fs = fs()
        var placeholders = emptyList<app.musicplayer.core.model.Song>()
        runCatching {
            var calls = 0
            scanner.scan("src", fs, emptyList(), onPartial = { placeholders = it }, partialIntervalMs = 0, isCancelled = { ++calls > 4 })
        }
        assertTrue(placeholders.isNotEmpty() && placeholders.all { it.tagsPending })
        reads.clear()

        val result = scanner.scan("src", fs, placeholders)
        assertTrue(result.songs.none { it.tagsPending })
        assertTrue(reads.containsAll(placeholders.map { it.path }))
    }

    @Test
    fun `nothing is emitted when a rescan finds no changes`() {
        val fs = fs()
        val first = scanner.scan("src", fs, emptyList())
        var emitted = 0
        scanner.scan("src", fs, first.songs, onPartial = { emitted++ }, partialIntervalMs = 0)
        assertEquals(0, emitted)
    }

    @Test
    fun `second scan only reads new or changed files`() {
        val fs = fs()
        val first = scanner.scan("src", fs, emptyList())
        reads.clear()

        fs.put("Juno Vale/01 Fruit.MP3", content = "changed!", modified = 2)
        fs.put("New/song.opus")
        fs.delete("broken.ogg")
        fs.delete("Harbor Lane/Low Tide Radio/04 Northern Lights.lrc")

        val second = scanner.scan("src", fs, first.songs)
        assertEquals(setOf("Juno Vale/01 Fruit.MP3", "New/song.opus"), reads.toSet())
        assertEquals(1, second.added)
        assertEquals(1, second.updated)
        assertEquals(1, second.removed)
        assertFalse(second.songs.first { it.path.endsWith("Northern Lights.flac") }.hasLrc)
    }
}
