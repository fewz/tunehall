@file:Suppress("DEPRECATION") // Virtualizer is deprecated on Android 16 but still works where it exists.

package app.musicplayer.playback

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.util.Log

/** The phone's equalizer, bass boost and virtualizer, attached to the player's audio session. */
class AudioEffectsController {
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var virt: Virtualizer? = null
    private var session = 0

    fun attach(sessionId: Int, config: AudioConfig) {
        if (sessionId == session && eq != null) return apply(config)
        release()
        if (sessionId == 0) return
        session = sessionId
        eq = runCatching { Equalizer(0, sessionId) }.onFailure { Log.w(TAG, "No equalizer", it) }.getOrNull()
        bass = runCatching { BassBoost(0, sessionId) }.getOrNull()
        virt = runCatching { Virtualizer(0, sessionId) }.getOrNull()
        apply(config)
    }

    fun apply(config: AudioConfig) {
        runCatching {
            eq?.let { e ->
                if (config.eqEnabled) {
                    val levels = config.bandLevels
                    for (b in 0 until e.numberOfBands) {
                        e.setBandLevel(b.toShort(), (levels.getOrNull(b) ?: 0).toShort())
                    }
                }
                e.enabled = config.eqEnabled
            }
            bass?.let { b ->
                val on = config.eqEnabled && config.bassBoost > 0 && b.strengthSupported
                if (on) b.setStrength(config.bassBoost.coerceIn(0, 1000).toShort())
                b.enabled = on
            }
            virt?.let { v ->
                val on = config.eqEnabled && config.virtualizer > 0 && v.strengthSupported
                if (on) v.setStrength(config.virtualizer.coerceIn(0, 1000).toShort())
                v.enabled = on
            }
        }.onFailure { Log.w(TAG, "Couldn't apply audio effects", it) }
    }

    fun release() {
        eq?.release(); bass?.release(); virt?.release()
        eq = null; bass = null; virt = null; session = 0
    }

    private companion object {
        const val TAG = "AudioEffects"
    }
}
