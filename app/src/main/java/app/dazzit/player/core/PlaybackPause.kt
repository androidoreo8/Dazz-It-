package app.dazzit.player.core

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Block a paused worker without polling. Call set(false) on resume, stop and track switches. */
internal class PlaybackPause {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    @Volatile private var paused = false

    fun get() = paused

    fun set(value: Boolean) = lock.withLock {
        paused = value
        if (!value) changed.signalAll()
    }

    fun awaitResume(cancelled: () -> Boolean) = lock.withLock {
        while (paused && !cancelled()) changed.await()
    }
}
