package app.dazzit.player.ui.components

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.dazzit.player.ui.hig.HigButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.DualDazzProbe
import uniffi.dazzit_core.DualDazzResult

internal data class DualPorts(val wired: Int, val bluetooth: Int)

// IDs must come from the current Android output list, never from a USB fd,
// remembered preference, display name, or a default/speaker fallback.
internal fun dualPorts(api: Int, outputs: List<Pair<Int, Int>>): DualPorts? {
    if (api < 36) return null
    val wired = outputs.singleOrNull { (_, type) ->
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_DEVICE || type == AudioDeviceInfo.TYPE_USB_HEADSET
    }?.first ?: return null
    val bluetooth = outputs.singleOrNull { (_, type) ->
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }?.first ?: return null
    return DualPorts(wired, bluetooth).takeIf { wired > 0 && bluetooth > 0 && bluetooth != wired }
}

private fun AudioManager.currentPorts() = dualPorts(
    Build.VERSION.SDK_INT,
    getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isSink }.map { it.id to it.type },
)

private suspend fun checkRoutes(manager: AudioManager): DualDazzResult = withContext(Dispatchers.IO) {
    val ports = manager.currentPorts() ?: return@withContext DualDazzResult.UNAVAILABLE
    if (manager.isMusicActive) return@withContext DualDazzResult.UNAVAILABLE
    DualDazzProbe(ports.wired, ports.bluetooth).use { probe ->
        var result = DualDazzResult.CHECKING
        var tick = 0
        while (result == DualDazzResult.CHECKING) {
            delay(10)
            if (tick++ % 5 == 0 && ports != manager.currentPorts()) return@use DualDazzResult.UNAVAILABLE
            result = probe.sample()
        }
        if (ports == manager.currentPorts()) result else DualDazzResult.UNAVAILABLE
    }
}

@Composable
internal fun DualDazzLab(idle: Boolean, running: Boolean, setRunning: (Boolean) -> Unit) {
    val manager = LocalContext.current.getSystemService(AudioManager::class.java)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val allowed = idle && lifecycle == Lifecycle.State.RESUMED && manager != null
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(running, allowed) {
        if (!running) return@LaunchedEffect
        if (!allowed) {
            setRunning(false)
            message = null
            return@LaunchedEffect
        }
        message = try {
            when (checkRoutes(manager)) {
                DualDazzResult.SILENT_PROGRESS -> "Both silent streams advanced. Audible sync is unverified."
                DualDazzResult.UNSTABLE -> "The streams stalled or drifted apart."
                else -> "Two separate routes could not be verified."
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            "Route check unavailable."
        } catch (_: LinkageError) {
            "Route check unavailable."
        }
        setRunning(false)
    }
    Text("DualDazz lab")
    Text("Stop playback and connect one wired or Android USB output and one Bluetooth headset.")
    HigButton(
        text = if (running) "Checking silent streams…" else "Check with silence",
        enabled = allowed && !running,
        onClick = { message = null; setRunning(true) },
    )
    message?.let { Text(it) }
}
