package app.musicplayer.core.lyrics

import app.musicplayer.core.fs.MusicFileSystem
import app.musicplayer.core.model.Song
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

enum class LyricsOrigin { File, Embedded, LrcLib }

data class LoadedLyrics(
    val lyrics: Lyrics,
    val origin: LyricsOrigin,
    /** Path of the `.lrc` file the lyrics are in (read from or just saved to), or null if not on disk. */
    val lrcPath: String?,
    /** The text as stored, for the editor (keeps lines that aren't synced yet). */
    val rawText: String? = null,
)

sealed interface LyricsResult {
    data class Found(val loaded: LoadedLyrics) : LyricsResult

    /** Nothing anywhere. [offline] = online lookup was skipped because it is turned off. */
    data class NotFound(val offline: Boolean = false) : LyricsResult

    /** No local lyrics, and the online lookup failed (network error); worth retrying later. */
    data class Failed(val message: String) : LyricsResult
}

/** Reads the lyrics tag embedded in the audio file (USLT / LYRICS), if any. */
fun interface EmbeddedLyricsReader {
    fun read(fs: MusicFileSystem, path: String): String?
}

/**
 * Finds lyrics for a song, in this order:
 * 1. `Song.lrc` next to the song,
 * 2. lyrics embedded in the file's tags,
 * 3. LRCLIB (and, if [autoSave], writes what it found as `Song.lrc` so it loads locally next time).
 *
 * "Nothing on LRCLIB" is remembered for a week so it isn't asked on every play. Blocking.
 */
class LyricsLoader(
    private val embedded: EmbeddedLyricsReader?,
    private val lrcLib: LrcLibClient?,
    private val notFound: NotFoundMemory,
) {
    fun load(song: Song, fs: MusicFileSystem, allowOnline: Boolean, autoSave: Boolean, force: Boolean = false): LyricsResult {
        // The index knows whether a .lrc exists, which saves a network round trip for songs without one.
        // A forced reload checks the disk anyway, in case a file was added since the last scan.
        if (song.hasLrc || force) {
            readSidecar(fs, song.lrcPath)?.let { (lyrics, text) ->
                return LyricsResult.Found(LoadedLyrics(lyrics, LyricsOrigin.File, song.lrcPath, text))
            }
        }

        embedded?.let { reader ->
            val text = runCatching { reader.read(fs, song.path) }.getOrNull()?.takeIf { it.isNotBlank() }
            val lyrics = text?.let(Lrc::parse)?.takeIf { it.lines.isNotEmpty() }
            if (lyrics != null) return LyricsResult.Found(LoadedLyrics(lyrics, LyricsOrigin.Embedded, null, text))
        }

        if (!allowOnline || lrcLib == null) return LyricsResult.NotFound(offline = true)
        if (song.artist.isBlank() || song.title.isBlank()) return LyricsResult.NotFound()
        if (!force && notFound.contains(song.key)) return LyricsResult.NotFound()

        val track = try {
            lrcLib.findBest(song.title, song.artist, song.album.ifBlank { null }, (song.durationMs / 1000).toInt().takeIf { it > 0 })
        } catch (e: IOException) {
            return LyricsResult.Failed(e.message ?: "Network error")
        } catch (e: Exception) {
            return LyricsResult.Failed(e.message ?: e.javaClass.simpleName)
        }
        val lyrics = track?.toLyrics()
        if (track == null || lyrics == null) {
            notFound.add(song.key)
            return LyricsResult.NotFound()
        }
        val text = track.lrcText()
        val savedPath = if (autoSave) runCatching { save(song, fs, text) }.getOrNull() else null
        return LyricsResult.Found(LoadedLyrics(lyrics, LyricsOrigin.LrcLib, savedPath, text))
    }

    /** Writes [text] as the song's `.lrc` (replacing any existing one) and returns its path. */
    fun save(song: Song, fs: MusicFileSystem, text: String): String {
        fs.writeBytes(song.lrcPath, text.toByteArray(Charsets.UTF_8))
        notFound.remove(song.key)
        return song.lrcPath
    }

    private fun readSidecar(fs: MusicFileSystem, path: String): Pair<Lyrics, String>? {
        val bytes = try {
            fs.readBytes(path)
        } catch (_: Exception) {
            return null
        }
        val text = decodeText(bytes)
        return Lrc.parse(text).takeIf { it.lines.isNotEmpty() }?.let { it to text }
    }

    companion object {
        /** UTF-8 (with or without BOM); older files saved by Windows tools fall back to Windows-1252. */
        fun decodeText(bytes: ByteArray): String {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val text = try {
                decoder.decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                String(bytes, Charset.forName("windows-1252"))
            }
            return text.removePrefix("﻿")
        }
    }
}

/** Text to save for an LRCLIB result: synced lyrics if there are any, else plain. */
fun LrcLibTrack.lrcText(): String {
    val body = (syncedLyrics?.takeIf { it.isNotBlank() } ?: plainLyrics.orEmpty()).trimEnd()
    val header = buildString {
        trackName?.let { appendLine("[ti:$it]") }
        artistName?.let { appendLine("[ar:$it]") }
        albumName?.let { appendLine("[al:$it]") }
        appendLine("[re:lrclib.net]")
    }
    return header + body + "\n"
}

/** Song keys with no lyrics on LRCLIB, each remembered for [ttlMs]. Kept in app storage (disposable). */
class NotFoundMemory(
    private val file: File?,
    private val ttlMs: Long = 7L * 24 * 60 * 60 * 1000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val serializer = MapSerializer(String.serializer(), Long.serializer())
    private val entries: MutableMap<String, Long> = load()

    @Synchronized
    fun contains(key: String): Boolean {
        val at = entries[key] ?: return false
        if (clock() - at < ttlMs) return true
        entries.remove(key)
        return false
    }

    @Synchronized
    fun add(key: String) {
        entries[key] = clock()
        persist()
    }

    @Synchronized
    fun remove(key: String) {
        if (entries.remove(key) != null) persist()
    }

    private fun load(): MutableMap<String, Long> {
        val f = file ?: return HashMap()
        return runCatching {
            val now = clock()
            Json.decodeFromString(serializer, f.readText()).filterValues { now - it < ttlMs }.toMutableMap()
        }.getOrElse { HashMap() }
    }

    private fun persist() {
        val f = file ?: return
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(Json.encodeToString(serializer, entries))
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }
    }
}
