package app.dazzit.player.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Clean-room PCM sound synthesizer for `dazu!` game feedback.
 * Synthesizes crisp clicky hit transients and soft descending miss thuds off the draw thread
 * (no external/proprietary audio assets bundled).
 */
internal object DazuSoundSynth {
    private const val SAMPLE_RATE = 44_100
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "dazu-sfx-synth").apply { isDaemon = true }
    }

    private val hitPcm: ShortArray by lazy { synthesizeHit() }
    private val missPcm: ShortArray by lazy { synthesizeMiss() }

    private fun synthesizeHit(): ShortArray {
        val len = (SAMPLE_RATE * 0.045f).toInt()
        val out = ShortArray(len)
        val rng = Random(1337)
        for (i in 0 until len) {
            val t = i.toDouble() / SAMPLE_RATE
            val bodyEnv = exp(-t * 95.0)
            val snapEnv = exp(-t * 360.0)
            val body = sin(2.0 * PI * (1280.0 - t * 9000.0).coerceAtLeast(320.0) * t) * bodyEnv * 0.65
            val click = (rng.nextDouble() * 2.0 - 1.0) * snapEnv * 0.55
            val harmonic = sin(2.0 * PI * 2650.0 * t) * snapEnv * 0.25
            out[i] = ((body + click + harmonic).coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthesizeMiss(): ShortArray {
        val len = (SAMPLE_RATE * 0.11f).toInt()
        val out = ShortArray(len)
        for (i in 0 until len) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 28.0)
            val freq = (240.0 - t * 1150.0).coerceAtLeast(95.0)
            val tone = sin(2.0 * PI * freq * t) * 0.65 + sin(2.0 * PI * (freq * 1.48) * t) * 0.22
            out[i] = ((tone * env).coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    fun playHit(volume: Float) {
        val vol = volume.coerceIn(0f, 1f)
        if (vol <= 0.01f) return
        executor.execute { playBuffer(hitPcm, vol) }
    }

    fun playMiss(volume: Float) {
        val vol = volume.coerceIn(0f, 1f)
        if (vol <= 0.01f) return
        executor.execute { playBuffer(missPcm, vol * 0.92f) }
    }

    private fun playBuffer(pcm: ShortArray, volume: Float) {
        runCatching {
            val bytes = pcm.size * 2
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(bytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(pcm, 0, pcm.size)
            track.setVolume(volume)
            track.play()
            Thread.sleep((pcm.size * 1000L / SAMPLE_RATE) + 18L)
            track.stop()
            track.release()
        }
    }
}
