package app.dazzit.player.hardware

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat as AndroidFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode

/**
 * Hardware output probe. Queries Android AudioManager for connected output devices
 * and (on API 34+) system bit-perfect mixer attributes.
 * Kotlin only OBSERVES and REPORTS facts; rust-core/src/fidelity.rs decides OutputStatus.
 */
class AudioProbe(private val am: AudioManager) {

    data class Result(val report: String, val facts: OutputFacts?)

    data class ActiveOutputDeviceInfo(
        val deviceId: Int,
        val deviceType: OutputDeviceType,
        val displayName: String,
    )

    data class TierANegotiation(
        val granted: Boolean,
        val androidEncoding: Int,
        val negotiatedFormat: AudioFormat,
        val facts: OutputFacts,
    )

    private val musicAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val bitPerfectSupported = Build.VERSION.SDK_INT >= 34

    fun outputDevices(): List<AudioDeviceInfo> =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    fun usbAudioDevice(): AudioDeviceInfo? = outputDevices().firstOrNull { isUsb(it) }

    fun activeOutputDeviceInfo(): ActiveOutputDeviceInfo {
        val devices = outputDevices()
        val livePort = DapDirectOutput.mainPortIds().singleOrNull()
        val preferred = devices.firstOrNull { it.id == livePort } ?: devices.firstOrNull { isUsb(it) }
            ?: devices.singleOrNull { isWiredPort(it.type) }
            ?: devices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            }
            ?: devices.firstOrNull()
        val devType = preferred?.let { coreType(it.type) } ?: OutputDeviceType.SPEAKER
        val fallbackLabel = when (devType) {
            OutputDeviceType.USB_DAC -> "USB DAC"
            OutputDeviceType.BLUETOOTH -> "Bluetooth Audio"
            OutputDeviceType.HEADSET -> "Wired Headphones"
            OutputDeviceType.SPEAKER -> "Device Speaker"
            OutputDeviceType.OTHER -> "Audio Output"
        }
        val product = preferred?.productName?.toString()?.trim()?.takeIf { it.isNotBlank() }
        return ActiveOutputDeviceInfo(
            deviceId = preferred?.id ?: -1,
            deviceType = devType,
            displayName = product ?: fallbackLabel,
        )
    }

    fun observeActiveOutputFacts(
        activeFormat: AudioFormat?,
        hardwareVolumeBypassed: Boolean = false,
        tierAActiveEncoding: Int? = null,
        negotiatedTierAPort: Int? = null,
        routedPorts: Set<Int> = emptySet(),
    ): OutputFacts {
        // Inventory and mixer preferences cannot identify a playing output.
        val livePort = routedPorts.singleOrNull()?.takeIf { it > 0 }
        val target = livePort?.let { id -> outputDevices().singleOrNull { it.id == id } }
        val confirmedTierAPort = confirmedMixerPort(negotiatedTierAPort, routedPorts)
        val devType = target?.let { coreType(it.type) } ?: OutputDeviceType.OTHER
        var grantedBehavior = MixerBehavior.DEFAULT
        var verification = Verification.ASSUMED
        var actualFmt = activeFormat

        if (bitPerfectSupported && target != null && target.id == confirmedTierAPort &&
            isUsb(target) && tierAActiveEncoding != null
        ) {
            val preferred = runCatching { am.getPreferredMixerAttributes(musicAttrs, target) }.getOrNull()
            if (preferred != null &&
                preferred.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                preferred.format.encoding == tierAActiveEncoding &&
                activeFormat != null && preferred.format.sampleRate == activeFormat.sampleRate &&
                Integer.bitCount(preferred.format.channelMask) == activeFormat.channels
            ) {
                grantedBehavior = MixerBehavior.BIT_PERFECT
                verification = Verification.VERIFIED
                val pf = preferred.format
                actualFmt = AudioFormat(
                    sampleRate = pf.sampleRate,
                    bitDepth = bitsOf(pf.encoding),
                    channels = Integer.bitCount(pf.channelMask).coerceAtLeast(1),
                )
            }
        }

        return OutputFacts(
            deviceId = target?.id ?: -1,
            deviceType = devType,
            mixerBehaviorGranted = grantedBehavior,
            actualFormat = actualFmt,
            effectsActive = false,
            volumeMode = if (grantedBehavior == MixerBehavior.BIT_PERFECT && hardwareVolumeBypassed) {
                VolumeMode.HARDWARE
            } else {
                VolumeMode.SOFTWARE
            },
            verification = verification,
        )
    }

    fun clearReceiverMixer(deviceId: Int) {
        if (Build.VERSION.SDK_INT >= 34) {
            val device = outputDevices().firstOrNull { it.id == deviceId } ?: return
            runCatching { am.clearPreferredMixerAttributes(musicAttrs, device) }
        }
    }

    /** Clears sticky Android 14+ BIT_PERFECT mixer preferences so processed/fallback tracks stay audible. */
    fun clearPreferredMixerIfBitPerfect() {
        if (!bitPerfectSupported) return
        outputDevices().filter { isUsb(it) }.forEach { dev ->
            val current = runCatching { am.getPreferredMixerAttributes(musicAttrs, dev) }.getOrNull()
            if (current?.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT) {
                runCatching { am.clearPreferredMixerAttributes(musicAttrs, dev) }
            }
        }
    }

    fun negotiateTierABitPerfect(
        wantFormat: AudioFormat,
        allowBitPerfect: Boolean,
    ): TierANegotiation? {
        if (!bitPerfectSupported || !allowBitPerfect) return null
        val dev = usbAudioDevice() ?: return null
        val supported = runCatching { am.getSupportedMixerAttributes(dev) }.getOrNull().orEmpty()
            .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
        if (supported.isEmpty()) return null

        val matchingRateAndCh = supported.filter {
            it.format.sampleRate == wantFormat.sampleRate &&
                Integer.bitCount(it.format.channelMask) == wantFormat.channels
        }
        val pool = matchingRateAndCh.ifEmpty { return null }
        val pick = pool.firstOrNull { bitsOf(it.format.encoding) == wantFormat.bitDepth }
            ?: pool.filter { bitsOf(it.format.encoding) >= wantFormat.bitDepth }
                .minByOrNull { bitsOf(it.format.encoding) }
            ?: return null

        val setOk = runCatching { am.setPreferredMixerAttributes(musicAttrs, dev, pick) }.getOrDefault(false)
        val back = runCatching { am.getPreferredMixerAttributes(musicAttrs, dev) }.getOrNull()
        val granted = setOk && back != null && back.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
        if (!granted) {
            if (setOk) clearReceiverMixer(dev.id)
            return null
        }

        val pf = back!!.format
        val negotiatedFmt = AudioFormat(
            sampleRate = pf.sampleRate,
            bitDepth = bitsOf(pf.encoding),
            channels = Integer.bitCount(pf.channelMask).coerceAtLeast(1),
        )
        val facts = OutputFacts(
            deviceId = dev.id,
            deviceType = coreType(dev.type),
            mixerBehaviorGranted = MixerBehavior.BIT_PERFECT,
            actualFormat = negotiatedFmt,
            effectsActive = false,
            volumeMode = VolumeMode.HARDWARE,
            // Playback must still establish the actual route.
            verification = Verification.ASSUMED,
        )
        return TierANegotiation(
            granted = true,
            androidEncoding = pf.encoding,
            negotiatedFormat = negotiatedFmt,
            facts = facts,
        )
    }

    fun scan(): String {
        val sb = StringBuilder()
        sb.appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        sb.appendLine("System bit-perfect API available: $bitPerfectSupported")
        sb.appendLine()
        val list = outputDevices()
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
        if (usbAudioDevice() == null) {
            sb.appendLine("\nNo USB audio output detected. Plug in a USB DAC and scan again.")
        }
        return sb.toString()
    }

    fun tryBitPerfect(wantRate: Int?): Result {
        if (!bitPerfectSupported) return Result("Needs Android 14 (API 34) or newer.", null)
        val dev = usbAudioDevice() ?: return Result("No USB audio output detected.", null)

        val all = am.getSupportedMixerAttributes(dev)
        val supported = all.filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
        if (supported.isEmpty()) {
            return Result(
                "Android lists ${all.size} formats for ${dev.productName}, but none with " +
                    "bit-perfect behavior. This firmware does not offer system bit-perfect mode " +
                    "for this DAC. Direct USB path (Tier B) is needed here.",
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
            actualFormat = AudioFormat(
                sampleRate = fmt.sampleRate,
                bitDepth = bitsOf(fmt.encoding),
                channels = Integer.bitCount(fmt.channelMask).coerceAtLeast(1),
            ),
            effectsActive = false,
            volumeMode = VolumeMode.UNKNOWN,
            verification = Verification.ASSUMED,
        )
        return Result(sb.toString(), facts)
    }

    fun clear(): String {
        if (!bitPerfectSupported) return "Needs Android 14 (API 34) or newer."
        val dev = usbAudioDevice() ?: return "No USB audio output detected."
        val ok = am.clearPreferredMixerAttributes(musicAttrs, dev)
        return "Cleared preferred mixer attributes: $ok"
    }

    private fun isUsb(d: AudioDeviceInfo): Boolean =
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
        else -> 16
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
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_AUX_LINE -> OutputDeviceType.HEADSET
        else -> OutputDeviceType.OTHER
    }
}
