package app.dazzit.player.sound

import androidx.compose.runtime.staticCompositionLocalOf
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.ui.DazzitUiState
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** The soft interface sounds. All are made from math at runtime; there are no sample files. */
enum class InterfaceSound { TICK, TOGGLE_ON, TOGGLE_OFF, SELECT, CONFIRM, ERROR, SHEET_OPEN, SHEET_CLOSE }

/** Shared controls report what happened; the app decides whether anything is heard. */
val LocalInterfaceSound = staticCompositionLocalOf<(InterfaceSound) -> Unit> { {} }

/**
 * True when the output must stay untouched: Bit-Perfect, Direct USB or another exclusive path,
 * casting or sending. Only reads facts that already exist.
 */
fun interfaceSoundsBlockedByOutput(
    state: DazzitUiState,
    casting: Boolean,
    sending: Boolean,
    dapDirect: Boolean,
): Boolean {
    if (casting || sending || state.dacItSending) return true
    if (state.outputStatus == OutputStatus.BIT_PERFECT) return true
    if (state.usbLockedRateHz != null) return true
    val usbDac = state.activeOutputDeviceType == OutputDeviceType.USB_DAC
    if (state.settings.tierBUsbExclusiveEnabled && usbDac) return true
    val granted = state.outputFacts?.mixerBehaviorGranted
    val direct = granted == MixerBehavior.EXCLUSIVE_DIRECT || granted == MixerBehavior.BIT_PERFECT
    // Facts left over from an unplugged DAC don't count once nothing is playing.
    if (direct && (state.isPlaying || usbDac)) return true
    return dapDirect && state.isPlaying
}

/** The soft set plays only when interface sounds are on and the user picked it. */
fun interfaceSoundAllowed(
    enabled: Boolean,
    softSetChosen: Boolean,
    musicPlaying: Boolean,
    muteWhilePlaying: Boolean,
    outputBlocked: Boolean,
): Boolean = enabled && softSetChosen && !outputBlocked && !(muteWhilePlaying && musicPlaying)

/** Keeps fast scrolling or tapping from turning into a buzz. */
class InterfaceSoundLimiter(
    private val sameSoundGapMs: Long = 70L,
    private val anySoundGapMs: Long = 45L,
    private val maxPerSecond: Int = 10,
) {
    private val lastBySound = HashMap<InterfaceSound, Long>()
    private val recent = ArrayDeque<Long>()

    @Synchronized
    fun tryAcquire(sound: InterfaceSound, nowMs: Long): Boolean {
        while (recent.isNotEmpty() && nowMs - recent.first() >= 1_000L) recent.removeFirst()
        if (recent.size >= maxPerSecond) return false
        if (recent.isNotEmpty() && nowMs - recent.last() < anySoundGapMs) return false
        val last = lastBySound[sound]
        if (last != null && nowMs - last < sameSoundGapMs) return false
        lastBySound[sound] = nowMs
        recent.addLast(nowMs)
        return true
    }
}

object InterfaceSoundSynth {
    const val SAMPLE_RATE = 48_000

    /** Loudest a sample may get, as a part of full scale. The volume setting scales it further. */
    const val PEAK = 0.42

    private class Tone(
        val startMs: Int,
        val durationMs: Int,
        val fromHz: Double,
        val toHz: Double,
        val gain: Double,
        val overtone: Double = 0.0,
    )

    private fun tones(sound: InterfaceSound): List<Tone> = when (sound) {
        InterfaceSound.TICK -> listOf(Tone(0, 18, 1500.0, 1300.0, 0.55))
        InterfaceSound.TOGGLE_ON -> listOf(Tone(0, 70, 620.0, 930.0, 0.7, 0.12))
        InterfaceSound.TOGGLE_OFF -> listOf(Tone(0, 70, 780.0, 520.0, 0.7, 0.12))
        InterfaceSound.SELECT -> listOf(Tone(0, 45, 990.0, 990.0, 0.6, 0.15))
        InterfaceSound.CONFIRM -> listOf(
            Tone(0, 90, 784.0, 784.0, 0.55, 0.1),
            Tone(70, 130, 1175.0, 1175.0, 0.6, 0.1),
        )
        InterfaceSound.ERROR -> listOf(
            Tone(0, 80, 233.0, 220.0, 0.7, 0.2),
            Tone(95, 100, 196.0, 185.0, 0.7, 0.2),
        )
        InterfaceSound.SHEET_OPEN -> listOf(Tone(0, 120, 330.0, 620.0, 0.4))
        InterfaceSound.SHEET_CLOSE -> listOf(Tone(0, 100, 560.0, 300.0, 0.4))
    }

    fun durationMs(sound: InterfaceSound): Int = tones(sound).maxOf { it.startMs + it.durationMs }

    /** Mono 16-bit samples that start and end at silence. */
    fun render(sound: InterfaceSound): ShortArray {
        val mix = DoubleArray(durationMs(sound) * SAMPLE_RATE / 1_000)
        val attackSamples = SAMPLE_RATE * 0.004
        for (tone in tones(sound)) {
            val start = tone.startMs * SAMPLE_RATE / 1_000
            val count = tone.durationMs * SAMPLE_RATE / 1_000
            var phase = 0.0
            for (i in 0 until count) {
                val t = i.toDouble() / (count - 1)
                phase += 2.0 * PI * (tone.fromHz + (tone.toHz - tone.fromHz) * t) / SAMPLE_RATE
                val attack = 0.5 - 0.5 * cos(PI * (i / attackSamples).coerceAtMost(1.0))
                val release = if (t > 0.7) 0.5 + 0.5 * cos(PI * (t - 0.7) / 0.3) else 1.0
                val envelope = attack * release * exp(-3.0 * t)
                mix[start + i] += tone.gain * envelope * (sin(phase) + tone.overtone * sin(2.0 * phase))
            }
        }
        return ShortArray(mix.size) { (mix[it].coerceIn(-1.0, 1.0) * PEAK * Short.MAX_VALUE).roundToInt().toShort() }
    }

    /** A plain WAV file, so the sound pool can load the samples. */
    fun wav(samples: ShortArray): ByteArray {
        val dataBytes = samples.size * 2
        val out = ByteArrayOutputStream(44 + dataBytes)
        fun text(value: String) = value.forEach { out.write(it.code) }
        fun int16(value: Int) {
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
        }
        fun int32(value: Int) {
            int16(value and 0xFFFF)
            int16((value ushr 16) and 0xFFFF)
        }
        text("RIFF")
        int32(36 + dataBytes)
        text("WAVE")
        text("fmt ")
        int32(16)
        int16(1) // PCM
        int16(1) // mono
        int32(SAMPLE_RATE)
        int32(SAMPLE_RATE * 2)
        int16(2)
        int16(16)
        text("data")
        int32(dataBytes)
        samples.forEach { int16(it.toInt()) }
        return out.toByteArray()
    }
}
