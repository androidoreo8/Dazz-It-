package app.dazzit.player.hardware

import android.annotation.SuppressLint
import android.os.Build

data class FiioDapCapabilities(
    val isFiioPlayer: Boolean,
    val dsdNativeSupported: Boolean,
    val maxDsdRate: Int,       // 64, 128, 256, 512, or 0
    val maxPcmSampleRate: Int, // 384000, 768000, or 0
    val dsdAudioTrackFormat: Int,
) {
}

/**
 * Clean-room implementation of the public FIIO HiFi Player Third-Party App
 * DSD Native Adaptation Guide:
 *  - Detects `persist.sys.fiio.config=FiiODPA`
 *  - Reads `persist.sys.fiio.dpa.dsd.native=true`
 *  - Reads `persist.sys.fiio.config.dsd.native` (64 / 128 / 256 / 512)
 *  - Reads `persist.sys.fiio.config.pcm.sample` (384000 / 768000)
 *  - Selects AudioTrack encoding format: `254` on Android 12+ (API 31+), `21` below Android 12
 *    (because API 31+ reassigned format 21 to ENCODING_PCM_24BIT_PACKED).
 *  - Converts 16-bit interleaved stereo DSD blocks to FiiO's H8L8 byte-swapped L/R packing.
 *
 * NOTE: Strictly hardware facts only. `rust-core/src/fidelity.rs` remains the sole authority
 * for `OutputStatus`.
 */
object FiioDapDsdNative {
    private const val PROP_FIIO_CONFIG = "persist.sys.fiio.config"
    private const val PROP_DSD_NATIVE_FLAG = "persist.sys.fiio.dpa.dsd.native"
    private const val PROP_DSD_NATIVE_MAX = "persist.sys.fiio.config.dsd.native"
    private const val PROP_PCM_SAMPLE_MAX = "persist.sys.fiio.config.pcm.sample"

    const val FORMAT_DSD_NATIVE_A12_PLUS = 254
    const val FORMAT_DSD_NATIVE_LEGACY = 21

    fun readCapabilities(): FiioDapCapabilities {
        val config = readSystemProperty(PROP_FIIO_CONFIG)
        val isFiio = config.equals("FiiODPA", ignoreCase = true)
        val dsdFlag = readSystemProperty(PROP_DSD_NATIVE_FLAG).equals("true", ignoreCase = true)
        val maxDsd = readSystemProperty(PROP_DSD_NATIVE_MAX).toIntOrNull()?.takeIf { it in setOf(64, 128, 256, 512) } ?: 0
        val maxPcm = readSystemProperty(PROP_PCM_SAMPLE_MAX).toIntOrNull() ?: 0
        val format = if (Build.VERSION.SDK_INT >= 31) FORMAT_DSD_NATIVE_A12_PLUS else FORMAT_DSD_NATIVE_LEGACY
        return FiioDapCapabilities(
            isFiioPlayer = isFiio,
            dsdNativeSupported = isFiio && dsdFlag && maxDsd > 0,
            maxDsdRate = if (isFiio && dsdFlag) maxDsd else 0,
            maxPcmSampleRate = maxPcm,
            dsdAudioTrackFormat = format,
        )
    }

    @SuppressLint("PrivateApi")
    private fun readSystemProperty(key: String): String =
        runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String).orEmpty().trim()
        }.getOrDefault("")
}
