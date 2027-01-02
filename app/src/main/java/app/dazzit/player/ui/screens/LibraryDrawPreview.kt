package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.RecapStoryAudioState
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// A content URI may point to a cloud provider even when indexed in the library.
internal fun LibraryTrack.hasLocalDrawSource(): Boolean = when (uri?.scheme) {
    "file" -> uri.authority.isNullOrEmpty() && !uri.path.isNullOrBlank()
    "content" -> (uri.authority == "media" && uri.pathSegments.firstOrNull() != "picker") ||
        uri.authority == "com.android.externalstorage.documents" ||
        uri.authority == "com.android.providers.media.documents"
    else -> false
}

// A late timeout or disposal may arrive after another screen took ownership.
internal fun stopDrawPreview(owned: Long?, current: Long?, exit: (Boolean) -> Unit) {
    if (owned != null && current == owned) exit(false)
}

internal class DrawSample(private val vm: DazzitViewModel) {
    var token by mutableStateOf<Long?>(null)

    fun stop() {
        val owned = token ?: return
        token = null
        stopDrawPreview(owned, vm.recapPreviewSession?.token, vm::exitRecapStoryAudio)
    }
}

@Composable
internal fun LibraryDrawPreview(vm: DazzitViewModel, track: LibraryTrack, sample: DrawSample, valid: () -> Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var message by remember(track) { mutableStateOf<String?>(null) }
    val token = sample.token
    fun stop() = sample.stop()

    DisposableEffect(vm, track, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) stop()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            stop()
        }
    }
    LaunchedEffect(token) {
        if (token == null) return@LaunchedEffect
        val audio = withTimeoutOrNull(15_000L) {
            vm.recapStoryAudioState.first { it !is RecapStoryAudioState.Playing }
        }
        if (audio is RecapStoryAudioState.Unavailable) message = "Preview unavailable."
        stop()
    }

    HigButton(
        if (token == null) "Preview 15s" else "Stop preview",
        onClick = {
            message = null
            when {
                token != null -> stop()
                lifecycle.currentState != Lifecycle.State.RESUMED || !valid() ->
                    message = "Reopen Draw to try again."
                vm.uiState.value.isPlaying || vm.recapPreviewSession != null ->
                    message = "Pause playback before previewing."
                else -> {
                    vm.syncRecapStoryAudio(track.id, muted = false, paused = false)
                    sample.token = vm.recapPreviewSession?.token
                    if (sample.token == null) message = "Preview unavailable."
                }
            }
        },
        modifier = Modifier.fillMaxWidth().testTag("dazz_draw_preview"),
        style = HigButtonStyle.Tinted,
    )
    message?.let { Text(it) }
}
