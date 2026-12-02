package app.musicplayer.core

import app.musicplayer.core.fs.FriendlyErrors
import app.musicplayer.core.tags.ReplayGain
import app.musicplayer.core.tags.ReplayGainInfo
import app.musicplayer.core.tags.ReplayGainMode
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.ConnectException

class AudioAndErrorsTest {

    @Test
    fun `reads ReplayGain and Opus R128 tags`() {
        val rg = ReplayGain.fromPropertyMap(
            mapOf(
                "REPLAYGAIN_TRACK_GAIN" to arrayOf("-6.52 dB"),
                "replaygain_album_gain" to arrayOf("-7,10 dB"),
                "REPLAYGAIN_TRACK_PEAK" to arrayOf("0.988"),
            )
        )
        assertEquals(-6.52f, rg.trackGainDb!!, 0.001f)
        assertEquals(-7.10f, rg.albumGainDb!!, 0.001f)
        assertEquals(0.988f, rg.trackPeak!!, 0.001f)

        // R128 -1280 = -5 dB vs -23 LUFS = 0 dB vs -18 LUFS.
        val opus = ReplayGain.fromPropertyMap(mapOf("R128_TRACK_GAIN" to arrayOf("-1280")))
        assertEquals(0f, opus.trackGainDb!!, 0.001f)
    }

    @Test
    fun `volume follows mode, caps at full and respects the peak`() {
        val info = ReplayGainInfo(trackGainDb = -6f, albumGainDb = -3f)
        assertEquals(1f, ReplayGain.volume(info, ReplayGainMode.Off), 0f)
        assertEquals(0.501f, ReplayGain.volume(info, ReplayGainMode.Track), 0.002f)
        assertEquals(0.708f, ReplayGain.volume(info, ReplayGainMode.Album), 0.002f)
        assertEquals(0.501f, ReplayGain.volume(info.copy(albumGainDb = null), ReplayGainMode.Album), 0.002f)
        assertEquals(1f, ReplayGain.volume(ReplayGainInfo(trackGainDb = 4f), ReplayGainMode.Track), 0f)
        // Peak 0.9 with +0 dB is fine; with +3 dB preamp the peak limits the boost (still capped at 1).
        assertEquals(1f, ReplayGain.volume(ReplayGainInfo(trackGainDb = 0f, trackPeak = 0.9f), ReplayGainMode.Track, preampDb = 3f), 0f)
        assertEquals(1f, ReplayGain.volume(ReplayGainInfo(), ReplayGainMode.Track), 0f)
    }

    @Test
    fun `smb and network errors get plain messages`() {
        val logon = SMBApiException(NtStatus.STATUS_LOGON_FAILURE.value, SMB2MessageCommandCode.SMB2_SESSION_SETUP, "auth", null)
        assertEquals("Wrong username or password for the server", FriendlyErrors.describe(IOException("Could not connect", logon)))
        assertEquals(FriendlyErrors.UNREACHABLE, FriendlyErrors.describe(IOException("x", ConnectException("refused"))))
        assertEquals(FriendlyErrors.UNREACHABLE, FriendlyErrors.describe(IOException("192.168.1.5:445 is not reachable")))
        assertEquals("something else", FriendlyErrors.describe(IOException("something else")))
    }
}
