package app.dazzit.player.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.share.OfferQr
import app.dazzit.player.share.ScanOffer
import app.dazzit.player.sync.ProfileDevice
import app.dazzit.player.sync.ProfileReview
import app.dazzit.player.sync.ProfileSync
import app.dazzit.player.sync.ProfileWifi
import app.dazzit.player.sync.SyncProblem
import app.dazzit.player.sync.device
import app.dazzit.player.sync.pin
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigNavigationRow
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private sealed interface SyncStep {
    data object Devices : SyncStep
    data class One(val id: String) : SyncStep
    data object Pair : SyncStep
    data object Scan : SyncStep
    data class Show(val code: String?) : SyncStep
    data class Compare(val code: String, val answer: CompletableDeferred<Boolean>) : SyncStep
    data class Busy(val text: String) : SyncStep
    data class Review(val id: String, val candidate: String, val review: ProfileSync.Review) : SyncStep
}

/** One profile across the listener's own devices. Shared by every shell. */
internal object MyDevices {
    private var shown by mutableStateOf(false)

    fun open() {
        shown = true
    }

    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Composable
    fun Host(vm: DazzitViewModel) {
        LaunchedEffect(vm) {
            vm.uiState.first { it.isStartupReady }
            delay(3000)
            try {
                vm.profileSync.watch()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // The sheet tries again and can say what is wrong.
            }
        }
        if (!shown) return
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        HigSheet(onDismissRequest = { shown = false }) {
            val scroll = rememberScrollState()
            Column(
                Modifier.fillMaxWidth().dapScroll(scroll).verticalScroll(scroll).padding(HigSpacing.x2),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) { Devices(vm, lifecycle) }
        }
    }
}

@Composable
private fun Devices(vm: DazzitViewModel, lifecycle: Lifecycle) {
    val context = LocalContext.current
    val sync = vm.profileSync
    val saved by sync.state.collectAsState()
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<SyncStep>(SyncStep.Devices) }
    var message by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    val wifi = remember(lifecycle) { ProfileWifi(context, lifecycle) }

    fun work(action: suspend () -> Unit) {
        job?.cancel()
        message = ""
        job = scope.launch {
            val problem = try {
                action()
                return@launch
            } catch (stopped: CancellationException) {
                // The connection ends itself when the app leaves the screen.
                if (!currentCoroutineContext().isActive) throw stopped
                "Keep Dazz It! open on both devices."
            } catch (known: SyncProblem) {
                known.message.orEmpty()
            } catch (_: Exception) {
                "Couldn’t connect. Try again."
            } catch (_: LinkageError) {
                "Unavailable in this build."
            }
            message = problem
            step = SyncStep.Devices
        }
    }

    fun back() {
        job?.cancel()
        message = ""
        step = SyncStep.Devices
    }

    fun pair(scanned: String?) = work {
        step = if (scanned == null) SyncStep.Show(null) else SyncStep.Busy("Connecting…")
        lifecycle.withResumed { }
        val pin = wifi.pair(
            host = scanned == null, scanned = scanned,
            showQr = { code -> if (step is SyncStep.Show) step = SyncStep.Show(code) },
            approve = { code ->
                val answer = CompletableDeferred<Boolean>()
                step = SyncStep.Compare(code.chunked(4).joinToString(" "), answer)
                answer.await().also { step = SyncStep.Busy("Waiting for the other device…") }
            },
        )
        if (pin == null) {
            step = SyncStep.Devices
        } else {
            val id = pin.device()
            sync.remember(id)
            step = SyncStep.One(id)
        }
    }

    fun start(id: String) = work {
        step = SyncStep.Busy("Tap Sync now on the other device too.")
        val candidate = wifi.exchange(id.pin(), sync.outgoing())
        step = SyncStep.Busy("Comparing…")
        step = SyncStep.Review(id, candidate, sync.review(candidate))
    }

    LaunchedEffect(Unit) { if (saved == null) work { sync.load() } }

    Text("My devices", style = HigType.title2)
    if (message.isNotEmpty()) {
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = HigType.footnote)
    }
    val devices = saved?.devices.orEmpty()
    when (val now = step) {
        SyncStep.Devices -> {
            if (devices.isEmpty()) {
                Text("Likes, ratings, playlists and play counts on all your devices.", style = HigType.body)
            } else {
                HigListSection {
                    for ((id, device) in devices) {
                        HigNavigationRow(device.name, { step = SyncStep.One(id) }, subtitle = lastSync(device))
                    }
                }
            }
            HigButton(
                "Add a device", { step = SyncStep.Pair }, Modifier.fillMaxWidth().testTag("my_devices_add"),
                enabled = saved != null,
            )
            if (saved?.undo != null) {
                HigButton(
                    "Undo last sync",
                    { work { step = SyncStep.Busy("Undoing…"); sync.undo(); step = SyncStep.Devices } },
                    Modifier.fillMaxWidth(), style = HigButtonStyle.Gray,
                )
            }
        }
        is SyncStep.One -> {
            val device = devices[now.id] ?: return
            OneDevice(
                device,
                rename = { name -> work { sync.rename(now.id, name) } },
                start = { start(now.id) },
                forget = { work { sync.forget(now.id); step = SyncStep.Devices } },
            )
            HigButton("Back", ::back, Modifier.fillMaxWidth(), style = HigButtonStyle.Plain)
        }
        SyncStep.Pair -> {
            Text("Open My devices on both, on the same Wi-Fi.", style = HigType.body)
            HigButton("Show a code", { pair(null) }, Modifier.fillMaxWidth())
            HigButton("Scan the other device", { step = SyncStep.Scan }, Modifier.fillMaxWidth(), style = HigButtonStyle.Tinted)
            HigButton("Back", ::back, Modifier.fillMaxWidth(), style = HigButtonStyle.Plain)
        }
        SyncStep.Scan -> {
            ScanOffer { text -> pair(text) }
            HigButton("Back", ::back, Modifier.fillMaxWidth(), style = HigButtonStyle.Plain)
        }
        is SyncStep.Show -> {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (now.code == null) Text("Preparing…") else OfferQr(now.code)
            }
            Text("Scan this from My devices on the other device.", style = HigType.footnote)
            HigButton("Cancel", ::back, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray)
        }
        is SyncStep.Compare -> {
            Text("Do both devices show this?", style = HigType.body)
            Text(now.code, Modifier.padding(vertical = HigSpacing.x1), style = HigType.title1)
            HigButton("Yes, they match", { now.answer.complete(true) }, Modifier.fillMaxWidth())
            HigButton("No", { now.answer.complete(false) }, Modifier.fillMaxWidth(), destructive = true)
        }
        is SyncStep.Busy -> {
            Text(now.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = HigType.body)
            HigButton("Cancel", ::back, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray)
        }
        is SyncStep.Review -> {
            val first = devices[now.id]?.lastSyncMs == 0L
            ReviewLines(now.review.summary, first)
            HigButton(
                if (now.review.summary.empty) "Done" else "Apply",
                {
                    work {
                        step = SyncStep.Busy("Applying…")
                        val refreshed = sync.accept(now.candidate, now.id, now.review)
                        if (refreshed != null) {
                            message = "Changes updated. Review again."
                            step = now.copy(review = refreshed)
                            return@work
                        }
                        message = if (now.review.summary.empty) "" else "Synced"
                        step = SyncStep.Devices
                    }
                },
                Modifier.fillMaxWidth().testTag("my_devices_apply"),
            )
            if (!now.review.summary.empty) {
                HigButton("Cancel", ::back, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray)
            }
        }
    }
}

