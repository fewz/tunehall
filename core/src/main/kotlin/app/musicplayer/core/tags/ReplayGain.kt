package app.musicplayer.core.tags

import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow

enum class ReplayGainMode { Off, Track, Album }

/** ReplayGain values from a file's tags, in dB (relative to the ReplayGain 2.0 reference, -18 LUFS). */
data class ReplayGainInfo(
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
) {
    val isEmpty: Boolean get() = trackGainDb == null && albumGainDb == null
}

object ReplayGain {
    private val number = Regex("""[-+]?\d+(?:[.,]\d+)?""")

    /**
     * Reads `REPLAYGAIN_*` tags (MP3, FLAC, M4A, ...) and, for Opus, `R128_*` tags
     * (Q7.8 numbers relative to -23 LUFS, converted here to the -18 LUFS ReplayGain reference).
     */
    fun fromPropertyMap(map: Map<String, Array<String>>): ReplayGainInfo {
        fun value(key: String): Float? = map.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
            ?.value?.firstNotNullOfOrNull { v -> number.find(v)?.value?.replace(',', '.')?.toFloatOrNull() }

        fun r128(key: String): Float? = value(key)?.let { it / 256f + 5f }

        return ReplayGainInfo(
            trackGainDb = value("REPLAYGAIN_TRACK_GAIN") ?: r128("R128_TRACK_GAIN"),
            albumGainDb = value("REPLAYGAIN_ALBUM_GAIN") ?: r128("R128_ALBUM_GAIN"),
            trackPeak = value("REPLAYGAIN_TRACK_PEAK"),
            albumPeak = value("REPLAYGAIN_ALBUM_PEAK"),
        )
    }

    /**
     * Player volume (0..1) for a song. Album mode falls back to the track gain when there is no album gain.
     * The player can only turn down, so positive gains are capped at full volume; [preampDb] is applied first
     * and the peak (when known) keeps the result from clipping.
     */
    fun volume(info: ReplayGainInfo, mode: ReplayGainMode, preampDb: Float = 0f, untaggedDb: Float = 0f): Float {
        if (mode == ReplayGainMode.Off) return 1f
        val useAlbum = mode == ReplayGainMode.Album && info.albumGainDb != null
        val gain = (if (useAlbum) info.albumGainDb else info.trackGainDb) ?: untaggedDb
        var db = gain + preampDb
        val peak = if (useAlbum) info.albumPeak else info.trackPeak
        if (peak != null && peak > 0f) db = min(db, -20f * log10(peak))
        return 10f.pow(db / 20f).coerceIn(0f, 1f)
    }
}
