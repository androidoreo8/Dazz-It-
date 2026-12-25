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
    /**
     * Sample rate passed to AudioTrack for the given DSD rate multiplier
     * per the FIIO HiFi Player Third-Party App DSD Native Adaptation Guide.
     */
    fun audioTrackSampleRateForDsd(dsdRate: Int): Int? = when (dsdRate) {
        64 -> if (maxDsdRate >= 64) 88_200 else null
        128 -> if (maxDsdRate >= 128) 176_400 else null
        256 -> if (maxDsdRate >= 256) 352_800 else null
        512 -> if (maxDsdRate >= 512) 705_600 else null
        else -> null
    }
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

    /**
     * Converts 8-byte stereo DSD chunks `[L0, L1, L2, L3, R0, R1, R2, R3]` into FiiO's
     * 16-bit interleaved H8L8 byte-swapped output:
     * `[L1, L0, R1, R0, L3, L2, R3, R2]`.
     */
    fun convertByteOrder16BitInterleaved(input: ByteArray, length: Int = input.size): ByteArray {
        val aligned = length and 7.inv()
        val output = ByteArray(aligned)
        var i = 0
        while (i < aligned) {
            // 16-bit left word 0
            output[i] = input[i + 1]
            output[i + 1] = input[i]
            // 16-bit right word 0
            output[i + 2] = input[i + 5]
            output[i + 3] = input[i + 4]
            // 16-bit left word 1
            output[i + 4] = input[i + 3]
            output[i + 5] = input[i + 2]
            // 16-bit right word 1
            output[i + 6] = input[i + 7]
            output[i + 7] = input[i + 6]
            i += 8
        }
        return output
    }

    @SuppressLint("PrivateApi")
    private fun readSystemProperty(key: String): String =
        runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String).orEmpty().trim()
        }.getOrDefault("")
}
