package app.dazzit.player.stream.dacit

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.stream.Bpa1RingSession
import kotlin.math.abs

enum class StreamCodec { AUTO, PCM, OPUS, ADPCM }
enum class BufferMode(val target: Int, val capacity: Int) {
    AUTO(480, 1440), LOW(100, 360), STABLE(960, 2000)
}
enum class ReceiverPath { AUTO, USB, HAL, VENDOR, SYSTEM }

data class LinkPreferences(
    val codec: StreamCodec = StreamCodec.AUTO,
    val kbps: Int = 160,
    val sampleRate: Int = 0,
    val buffer: BufferMode = BufferMode.AUTO,
    val path: ReceiverPath = ReceiverPath.AUTO,
    val wifi: Boolean = true,
    val stopOnUnplug: Boolean = true,
) {
    // The Rust ring primes (and re-primes) at half target. Both room outputs need
    // 250 ms of jitter cover plus a 40 ms send, device queue and blocking write.
    internal fun openRing(format: AudioFormat, offlineRoom: Boolean): Bpa1RingSession =
        if (offlineRoom) Bpa1RingSession(format, targetMs = 800, capacityMs = 1200)
        else Bpa1RingSession(format, buffer.target, buffer.capacity)

    fun save(context: Context) {
        context.getSharedPreferences("stream_options", 0).edit()
            .putString("codec", codec.name).putInt("kbps", kbps).putInt("rate", sampleRate)
            .putString("buffer", buffer.name).putString("path", path.name)
            .putBoolean("wifi", wifi).putBoolean("stopOnUnplug", stopOnUnplug).apply()
    }

    companion object {
        val rates = listOf(44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000, 705600, 768000)
        val bitrates = listOf(64, 96, 128, 160, 192, 256, 320, 384)
        fun load(context: Context): LinkPreferences {
            val pref = context.getSharedPreferences("stream_options", 0)
            return LinkPreferences(
                StreamCodec.values().find { it.name == pref.getString("codec", "") } ?: StreamCodec.AUTO,
                pref.getInt("kbps", 160).takeIf { it in bitrates } ?: 160,
                pref.getInt("rate", 0).takeIf { it in rates || it in -2..0 } ?: 0,
                BufferMode.values().find { it.name == pref.getString("buffer", "") } ?: BufferMode.AUTO,
                ReceiverPath.values().find { it.name == pref.getString("path", "") } ?: ReceiverPath.AUTO,
                pref.getBoolean("wifi", true), pref.getBoolean("stopOnUnplug", true),
            )
        }
    }
}

internal fun chooseRate(original: Int, choice: Int, supports: List<List<Int>>): Int {
    val reports = supports.map { list -> list.filter { it in 8000..768000 }.toSet() }.filter { it.isNotEmpty() }
    val common = reports.reduceOrNull { a, b -> a.intersect(b) }.orEmpty()
    if (choice == -2) {
        require(reports.all { original in it }) { "Receiver does not support the source rate" }
        return original
    }
    val wanted = if (choice > 0) choice else original
    if (common.isEmpty()) return wanted
    if (choice == -1) return common.max()
    if (wanted in common) return wanted
    val family = if (wanted % 44100 == 0) 44100 else 48000
    return common.filter { it % family == 0 }.ifEmpty { common.toList() }.minBy { abs(it - wanted) }
}

internal fun receiverCaps(context: Context): CapabilitiesPayload {
    val manager = requireNotNull(context.getSystemService(AudioManager::class.java))
    val devices = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    val dac = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
        it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY }
    val rates = dac?.sampleRates?.filter { it in 8000..768000 }?.distinct()?.sorted().orEmpty()
    return CapabilitiesPayload(maxRateHz = rates.maxOrNull() ?: 0, supportedRates = rates,
        activeOutLabel = dac?.productName?.toString().orEmpty())
}

internal class AdaptiveLead(private val mode: BufferMode) {
    private var previous = Long.MIN_VALUE
    private var previousErrors = 0
    private var cleanSince = 0L
    private var extra = 140
    // Preserve the learned margin across an intentional pause. Wall time spent paused
    // is neither a network stall nor evidence of a stable connection.
    @Synchronized fun resume() {
        previous = Long.MIN_VALUE
    }

    @Synchronized fun observe(now: Long, errors: Int, queuedMs: Int = 0): Int {
        if (mode != BufferMode.AUTO) return mode.target
        if (previous == Long.MIN_VALUE) cleanSince = now
        val lateAndLow = previous != Long.MIN_VALUE && now - previous > 100_000_000L &&
            queuedMs < mode.target
        if (errors > previousErrors || lateAndLow) {
            extra = (extra + 160).coerceAtMost(760)
            cleanSince = now
        } else if (now - cleanSince > 15_000_000_000L) {
            extra = (extra - 40).coerceAtLeast(140)
            cleanSince = now
        }
        previous = now
        previousErrors = errors
        return mode.target + extra
    }
}
