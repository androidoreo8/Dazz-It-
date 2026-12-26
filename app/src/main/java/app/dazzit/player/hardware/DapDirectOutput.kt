package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat as AndroidFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import app.dazzit.player.core.AudioUiEnhancementPrefs
import app.dazzit.player.core.HeadphoneJackOverride
import java.lang.ref.WeakReference

data class DapDirectConfig(
    val enabled: Boolean = false,
    val vendorHint: String = "",
)

data class DapDirectReport(
    val deviceLabel: String,
    val androidVersionLabel: String,
    val isLikelyDap: Boolean,
    val activeWiredOutput: String,
    val bitPerfectMixerApiAvailable: Boolean,
    val appliedVendorHint: String,
    val summary: String,
)

/**
 * Clean-room DAP internal DAC direct-output helper.
 *
 * NOTE: On Android DAPs (e.g., Surfans F20 Pro+, FiiO, HiBy, Shanling, iBasso),
 * normal non-root apps cannot open `/dev/snd/pcm*` directly. Instead, this helper:
 *  1. Routes AudioTrack explicitly to the wired/line internal output when no USB DAC is connected.
 *  2. Lets AudioTrack keep the track's exact sample rate & bit depth so SRC-free vendor
 *     AudioFlinger implementations can pass PCM through without resampling.
 *  3. Optionally applies a user-supplied `AudioManager.setParameters(...)` vendor hint safely.
 *
 * Kotlin only observes and applies hints; `rust-core/src/fidelity.rs` remains the sole
 * authority for `OutputStatus` and never fakes "Bit-Perfect" for unverified internal DAC paths.
 */
object DapDirectOutput {
    private const val PREFS_NAME = "dazzit_dap_direct"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_VENDOR_HINT = "vendor_hint"

    private val DAP_TOKENS = listOf(
        "surfans", "f20", "fiio", "hiby", "shanling", "ibasso", "cayin",
        "walkman", "nw-a", "nw-wm", "nw-zx", "astell", "ak_", "tempotec",
        "hidizs", "xduoo", "lotoo", "colorfly", "onkyo", "dp-x", "pioneer",
        "xdp-", "meizu hifi",
    )

    private val LG_QUAD_DAC_TOKENS = listOf(
        "lm-v", "lm-g", "lg-h990", "lg-h930", "lg-v", "v20", "v30", "v35",
        "v40", "v50", "v60", "g7", "g8", "velvet", "wing", "quad dac",
    )

    fun isLikelyLgQuadDacDevice(): Boolean {
        val mfr = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        if (!mfr.contains("lg") && !mfr.contains("lge")) return false
        val sig = "${Build.MODEL} ${Build.DEVICE} ${Build.PRODUCT}".lowercase()
        return LG_QUAD_DAC_TOKENS.any { sig.contains(it) }
    }

    fun isLikelyDapDevice(): Boolean {
        if (isLikelyLgQuadDacDevice()) return true
        val signature = listOf(
            Build.MANUFACTURER,
            Build.BRAND,
            Build.MODEL,
            Build.DEVICE,
            Build.PRODUCT,
        ).joinToString(" ").lowercase()
        return DAP_TOKENS.any { signature.contains(it) }
    }

