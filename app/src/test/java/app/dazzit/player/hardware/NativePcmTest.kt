package app.dazzit.player.hardware

import android.media.AudioFormat
import app.dazzit.player.data.FlightRecorder.Pcm
import org.junit.Test

class NativePcmTest {
    @Test fun useGrantedEncodingOnlyForSupportedFormats() {
        check(nativePcmEncoding(true, 32) == AudioFormat.ENCODING_PCM_FLOAT)
        check(nativePcmEncoding(false, 16) == AudioFormat.ENCODING_PCM_16BIT)
        check(streamPcm(nativePcmEncoding(true, 16)) == Pcm.UNKNOWN)
        check(streamPcm(nativePcmEncoding(false, 32)) == Pcm.UNKNOWN)
        check(streamPcm(AudioFormat.ENCODING_PCM_24BIT_PACKED) == Pcm.I24)
        check(streamPcm(AudioFormat.ENCODING_PCM_32BIT) == Pcm.I32)
    }
}
