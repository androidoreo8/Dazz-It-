package app.dazzit.player

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.media.AudioFormat as AndroidFormat
import uniffi.dazzit_core.AudioFormat as CoreFormat
import uniffi.dazzit_core.MixerBehavior
import uniffi.dazzit_core.OutputDeviceType
import uniffi.dazzit_core.OutputFacts
import uniffi.dazzit_core.Verification
import uniffi.dazzit_core.VolumeMode

/**
 * P1a hardware probe. Asks Android what it can do with your USB DAC.
 * Kotlin only OBSERVES and REPORTS here. The "Bit-Perfect" label is still
 * decided by Rust (fidelity.rs).
 */
class AudioProbe(private val am: AudioManager) {

    class Result(val report: String, val facts: OutputFacts?)

    private val musicAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val bitPerfectSupported = Build.VERSION.SDK_INT >= 34

    private fun devices(): List<AudioDeviceInfo> =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    private fun usbDevice(): AudioDeviceInfo? = devices().firstOrNull {
        it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    fun scan(): String {
        val sb = StringBuilder()
        sb.appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        sb.appendLine("System bit-perfect API available: $bitPerfectSupported")
        sb.appendLine()
        val list = devices()
        if (list.isEmpty()) sb.appendLine("No output devices found.")
        for (d in list) {
            sb.appendLine("Device #${d.id}: ${d.productName} [${typeName(d.type)}]")
            sb.appendLine("  sample rates: ${d.sampleRates.joinToString().ifEmpty { "any/unreported" }}")
            sb.appendLine("  channel counts: ${d.channelCounts.joinToString().ifEmpty { "unreported" }}")
            sb.appendLine("  encodings: ${d.encodings.joinToString { encodingName(it) }.ifEmpty { "unreported" }}")
            if (bitPerfectSupported && isUsb(d)) {
                val supported = am.getSupportedMixerAttributes(d)
                if (supported.isEmpty()) {
                    sb.appendLine("  system bit-perfect formats: NONE reported")
                } else {
                    sb.appendLine("  system bit-perfect formats:")
                    for (m in supported) sb.appendLine("    ${describe(m)}")
                }
            }
        }
        if (usbDevice() == null) sb.appendLine("\nNo USB audio output detected. Plug in the DAC and scan again.")
        return sb.toString()
    }

    /** Ask Android for bit-perfect mixing on the USB device. */
    fun tryBitPerfect(wantRate: Int?): Result {
        if (!bitPerfectSupported) return Result("Needs Android 14 or newer.", null)
        val dev = usbDevice() ?: return Result("No USB audio output detected.", null)

        val all = am.getSupportedMixerAttributes(dev)
        val supported = all.filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
        if (supported.isEmpty()) {
            return Result(
                "Android lists ${all.size} formats for ${dev.productName}, but none with " +
                    "bit-perfect behavior. This firmware does not offer system bit-perfect mode " +
                    "for this DAC. Dazzit needs its own USB path (Tier B) here.",
                null,
            )
        }
        val candidates = supported
            .filter { wantRate == null || it.format.sampleRate == wantRate }
            .ifEmpty { return Result("No bit-perfect format at $wantRate Hz for ${dev.productName}.", null) }
        val twoChannel = candidates.filter { Integer.bitCount(it.format.channelMask) == 2 }
        val pick = (twoChannel.ifEmpty { candidates })
            .maxWithOrNull(compareBy<AudioMixerAttributes>({ it.format.sampleRate }, { bitsOf(it.format.encoding) }))!!

        val setOk = am.setPreferredMixerAttributes(musicAttrs, dev, pick)
        val back = am.getPreferredMixerAttributes(musicAttrs, dev)
        val granted = back != null && back.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT

        val sb = StringBuilder()
        sb.appendLine("Device: ${dev.productName} (#${dev.id})")
        sb.appendLine("Requested: ${describe(pick)}")
        sb.appendLine("setPreferredMixerAttributes returned: $setOk")
        sb.appendLine("Read back from Android: ${back?.let { describe(it) } ?: "nothing"}")
        sb.appendLine(
            if (setOk && granted) "RESULT: Android accepted bit-perfect mode (not yet confirmed by playing audio)."
            else "RESULT: Android did NOT grant bit-perfect mode."
        )

        val fmt = (back ?: pick).format
        val facts = OutputFacts(
            deviceId = dev.id,
            deviceType = coreType(dev.type),
            mixerBehaviorGranted = if (granted) MixerBehavior.BIT_PERFECT else MixerBehavior.DEFAULT,
            actualFormat = CoreFormat(
                sampleRate = fmt.sampleRate.toUInt(),
                bitDepth = bitsOf(fmt.encoding).toUShort(),
                channels = Integer.bitCount(fmt.channelMask).toUByte(),
            ),
            effectsActive = false,
            // Volume handling is not understood yet (P1b), so we do not claim it.
            volumeMode = VolumeMode.UNKNOWN,
            verification = if (setOk && granted) Verification.VERIFIED else Verification.ASSUMED,
        )
        return Result(sb.toString(), facts)
    }

    fun clear(): String {
        if (!bitPerfectSupported) return "Needs Android 14 or newer."
        val dev = usbDevice() ?: return "No USB audio output detected."
        val ok = am.clearPreferredMixerAttributes(musicAttrs, dev)
        return "Cleared preferred mixer attributes: $ok"
    }

    // ---- helpers ----

    private fun isUsb(d: AudioDeviceInfo) =
        d.type == AudioDeviceInfo.TYPE_USB_DEVICE || d.type == AudioDeviceInfo.TYPE_USB_HEADSET

    private fun describe(m: AudioMixerAttributes): String {
        val f = m.format
        val behavior = when (m.mixerBehavior) {
            AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT -> "BIT_PERFECT"
            AudioMixerAttributes.MIXER_BEHAVIOR_DEFAULT -> "DEFAULT"
            else -> "behavior=${m.mixerBehavior}"
        }
        return "${f.sampleRate} Hz, ${encodingName(f.encoding)}, ${Integer.bitCount(f.channelMask)} ch, $behavior"
    }

    private fun bitsOf(encoding: Int): Int = when (encoding) {
        AndroidFormat.ENCODING_PCM_8BIT -> 8
        AndroidFormat.ENCODING_PCM_16BIT -> 16
        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 24
        AndroidFormat.ENCODING_PCM_32BIT -> 32
        AndroidFormat.ENCODING_PCM_FLOAT -> 32
        else -> 0
    }

    private fun encodingName(encoding: Int): String = when (encoding) {
        AndroidFormat.ENCODING_PCM_8BIT -> "PCM8"
        AndroidFormat.ENCODING_PCM_16BIT -> "PCM16"
        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> "PCM24"
        AndroidFormat.ENCODING_PCM_32BIT -> "PCM32"
        AndroidFormat.ENCODING_PCM_FLOAT -> "FLOAT"
        else -> "enc$encoding"
    }

    private fun typeName(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "built-in speaker"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired headphones"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired headset"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB device"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB accessory"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
        else -> "type $type"
    }

    private fun coreType(type: Int): OutputDeviceType = when (type) {
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> OutputDeviceType.USB_DAC
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> OutputDeviceType.BLUETOOTH
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> OutputDeviceType.SPEAKER
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> OutputDeviceType.HEADSET
        else -> OutputDeviceType.OTHER
    }
}
