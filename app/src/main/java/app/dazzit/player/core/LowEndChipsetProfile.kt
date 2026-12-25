package app.dazzit.player.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build

data class DevicePerformanceProfile(
    val isWeakChipset: Boolean,
    val chipsetLabel: String,
    val totalRamMb: Long,
    val disableHeavyBlur: Boolean,
    val recommendedArtworkMaxPx: Int,
    val maxVisualizerFps: Int,
    val reduceSpringMotion: Boolean,
)

/**
 * Clean-room hardware profile tuned for weak DAP / entry-level SoCs such as:
 * - Surfans F20 Pro+ (MediaTek MT6762 / Helio P22, k62v1_64_bsp, PowerVR GE8320)
 * - Samsung Galaxy A04 (MediaTek MT6765 / Helio P35)
 * - Other entry-level MTK / Rockchip / Allwinner DAP chipsets or low-RAM devices.
 *
 * Cuts GPU blur overhead, bitmap decode RAM (4x-16x), and visualizer frame pressure
 * without touching audio fidelity or `rust-core/src/fidelity.rs`.
 */
object LowEndChipsetProfile {
    private val WEAK_SOC_TOKENS = listOf(
        "mt6762", "k62v1", "mt6765", "mt6761", "mt6739", "mt6737",
        "mt6750", "mt6753", "mt6580", "mt8167", "mt8168",
        "rk3326", "rk3328", "rk3368", "rk3562", "rk3566",
        "sc9863", "sc9832", "allwinner", "sun50i", "surfans", "f20pro",
    )

    @Volatile
    private var cached: DevicePerformanceProfile? = null

    fun detect(context: Context): DevicePerformanceProfile {
        cached?.let { return it }
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val totalRamMb = if (am != null) {
            am.getMemoryInfo(memInfo)
            memInfo.totalMem / (1024L * 1024L)
        } else 0L
        val isLowRamFlag = am?.isLowRamDevice == true
        val sig = listOf(
            Build.HARDWARE,
            Build.BOARD,
            Build.PRODUCT,
            Build.DEVICE,
            Build.MODEL,
            if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else "",
        ).joinToString(" ").lowercase()

        val matchedWeakToken = WEAK_SOC_TOKENS.firstOrNull { sig.contains(it) }
        val isWeak = isLowRamFlag || matchedWeakToken != null || (totalRamMb in 1L..3200L)
        val profile = DevicePerformanceProfile(
            isWeakChipset = isWeak,
            chipsetLabel = matchedWeakToken?.uppercase() ?: Build.HARDWARE.ifBlank { "Standard" },
            totalRamMb = totalRamMb,
            disableHeavyBlur = isWeak,
            recommendedArtworkMaxPx = if (isWeak) 256 else 768,
            maxVisualizerFps = if (isWeak) 30 else 60,
            reduceSpringMotion = isWeak,
        )
        cached = profile
        return profile
    }
}
