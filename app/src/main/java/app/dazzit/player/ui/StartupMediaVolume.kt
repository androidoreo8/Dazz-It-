package app.dazzit.player.ui

import android.content.Intent
import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import app.dazzit.player.hardware.StartupVolume
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val coldLaunch = StartupVolume()

internal fun ComponentActivity.applyStartupMediaVolume(restored: Boolean, model: () -> DazzitViewModel): kotlinx.coroutines.Job? {
    if (!coldLaunch.claim(!restored && intent?.action == Intent.ACTION_MAIN &&
            intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0)) return null
    return lifecycleScope.launch {
        lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
        val vm = model()
        val settings = vm.settingsStore.settingsFlow.first()
        if (!settings.startupVolumeEnabled || isFinishing || isDestroyed) return@launch
        val audio = vm.audioManager
        val stream = AudioManager.STREAM_MUSIC
        val result = runCatching {
            if (audio.isVolumeFixed || audio.isStreamMute(stream) || audio.isMusicActive ||
                vm.directUsbId() != null || vm.localEngine.directDsdDeviceId != null
            ) StartupVolume.Result.SKIPPED
            else coldLaunch.apply(true, settings.startupVolumePercent, audio.getStreamMaxVolume(stream),
                { audio.getStreamVolume(stream) }, { audio.setStreamVolume(stream, it, 0) })
        }.getOrDefault(StartupVolume.Result.BLOCKED)
        when (result) {
            StartupVolume.Result.BLOCKED -> vm.setTransientStatus("Android kept a different media volume.")
            StartupVolume.Result.SKIPPED -> vm.setTransientStatus("Startup volume skipped. Media volume unchanged.")
            StartupVolume.Result.APPLIED -> Unit
        }
    }
}

internal fun DazzitViewModel.saveStartupVolume(enabled: Boolean? = null, percent: Int? = null) {
    viewModelScope.launch { settingsStore.setStartupVolume(enabled, percent) }
}
