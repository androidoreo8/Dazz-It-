package app.dazzit.player.hardware

import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build

data class HdmiArcStatus(
    val connected: Boolean,
    val isEarc: Boolean,
    val deviceName: String,
    val supportedEncodings: List<String>,
)

/**
 * Clean-room HDMI / ARC / eARC audio device inspector.
 * Reports connected AVR / soundbar transports and raw bitstream encoding capabilities.
 * Strictly read-only facts: `rust-core/src/fidelity.rs` remains sole authority for OutputStatus.
 */
object HdmiArcOutput {
    fun inspect(audioManager: AudioManager): HdmiArcStatus {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val earc = if (Build.VERSION.SDK_INT >= 31) {
            outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_HDMI_EARC }
        } else null
        val arc = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_HDMI_ARC }
        val hdmi = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_HDMI }
        val chosen = earc ?: arc ?: hdmi ?: return HdmiArcStatus(
            connected = false,
            isEarc = false,
            deviceName = "None",
            supportedEncodings = emptyList(),
        )
        val encLabels = chosen.encodings.toList().mapNotNull { enc ->
            when (enc) {
                AudioFormat.ENCODING_AC3 -> "Dolby Digital (AC-3)"
                AudioFormat.ENCODING_E_AC3 -> "Dolby Digital+ (E-AC-3)"
                AudioFormat.ENCODING_DTS -> "DTS"
                AudioFormat.ENCODING_DTS_HD -> "DTS-HD"
                AudioFormat.ENCODING_DOLBY_TRUEHD -> "Dolby TrueHD"
                AudioFormat.ENCODING_IEC61937 -> "IEC61937 Raw Bitstream"
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24-bit"
                AudioFormat.ENCODING_PCM_32BIT -> "PCM 32-bit"
                else -> null
            }
        }.distinct()
        return HdmiArcStatus(
            connected = true,
            isEarc = earc != null,
            deviceName = chosen.productName?.toString()?.trim().orEmpty().ifBlank {
                if (earc != null) "HDMI eARC" else if (arc != null) "HDMI ARC" else "HDMI Audio"
            },
            supportedEncodings = encLabels,
        )
    }
}
