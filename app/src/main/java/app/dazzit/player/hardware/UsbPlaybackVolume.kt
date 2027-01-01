package app.dazzit.player.hardware

import app.dazzit.player.core.usb.UsbSoftwareVolume
import uniffi.dazzit_core.UsbPcmLevel
import java.util.concurrent.atomic.AtomicReference

/** Single writer on the PCM producer. UI gestures only replace the pending level. */
internal class UsbPlaybackVolume(
    bits: Int,
    initial: Float,
    private val forceSoftware: Boolean,
    private val duck: () -> Float,
    private val control: (Float, Short?) -> UsbPcmLevel?,
    private val report: (Float, UsbPcmLevel?) -> Unit,
) {
    private data class Request(val fraction: Float, val raise: Boolean)
    private val pending = AtomicReference(Request(initial, false))
    @Volatile private var applied: Request? = null
    private var confirmed: UsbPcmLevel? = null
    private var unavailable = forceSoftware
    private val software = UsbSoftwareVolume(bits)
    var scaled = true
        private set

    fun request(fraction: Float, explicitRaise: Boolean) {
        // A drag can emit the same endpoint twice before the PCM thread runs.
        // Keep that one pending gesture, but never replay an already consumed raise.
        pending.updateAndGet { old ->
            if (!explicitRaise && old.raise && old.fraction == fraction && old !== applied) old
            else Request(fraction, explicitRaise)
        }
    }

    fun apply(samples: IntArray) {
        val gain = gain()
        if (scaled) software.apply(samples, gain)
    }

    /** Settles hardware volume and returns the software share. [scaled] says whether to apply it. */
    fun gain(): Float {
        val next = pending.get()
        val level = next.fraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        if (next !== applied) {
            if (level > 0f && !unavailable) {
                val prior = confirmed
                val read = try {
                    control(level, prior?.currentRaw?.takeIf { next.raise && !prior.muted })
                } catch (failure: Exception) {
                    throw IllegalStateException("DAC volume not confirmed. Playback stopped.", failure)
                }
                // A previously controlled DAC must never jump to a louder path.
                check(read != null || prior == null) { "DAC volume unavailable. Playback stopped." }
                unavailable = read == null
                confirmed = read
            }
            applied = next
            if (pending.get() === next) report(level, confirmed.takeIf { level > 0f })
        }
        val attenuation = duck().takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val floor = confirmed?.fraction ?: 0f
        val gain = when {
            level == 0f || confirmed?.muted == true || pending.get() !== next -> 0f
            forceSoftware -> level * attenuation
            unavailable -> level * level * level * attenuation
            floor > level + 0.000001f -> {
                val residual = level / floor
                residual * residual * residual * attenuation
            }
            else -> attenuation
        }
        scaled = unavailable || gain != 1f
        return gain
    }
}

/** Settings.System also reports unrelated changes. Only a real decrease may lower direct PCM. */
internal class UsbSystemVolumeChanges {
    private var previous: Float? = null

    fun observe(level: Float): Boolean {
        val last = previous
        previous = level
        return last == null || level < last
    }
}
