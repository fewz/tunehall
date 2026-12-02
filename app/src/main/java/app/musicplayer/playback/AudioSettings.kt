@file:Suppress("DEPRECATION") // Virtualizer is deprecated on Android 16 but still works where it exists.

package app.musicplayer.playback

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.os.SystemClock
import app.musicplayer.core.tags.ReplayGainMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Sound settings, applied by the playback service whenever they change. Saved in app preferences. */
@Serializable
data class AudioConfig(
    val eqEnabled: Boolean = false,
    /** Name of the chosen preset (a phone preset, or [CUSTOM]). */
    val preset: String = CUSTOM,
    /** One level per band, in millibels (1/100 dB). Empty = flat. */
    val bandLevels: List<Int> = emptyList(),
    /** 0..1000 */
    val bassBoost: Int = 0,
    /** 0..1000 */
    val virtualizer: Int = 0,
    val replayGain: ReplayGainMode = ReplayGainMode.Off,
    /** Added to the ReplayGain value; negative leaves headroom. */
    val preampDb: Float = 0f,
    val speed: Float = 1f,
) {
    companion object {
        const val CUSTOM = "Custom"
    }
}

class AudioSettings(context: Context) {
    private val prefs = context.getSharedPreferences("audio_settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _config = MutableStateFlow(
        prefs.getString(KEY, null)?.let { runCatching { json.decodeFromString(AudioConfig.serializer(), it) }.getOrNull() } ?: AudioConfig()
    )
    val config: StateFlow<AudioConfig> = _config.asStateFlow()

    fun update(transform: (AudioConfig) -> AudioConfig) {
        _config.update(transform)
        prefs.edit().putString(KEY, json.encodeToString(AudioConfig.serializer(), _config.value)).apply()
    }

    private companion object {
        const val KEY = "config"
    }
}

/** What this phone's built-in equalizer offers (it differs between phones). */
data class EqCapabilities(
    val bandCentersHz: List<Int>,
    val minLevel: Int,
    val maxLevel: Int,
    /** Preset name to its band levels. */
    val presets: Map<String, List<Int>>,
    val bassBoost: Boolean,
    val virtualizer: Boolean,
) {
    companion object {
        /** Opens the effects on an unused audio session just to read what they support. Null if the phone has no equalizer. */
        fun probe(context: Context): EqCapabilities? = runCatching {
            val session = context.getSystemService(AudioManager::class.java).generateAudioSessionId()
            val eq = Equalizer(0, session)
            try {
                val bands = (0 until eq.numberOfBands).map { eq.getCenterFreq(it.toShort()) / 1000 }
                val range = eq.bandLevelRange
                val presets = LinkedHashMap<String, List<Int>>()
                for (p in 0 until eq.numberOfPresets) {
                    eq.usePreset(p.toShort())
                    presets[eq.getPresetName(p.toShort())] = (0 until eq.numberOfBands).map { eq.getBandLevel(it.toShort()).toInt() }
                }
                val bass = runCatching { BassBoost(0, session).let { val ok = it.strengthSupported; it.release(); ok } }.getOrDefault(false)
                val virt = runCatching { Virtualizer(0, session).let { val ok = it.strengthSupported; it.release(); ok } }.getOrDefault(false)
                EqCapabilities(bands, range[0].toInt(), range[1].toInt(), presets, bass, virt)
            } finally {
                eq.release()
            }
        }.getOrNull()
    }
}

/** Sleep timer requests from the UI; the playback service carries them out. */
sealed interface SleepTimer {
    data object Off : SleepTimer
    /** Pause at [endsAt] (`SystemClock.elapsedRealtime()`). */
    data class At(val endsAt: Long) : SleepTimer {
        val remainingMs: Long get() = (endsAt - SystemClock.elapsedRealtime()).coerceAtLeast(0)
    }
    data object EndOfSong : SleepTimer
}

class SleepTimerState {
    private val _timer = MutableStateFlow<SleepTimer>(SleepTimer.Off)
    val timer: StateFlow<SleepTimer> = _timer.asStateFlow()

    fun startMinutes(minutes: Int) { _timer.value = SleepTimer.At(SystemClock.elapsedRealtime() + minutes * 60_000L) }
    fun endOfSong() { _timer.value = SleepTimer.EndOfSong }
    fun cancel() { _timer.value = SleepTimer.Off }
}