    fun loadConfig(context: Context): DapDirectConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return DapDirectConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            vendorHint = prefs.getString(KEY_VENDOR_HINT, "").orEmpty().trim(),
        )
    }

    fun saveConfig(context: Context, config: DapDirectConfig) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putString(KEY_VENDOR_HINT, config.vendorHint.trim())
            .apply()
    }

    // Android port IDs only describe the current connection. Never persist them across boots.
    private var selectedPort: Int? = null
    private var currentTrack: WeakReference<AudioTrack>? = null

    @Synchronized
    fun routedDevice(): AudioDeviceInfo? = runCatching { currentTrack?.get()?.routedDevice }.getOrNull()

    @Synchronized
    fun findPreferredInternalDapDevice(audioManager: AudioManager, context: Context? = null): AudioDeviceInfo? {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val mode = context?.let { AudioUiEnhancementPrefs.ensureLoaded(it).headphoneJackOverride }
            ?: HeadphoneJackOverride.AUTO
        val wired = outputs.filter { isWiredPort(it.type) }
        val id = preferredPortId(
            mode, wired.map { it.id }, selectedPort,
            outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.id,
            context?.let { loadConfig(it).enabled } == true,
        )
        return outputs.firstOrNull { it.id == id }
    }

    @Synchronized
    fun selectPort(context: Context, port: AudioDeviceInfo): Boolean {
        val mode = if (isWiredPort(port.type)) HeadphoneJackOverride.JACK else HeadphoneJackOverride.SPEAKER
        val track = currentTrack?.get()?.takeIf { it.state == AudioTrack.STATE_INITIALIZED }
        if (track != null && !runCatching { track.setPreferredDevice(port) }.getOrDefault(false)) return false
        selectedPort = port.id.takeIf { mode == HeadphoneJackOverride.JACK }
        AudioUiEnhancementPrefs.update(context) { it.copy(headphoneJackOverride = mode) }
        return true
    }

    @Synchronized
    fun refreshRoute(context: Context, manager: AudioManager, reset: Boolean = false) {
        if (reset || manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { it.id == selectedPort }) {
            selectedPort = null
        }
        val track = currentTrack?.get() ?: return
        val target = findPreferredInternalDapDevice(manager, context)
        runCatching { track.setPreferredDevice(target) }
    }

    /**
     * Reads verified ES9018 internal DAP hardware DAC properties (e.g. Surfans F20 Pro+).
     * Returns non-null only when the firmware actually exposes `persist.vendor.audiohal.es9018_volume`.
     */
    fun readEs9018HardwareVolume(): Int? =
        readSysProp("persist.vendor.audiohal.es9018_volume").toIntOrNull()

    fun hasEs9018HardwareVolume(): Boolean = readEs9018HardwareVolume() != null

    fun readEs9018Gain(): Int? =
        readSysProp("persist.vendor.audio.es9018.gain").toIntOrNull()
            ?: readSysProp("persist.sys.audio.es9018.gain").toIntOrNull()

    fun isBesLoudnessEnabled(): Boolean =
        readSysProp("persist.vendor.audiohal.besloudness_state") == "1"

    fun readWiredDirectFocusUid(): String =
        readSysProp("sys.audio.wired_direct_focus_uid")

    @android.annotation.SuppressLint("PrivateApi")
    private fun readSysProp(key: String): String =
        runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String).orEmpty().trim()
        }.getOrDefault("")

    /**
     * Applies an optional vendor `AudioManager.setParameters(hint)` string safely.
     * Returns true only when a non-blank hint was invoked without throwing.
     */
    fun applyVendorDirectHint(audioManager: AudioManager, config: DapDirectConfig): Boolean {
        if (!config.enabled) return false
        val hint = config.vendorHint.trim()
        if (hint.isEmpty() || !hint.contains('=')) return false
        return runCatching {
            audioManager.setParameters(hint)
            true
        }.getOrDefault(false)
    }

    /**
     * Configures an [AudioTrack] for internal DAP direct output when no USB DAC is preferred.
     */
    @Synchronized
    fun configureAudioTrack(
        context: Context,
        audioManager: AudioManager,
        track: AudioTrack,
        hasUsbPreferred: Boolean,
    ): Boolean {
        currentTrack = if (hasUsbPreferred) null else WeakReference(track)
        if (hasUsbPreferred) return false
        val target = findPreferredInternalDapDevice(audioManager, context)
        val accepted = target != null && runCatching { track.setPreferredDevice(target) }.getOrDefault(false)
        val config = loadConfig(context)
        if (config.enabled && (target?.let { isWiredPort(it.type) }
                ?: audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isWiredPort(it.type) })) {
            applyVendorDirectHint(audioManager, config)
        }
        return accepted
    }

    /**
     * Selects the highest-fidelity PCM encoding supported by Android's AudioTrack for a source depth.
     */
    fun preferredPcmEncoding(bitDepth: Int): Int = when {
        bitDepth >= 32 -> AndroidFormat.ENCODING_PCM_32BIT
        bitDepth >= 24 && Build.VERSION.SDK_INT >= 31 -> AndroidFormat.ENCODING_PCM_24BIT_PACKED
        bitDepth >= 24 -> AndroidFormat.ENCODING_PCM_FLOAT
        else -> AndroidFormat.ENCODING_PCM_16BIT
    }

    fun buildReport(context: Context, audioManager: AudioManager): DapDirectReport {
        val cfg = loadConfig(context)
        val internalDev = routedDevice() ?: findPreferredInternalDapDevice(audioManager, context)
        val devName = internalDev?.let { dev ->
            val label = dev.productName?.toString()?.trim().orEmpty().ifBlank { "Wired Output" }
            "$label (type ${dev.type})"
        } ?: if (audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isWiredPort(it.type) }) {
            "System-selected output"
        } else "None detected"
        val api34 = Build.VERSION.SDK_INT >= 34
        val esVol = readEs9018HardwareVolume()
        val esGain = readEs9018Gain()
        val besLoudness = isBesLoudnessEnabled()
        val fiio = FiioDapDsdNative.readCapabilities()
        val summary = buildString {
            append(if (cfg.enabled) "Rate-match routing ON" else "Rate-match routing OFF")
            if (esVol != null) {
                append(" · ES9018 HW Vol $esVol")
                if (esGain != null) append(" (gain $esGain)")
                if (besLoudness) append(" · Note: BesLoudness ON")
            }
            if (fiio.dsdNativeSupported) {
                append(" · DSD${fiio.maxDsdRate} Native (fmt ${fiio.dsdAudioTrackFormat})")
            }
            append(" · ")
            append(if (api34) "Android 14+ Bit-Perfect Mixer API available" else "Android ${Build.VERSION.RELEASE} (no mixer bit-perfect API)")
            append(" · Status stays Unverified unless HAL/USB confirms passthrough.")
        }
        return DapDirectReport(
            deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersionLabel = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            isLikelyDap = isLikelyDapDevice(),
            activeWiredOutput = devName,
            bitPerfectMixerApiAvailable = api34,
            appliedVendorHint = if (cfg.enabled) cfg.vendorHint else "",
            summary = summary,
        )
    }
}

internal fun isWiredPort(type: Int): Boolean =
    AudioOutputController.classifyDeviceType(type) == OutputEndpointKind.WIRED

internal fun preferredPortId(
    mode: HeadphoneJackOverride,
    wired: List<Int>,
    selected: Int?,
    speaker: Int?,
    direct: Boolean,
): Int? = when (mode) {
    HeadphoneJackOverride.AUTO -> if (direct) wired.singleOrNull() else null
    HeadphoneJackOverride.JACK -> selected?.takeIf { it in wired } ?: wired.singleOrNull()
    HeadphoneJackOverride.SPEAKER -> speaker
}