@Composable
private fun OneDevice(device: ProfileDevice, rename: (String) -> Unit, start: () -> Unit, forget: () -> Unit) {
    var name by remember(device.name) { mutableStateOf(device.name) }
    var sure by remember { mutableStateOf(false) }
    OutlinedTextField(
        name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true,
    )
    if (name.isNotBlank() && name.trim() != device.name) {
        HigButton("Save name", { rename(name) }, Modifier.fillMaxWidth(), style = HigButtonStyle.Tinted)
    }
    Text(lastSync(device), style = HigType.footnote)
    HigButton("Sync now", start, Modifier.fillMaxWidth().testTag("my_devices_sync"))
    HigButton(
        if (sure) "Tap again to forget" else "Forget", { if (sure) forget() else sure = true },
        Modifier.fillMaxWidth(), style = HigButtonStyle.Gray, destructive = true,
    )
}

private fun lastSync(device: ProfileDevice): String = if (device.lastSyncMs == 0L) "Not synced yet" else
    DateUtils.getRelativeTimeSpanString(
        device.lastSyncMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
    ).toString()

private fun some(count: Int, one: String, many: String) = "$count ${if (count == 1) one else many}"

@Composable
private fun ReviewLines(review: ProfileReview, first: Boolean) {
    if (review.empty) {
        Text("Everything here is up to date.", style = HigType.body)
    } else {
        HigListSection(header = "Changes on this device") {
            if (review.likes > 0) HigListRow("${some(review.likes, "like", "likes")} added")
            if (review.unlikes > 0) HigListRow("${some(review.unlikes, "like", "likes")} removed")
            val rated = review.ratings - review.clearedRatings
            if (rated > 0) HigListRow(some(rated, "rating", "ratings"))
            if (review.clearedRatings > 0) HigListRow("${some(review.clearedRatings, "rating", "ratings")} cleared")
            if (review.removedPins > 0) HigListRow("${some(review.removedPins, "pin", "pins")} removed")
            if (review.removedItems > 0) HigListRow("${some(review.removedItems, "song", "songs")} removed from playlists")
            if (review.newPlaylists.isNotEmpty()) {
                HigListRow("New playlists", subtitle = review.newPlaylists.joinToString())
            }
            if (review.changedPlaylists.isNotEmpty()) {
                HigListRow("Updated playlists", subtitle = review.changedPlaylists.joinToString())
            }
            if (review.removedPlaylists.isNotEmpty()) {
                HigListRow("Removed playlists", subtitle = review.removedPlaylists.joinToString())
            }
            if (review.pins > 0) HigListRow(some(review.pins, "pin", "pins"))
            if (review.settings > 0) HigListRow(some(review.settings, "setting", "settings"))
            if (review.plays > 0) HigListRow("${some(review.plays, "play", "plays")} added")
            else if (review.historyChanged) HigListRow("Listening history updated")
        }
        if (first) Text("Play counts from before this keep the higher number.", style = HigType.footnote)
    }
    if (review.missing > 0) {
        for (title in review.missingTitles.take(10)) Text(title, style = HigType.footnote)
        Text("${some(review.missing, "song isn’t", "songs aren’t")} on this device.", style = HigType.footnote)
    }
}
