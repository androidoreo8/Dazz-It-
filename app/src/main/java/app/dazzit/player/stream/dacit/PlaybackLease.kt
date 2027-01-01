package app.dazzit.player.stream.dacit

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Process
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/** Runs [onRelease] exactly once, even if closed concurrently or from another thread. */
internal class LeaseReleaseGuard(private val onRelease: () -> Unit) : Closeable {
    private val released = AtomicBoolean(false)

    val isReleased: Boolean get() = released.get()

    override fun close() {
        if (released.compareAndSet(false, true)) onRelease()
    }
}

/** Only the Wi-Fi boost may be toggled from a control thread. Closing wins over late resumes. */
internal class PlaybackWifiBoost(
    private val isHeld: () -> Boolean,
    private val acquire: () -> Unit,
    private val release: () -> Unit,
) : Closeable {
    private var closed = false

    @Synchronized fun setPlaying(playing: Boolean) {
        if (closed) return
        runCatching {
            if (playing != isHeld()) {
                if (playing) acquire() else release()
            }
        }
    }

    @Synchronized override fun close() {
        setPlaying(false)
        closed = true
    }
}

/** Owned by the worker for one active track. Restore the pool thread on exit. */
@Suppress("DEPRECATION")
internal class PlaybackLease(context: Context?, boost: Boolean, initiallyPlaying: Boolean = true) : Closeable {
    private val saved = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
    val wifiBoost = if (context == null || !boost) null else runCatching {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val kind = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi?.createWifiLock(kind, "DazzIt:Playback")?.apply {
            setReferenceCounted(false)
        }?.let { lock ->
            PlaybackWifiBoost({ lock.isHeld }, { lock.acquire() }, { lock.release() })
                .also { it.setPlaying(initiallyPlaying) }
        }
    }.getOrNull()
    private val releaseGuard = LeaseReleaseGuard {
        wifiBoost?.close()
        saved?.let { priority -> runCatching { Process.setThreadPriority(priority) } }
    }

    init {
        if (saved != null) runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
    }

    override fun close() {
        releaseGuard.close()
    }
}
