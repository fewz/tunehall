package app.musicplayer.core

import app.musicplayer.core.lyrics.LrcLibClient
import app.musicplayer.core.lyrics.LyricsLoader
import app.musicplayer.core.lyrics.LyricsOrigin
import app.musicplayer.core.lyrics.LyricsResult
import app.musicplayer.core.lyrics.NotFoundMemory
import app.musicplayer.core.model.Song
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsLoaderTest {
    private val server = MockWebServer().apply { start() }
    private val client = LrcLibClient(OkHttpClient(), "test", server.url("/").toString().trimEnd('/'))
    private val song = Song("s", "Harbor Lane/Northern Lights.flac", 1, 1, "Northern Lights", "Harbor Lane", durationMs = 222_000)

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `sidecar lrc wins and needs no network`() {
        val fs = MemoryFileSystem()
        fs.put(song.lrcPath, "﻿[00:01.00]Hello\n[00:03.50]World")
        val loader = LyricsLoader({ _, _ -> "embedded" }, client, NotFoundMemory(null))

        val result = loader.load(song.copy(hasLrc = true), fs, allowOnline = true, autoSave = true) as LyricsResult.Found
        assertEquals(LyricsOrigin.File, result.loaded.origin)
        assertEquals(listOf("Hello", "World"), result.loaded.lyrics.lines.map { it.text })
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `embedded lyrics come before LRCLIB`() {
        val loader = LyricsLoader({ _, _ -> "Line one\nLine two" }, client, NotFoundMemory(null))
        val result = loader.load(song, MemoryFileSystem(), allowOnline = true, autoSave = true) as LyricsResult.Found
        assertEquals(LyricsOrigin.Embedded, result.loaded.origin)
        assertFalse(result.loaded.lyrics.synced)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `LRCLIB result is saved next to the song`() {
        server.enqueue(MockResponse().setBody("""{"id":1,"trackName":"Northern Lights","artistName":"Harbor Lane","syncedLyrics":"[00:01.00]Hi"}"""))
        val fs = MemoryFileSystem()
        val loader = LyricsLoader(null, client, NotFoundMemory(null))

        val result = loader.load(song, fs, allowOnline = true, autoSave = true) as LyricsResult.Found
        assertEquals(LyricsOrigin.LrcLib, result.loaded.origin)
        assertEquals("Harbor Lane/Northern Lights.lrc", result.loaded.lrcPath)
        val saved = fs.files.getValue(song.lrcPath).data.decodeToString()
        assertTrue(saved.contains("[00:01.00]Hi"))
        assertTrue(saved.contains("[ar:Harbor Lane]"))

        // Next load reads the file instead of asking LRCLIB again.
        val again = loader.load(song.copy(hasLrc = true), fs, allowOnline = true, autoSave = true) as LyricsResult.Found
        assertEquals(LyricsOrigin.File, again.loaded.origin)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `not found is remembered, a forced reload asks again`() {
        var now = 1_000L
        val memory = NotFoundMemory(null, ttlMs = 10_000, clock = { now })
        val loader = LyricsLoader(null, client, memory)
        repeat(2) {
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setBody("[]"))
        }

        assertTrue(loader.load(song, MemoryFileSystem(), allowOnline = true, autoSave = true) is LyricsResult.NotFound)
        assertTrue(loader.load(song, MemoryFileSystem(), allowOnline = true, autoSave = true) is LyricsResult.NotFound)
        assertEquals(2, server.requestCount) // second load answered from memory

        loader.load(song, MemoryFileSystem(), allowOnline = true, autoSave = true, force = true)
        assertEquals(4, server.requestCount)

        now += 20_000 // memory expired
        assertFalse(memory.contains(song.key))
    }

    @Test
    fun `server error is a failure, not remembered as not found`() {
        server.enqueue(MockResponse().setResponseCode(500))
        val memory = NotFoundMemory(null)
        val result = LyricsLoader(null, client, memory).load(song, MemoryFileSystem(), allowOnline = true, autoSave = true)
        assertTrue(result is LyricsResult.Failed)
        assertFalse(memory.contains(song.key))
    }

    @Test
    fun `offline mode skips LRCLIB`() {
        val result = LyricsLoader(null, client, NotFoundMemory(null)).load(song, MemoryFileSystem(), allowOnline = false, autoSave = true)
        assertEquals(LyricsResult.NotFound(offline = true), result)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `legacy Windows-1252 lrc files decode`() {
        val bytes = "[00:01.00]Café".toByteArray(charset("windows-1252"))
        assertEquals("[00:01.00]Café", LyricsLoader.decodeText(bytes))
    }
}
