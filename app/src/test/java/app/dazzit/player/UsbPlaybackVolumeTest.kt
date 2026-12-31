package app.dazzit.player

import app.dazzit.player.hardware.UsbPlaybackVolume
import app.dazzit.player.hardware.UsbSystemVolumeChanges
import org.junit.Test
import uniffi.dazzit_core.UsbPcmLevel
import uniffi.dazzit_core.VolumeRange

class UsbPlaybackVolumeTest {
    private val range = VolumeRange(-24576, 0, 128u, -96f, 0f, 0.5f)
    private val pattern = intArrayOf(0, Int.MIN_VALUE, 0x12345600, -0x12345600, 0, Int.MAX_VALUE)

    @Test fun hardwareKeepsIntegersAndOnlyExplicitRaisesHaveAuthority() {
        val writes = mutableListOf<Short?>()
        var duck = 1f
        val volume = UsbPlaybackVolume(24, 0.1f, false, { duck }, { level, from ->
            writes.add(from)
            UsbPcmLevel(range, -15360, level, false)
        }, { _, _ -> })
        repeat(3) {
            val block = pattern.copyOf()
            volume.apply(block)
            check(!volume.scaled && block.contentEquals(pattern))
        }
        check(writes == listOf(null))
        volume.request(0.2f, true)
        volume.apply(pattern.copyOf())
        check(writes.last() == (-15360).toShort())
        duck = 0.25f
        volume.apply(pattern.copyOf())
        check(volume.scaled && writes.size == 2)
        volume.request(0f, false)
        val silence = pattern.copyOf()
        volume.apply(silence)
        check(volume.scaled && silence.all { it == 0 } && writes.size == 2)
    }

    @Test fun unsupportedForcedAndBelowFloorNeverClaimHardware() {
        for (mode in 0..2) {
            val volume = UsbPlaybackVolume(32, 0.02f, mode == 1, { 1f }, { _, _ ->
                check(mode != 1)
                if (mode == 2) UsbPcmLevel(range, -24576, 0.02512f, false) else null
            }, { _, _ -> })
            val block = pattern.copyOf()
            volume.apply(block)
            check(volume.scaled && block[2] in 0 until pattern[2])
        }
    }

    @Test fun hardwareMuteAndWriteFailureNeverPassRawAudio() {
        val volume = UsbPlaybackVolume(24, 0.3f, false, { 1f }, { level, _ ->
            if (level > 0.3f) error("write failed")
            UsbPcmLevel(range, -15360, level, true)
        }, { _, _ -> })
        val block = pattern.copyOf()
        volume.apply(block)
        check(block.all { it == 0 })
        volume.request(0.4f, true)
        check(runCatching { volume.apply(pattern.copyOf()) }.isFailure)
    }

    @Test fun duplicateSliderCallbacksPreserveOnlyThePendingExplicitRaise() {
        var raw: Short = -6144
        val levels = mutableListOf<Float>()
        val volume = UsbPlaybackVolume(24, 0.40f, false, { 1f }, { level, from ->
            // Synthetic control uses signed half-dB steps and requires a matching readback.
            val target = (kotlin.math.floor(120.0 * kotlin.math.log10(level.toDouble())).toInt() * 128).toShort()
            if (target < raw || from == raw) raw = target
            val actual = Math.pow(10.0, raw / 15360.0).toFloat()
            levels.add(actual)
            UsbPcmLevel(range, raw, actual, false)
        }, { _, _ -> })
        volume.apply(pattern.copyOf())
        var previous = 0.40f
        for (level in listOf(0.30f, 0.35f, 0.20f, 0.30f)) {
            volume.request(level, level > previous)
            volume.request(level, false)
            volume.apply(pattern.copyOf())
            check(levels.last() in (level - 0.01f)..level) { "Requested $level, got $levels" }
            previous = level
        }
        // An external knob change after the request was consumed must stay in force.
        raw = -15360
        volume.request(0.30f, false)
        volume.apply(pattern.copyOf())
        check(levels.last() == 0.1f)
    }

    @Test fun unrelatedSettingsAndSystemRaisesCannotResetUsbLevel() {
        val stream = UsbSystemVolumeChanges()
        stream.observe(0.20f) // Startup, before direct playback.
        check(!stream.observe(0.20f))
        check(!stream.observe(0.25f))
        check(stream.observe(0.15f))
        check(!stream.observe(0.15f))
        check(stream.observe(0f))
        check(!stream.observe(0.15f))
    }

    @Test fun muteOrNewSessionNeedsFreshReadbackBeforeRaising() {
        var muted = true
        val authority = mutableListOf<Short?>()
        fun sink() = UsbPlaybackVolume(24, 0.40f, false, { 1f }, { _, prior ->
            authority.add(prior)
            UsbPcmLevel(range, -15360, 0.1f, muted)
        }, { _, _ -> })
        val first = sink()
        first.apply(pattern.copyOf())
        muted = false
        first.request(0.45f, true)
        first.apply(pattern.copyOf())
        first.request(0.46f, true)
        first.apply(pattern.copyOf())
        val second = sink()
        second.request(0.50f, true)
        second.apply(pattern.copyOf())
        check(authority == listOf(null, null, (-15360).toShort(), null))
    }
}
