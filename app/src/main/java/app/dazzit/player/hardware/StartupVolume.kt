package app.dazzit.player.hardware

import java.util.concurrent.atomic.AtomicBoolean

/** One decision per process. Restores, service launches and deep links cannot arm it later. */
internal class StartupVolume {
    private val claimed = AtomicBoolean()
    fun claim(freshLauncher: Boolean): Boolean = claimed.compareAndSet(false, true) && freshLauncher

    enum class Result { SKIPPED, APPLIED, BLOCKED }

    fun apply(enabled: Boolean, percent: Int, maximum: Int, read: () -> Int, write: (Int) -> Unit): Result {
        if (!enabled || percent !in 0..100 || maximum <= 0) return Result.SKIPPED
        // Round down, so an available media step never exceeds the selected percentage.
        val target = (maximum.toLong() * percent / 100).toInt()
        return try {
            if (read() != target) write(target)
            if (read() == target) Result.APPLIED else Result.BLOCKED
        } catch (_: RuntimeException) {
            Result.BLOCKED
        }
    }
}
