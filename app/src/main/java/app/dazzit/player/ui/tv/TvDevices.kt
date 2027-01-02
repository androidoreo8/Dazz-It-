package app.dazzit.player.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import app.dazzit.player.share.OfferQr
import app.dazzit.player.sync.*
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.wheel.*
import kotlinx.coroutines.*

@Composable
internal fun TvWiddit(
    vm: DazzitViewModel, page: WheelPage, state: WheelShellState, edit: (WheelText) -> Unit,
) {
    val controller = vm.widditController
    val session by controller.state.collectAsStateWithLifecycle()
    val rows = when {
        session.active -> listOf(state.link(TvScreen.PLAYER), tvRow("Leave room") { controller.leaveOrEndRoom() })
        session.pendingRoomCode != null -> listOf(tvRow("Cancel request", "Waiting for the host") {
            controller.cancelPendingJoin()
        })
        session.busy -> listOf(tvRow("Back", "Joining") { state.pop() })
        else -> listOf(tvRow("Join by code", if (session.errorMessage != null) "Couldn’t join" else "6 characters") {
            edit(WheelText("", set = controller::joinRoom))
        })
    }
    TvList(page, rows) { TvHeading(page.title) }
}

private sealed interface DeviceStep {
    object ListDevices : DeviceStep
    class Waiting(val title: String) : DeviceStep
    class Offer(val qr: String) : DeviceStep
    class Compare(val code: String, val answer: CompletableDeferred<Boolean>) : DeviceStep
    class Review(val id: String, val candidate: String, val change: ProfileSync.Review) : DeviceStep
}

/** Same two-party confirmation and change review as My devices. Only the phone needs a camera. */
@Composable
internal fun TvDevices(vm: DazzitViewModel, page: WheelPage, state: WheelShellState) {
    val sync = vm.profileSync
    val saved by sync.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val wifi = remember(lifecycle) { ProfileWifi(context, lifecycle) }
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<DeviceStep>(DeviceStep.ListDevices) }
    var job by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf("") }
    fun cancel() {
        job?.cancel()
        step = DeviceStep.ListDevices
        message = ""
    }
    fun work(title: String, run: suspend () -> Unit) {
        job?.cancel()
        message = ""
        step = DeviceStep.Waiting(title)
        job = scope.launch {
            try {
                run()
                return@launch
            } catch (cancelled: CancellationException) {
                ensureActive()
            } catch (_: Exception) {
                // Do not expose network details or pairing data in error messages.
            } catch (_: LinkageError) {
                message = "Unavailable in this build"
            }
            if (message.isEmpty()) message = "Couldn’t sync. Check Wi-Fi on both devices."
            step = DeviceStep.ListDevices
        }
    }
    LaunchedEffect(sync) {
        if (saved == null) work("Loading") { sync.load(); step = DeviceStep.ListDevices }
    }
    fun pair() = work("Preparing code") {
        lifecycle.withResumed { }
        val pin = wifi.pair(host = true, scanned = null, showQr = { qr ->
            if (qr != null) step = DeviceStep.Offer(qr)
        }, approve = { code ->
            val answer = CompletableDeferred<Boolean>()
            step = DeviceStep.Compare(code.chunked(4).joinToString(" "), answer)
            answer.await().also { step = DeviceStep.Waiting("Waiting for phone") }
        })
        if (pin != null) {
            sync.remember(pin.device())
            message = "Paired"
        }
        step = DeviceStep.ListDevices
    }
    fun exchange(id: String) = work("Choose Sync now on your phone") {
        val candidate = wifi.exchange(id.pin(), sync.outgoing())
        step = DeviceStep.Review(id, candidate, sync.review(candidate))
    }
    val current = step
    BackHandler(current != DeviceStep.ListDevices) { cancel() }
    key(current) {
        val cancel = tvRow("Cancel") { cancel() }
        val rows = when (current) {
            DeviceStep.ListDevices -> buildList {
                if (saved == null) add(tvRow("Back") { state.pop() })
                else {
                    add(tvRow("Add a device") { pair() })
                    saved?.devices?.forEach { (id, device) ->
                        add(tvRow(device.name, "Sync now") { exchange(id) })
                    }
                    if (saved?.undo != null) add(tvRow("Undo last sync") {
                        work("Undoing") { sync.undo(); step = DeviceStep.ListDevices }
                    })
                }
            }
            is DeviceStep.Waiting, is DeviceStep.Offer -> listOf(cancel)
            is DeviceStep.Compare -> listOf(
                tvRow("No") { current.answer.complete(false) },
                tvRow("Codes match") { current.answer.complete(true) },
            )
            is DeviceStep.Review -> buildList {
                val summary = current.change.summary
                if (!summary.empty) add(cancel)
                addAll(changes(summary))
                add(tvRow(if (summary.empty) "Done" else "Apply") {
                    work("Applying") {
                        val revised = sync.accept(current.candidate, current.id, current.change)
                        if (revised == null) {
                            message = "Synced"
                            step = DeviceStep.ListDevices
                        } else step = DeviceStep.Review(current.id, current.candidate, revised)
                    }
                })
            }
        }
        val activePage = if (current == DeviceStep.ListDevices) page else remember { WheelPage(WheelKind.ROOT, page.title) }
        TvList(activePage, rows) {
            Column(Modifier.fillMaxWidth(.42f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TvHeading(page.title)
                when (current) {
                    DeviceStep.ListDevices -> if (message.isNotBlank()) TvHeading(message)
                    is DeviceStep.Waiting -> TvHeading(current.title)
                    is DeviceStep.Offer -> {
                        OfferQr(current.qr)
                        TvHeading("Scan from My devices on your phone")
                    }
                    is DeviceStep.Compare -> { TvHeading("Same code on both?"); TvHeading(current.code) }
                    is DeviceStep.Review -> TvHeading(if (current.change.summary.empty) "Up to date" else "Changes on this TV")
                }
            }
        }
    }
}

private fun changes(summary: ProfileReview): List<WheelRow> = with(summary) {
    buildList {
        fun count(name: String, value: Int) {
            if (value > 0) add(tvRow(name, value.toString()) {})
        }
        count("Likes", likes)
        count("Likes removed", unlikes)
        count("Ratings", ratings - clearedRatings)
        count("Ratings cleared", clearedRatings)
        count("Pins", pins)
        count("Pins removed", removedPins)
        count("Songs removed from playlists", removedItems)
        count("New playlists", newPlaylists.size)
        count("Updated playlists", changedPlaylists.size)
        removedPlaylists.forEach { add(tvRow("Remove playlist", it) {}) }
        count("Settings", settings)
        count("Plays", plays)
        if (historyChanged && plays == 0) add(tvRow("Listening history updated") {})
        count("Missing songs", missing)
    }
}
