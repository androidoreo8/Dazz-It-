package app.dazzit.player.hardware

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import app.dazzit.player.ui.DazzitViewModel

/** Main-thread owner shared across task removal, foreground playback and re-entry. */
internal object PlaybackOwner : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
    private var activities = 0
    private var recreating = false

    fun player(app: Application): DazzitViewModel =
        ViewModelProvider(this, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[
            DazzitViewModel::class.java
        ]

    fun attach() {
        recreating = false
        activities++
    }

    fun detach(changing: Boolean) {
        activities--
        recreating = changing
        if (!PlaybackSessionBridge.currentSnapshot().needsForeground) releaseIfUnused()
    }

    fun serviceDestroyed() = releaseIfUnused()

    private fun releaseIfUnused() {
        if (activities == 0 && !recreating) viewModelStore.clear()
    }
}
