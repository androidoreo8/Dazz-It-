package app.dazzit.player

import app.dazzit.player.hardware.UsbPlaybackVolume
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
}
