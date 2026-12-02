package app.musicplayer.core

import app.musicplayer.core.lyrics.LrcLibClient
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcLibClientTest {
    private val server = MockWebServer().apply { start() }
    private val client = LrcLibClient(OkHttpClient(), "MusicPlayer/0.1", server.url("/").toString().trimEnd('/'))

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `get returns synced lyrics and sends query and user agent`() {
        server.enqueue(
            MockResponse().setBody(
                """{"id":1,"trackName":"Northern Lights","artistName":"Harbor Lane","duration":222.0,
                   "plainLyrics":"One","syncedLyrics":"[00:01.00]One","extra":"ignored"}"""
            )
        )
        val track = client.get("Northern Lights", "Harbor Lane", "Low Tide Radio", 222)!!
        assertTrue(track.toLyrics()!!.synced)

        val req = server.takeRequest()
        assertEquals("/api/get", req.requestUrl!!.encodedPath)
        assertEquals("Northern Lights", req.requestUrl!!.queryParameter("track_name"))
        assertEquals("222", req.requestUrl!!.queryParameter("duration"))
        assertEquals("MusicPlayer/0.1", req.getHeader("User-Agent"))
    }

    @Test
    fun `404 means no lyrics`() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":404}"""))
        assertNull(client.get("x", "y", null, null))
    }

    @Test
    fun `findBest falls back to search and prefers synced with close duration`() {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(
            MockResponse().setBody(
                """[
                  {"id":1,"duration":300.0,"syncedLyrics":"[00:01.00]far"},
                  {"id":2,"duration":221.0,"plainLyrics":"plain"},
                  {"id":3,"duration":224.0,"syncedLyrics":"[00:01.00]close"}
                ]"""
            )
        )
        assertEquals(3L, client.findBest("t", "a", null, 222)!!.id)
    }
}
