package app.dazzit.player.core.usb

import app.dazzit.player.core.UsbAudioAltSetting
import app.dazzit.player.core.UsbDacInfo

/**
 * Choosing which USB alternate setting (bit depth) carries a given source.
 * Bit-exact rule: DAC format must hold at least [sourceBits] bits, picking the smallest valid slot.
 */
object UsbFormat {
    fun selectPcmAlt(
        info: UsbDacInfo,
        sourceBits: Int,
        channels: Int,
    ): UsbAudioAltSetting? = info.altSettings
        .asSequence()
        .filter { it.isPcm && !it.isRawDsd }
        .filter { it.channels == channels && it.bitResolution >= sourceBits }
        .minWithOrNull(compareBy({ it.bitResolution }, { it.subslotBytes }))

    fun selectDsdAlt(
        info: UsbDacInfo,
        channels: Int,
    ): UsbAudioAltSetting? = info.altSettings
        .firstOrNull { it.isRawDsd && it.channels == channels }
}
