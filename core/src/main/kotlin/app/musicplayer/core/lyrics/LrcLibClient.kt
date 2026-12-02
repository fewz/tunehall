package app.musicplayer.core.lyrics

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import kotlin.math.abs

@Serializable
data class LrcLibTrack(
    val id: Long,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
) {
    fun toLyrics(): Lyrics? =
        syncedLyrics?.takeIf { it.isNotBlank() }?.let(Lrc::parse)
            ?: plainLyrics?.takeIf { it.isNotBlank() }?.let(Lrc::parse)
}

/** Client for https://lrclib.net (free, no API key). Blocking: call from a background thread. */
class LrcLibClient(
    private val http: OkHttpClient,
    private val userAgent: String,
    private val baseUrl: String = "https://lrclib.net",
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Exact lookup by title + artist (+ album and duration when known). Returns null if LRCLIB has no match. */
    fun get(title: String, artist: String, album: String?, durationSec: Int?): LrcLibTrack? {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("api/get")
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .apply {
                if (!album.isNullOrBlank()) addQueryParameter("album_name", album)
                if (durationSec != null && durationSec > 0) addQueryParameter("duration", durationSec.toString())
            }
            .build()
        val body = fetch(url) ?: return null
        return json.decodeFromString(LrcLibTrack.serializer(), body)
    }

    fun search(title: String, artist: String?): List<LrcLibTrack> {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("api/search")
            .addQueryParameter("track_name", title)
            .apply { if (!artist.isNullOrBlank()) addQueryParameter("artist_name", artist) }
            .build()
        val body = fetch(url) ?: return emptyList()
        return json.decodeFromString(ListSerializer(LrcLibTrack.serializer()), body)
    }

    /** Exact match first; otherwise the closest search result by duration, preferring synced lyrics. */
    fun findBest(title: String, artist: String, album: String?, durationSec: Int?): LrcLibTrack? {
        get(title, artist, album, durationSec)?.takeIf { it.toLyrics() != null }?.let { return it }
        return search(title, artist)
            .filter { it.toLyrics() != null }
            .filter { durationSec == null || it.duration == null || abs(it.duration - durationSec) <= 5 }
            .sortedWith(compareBy({ it.syncedLyrics.isNullOrBlank() }, { abs((it.duration ?: 0.0) - (durationSec ?: 0)) }))
            .firstOrNull()
    }

    private fun fetch(url: HttpUrl): String? {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        http.newCall(request).execute().use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw IOException("LRCLIB returned HTTP ${resp.code}")
            return resp.body?.string()
        }
    }
}
