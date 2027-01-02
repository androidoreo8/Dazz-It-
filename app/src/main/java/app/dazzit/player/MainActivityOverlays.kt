package app.dazzit.player

import app.dazzit.player.ui.components.FloatingStatusPill
import app.dazzit.player.ui.components.TopStatusPill
import app.dazzit.player.ui.openStreamInYouTube
import app.dazzit.player.ui.undoLyricsRejection
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.ui.hig.HigSimpleAlertDialog
import app.dazzit.player.ui.hig.higPressable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.OutputCastWidditSheet
import app.dazzit.player.ui.components.PaintDropletFlightOverlay
import app.dazzit.player.ui.components.PaintDropletTransitionState
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.dap.DapControls
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.MutableState
import app.dazzit.player.ui.DazzitUiState

@OptIn(ExperimentalSharedTransitionApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun BoxScope.MainActivityOverlays(
    sharedTransitionScope: SharedTransitionScope,
    uiState: DazzitUiState,
    vm: DazzitViewModel,
    notificationVisible: Boolean,
    speakerStatus: String?,
    dapControls: DapControls,
    dapKeys: MutableState<Boolean>,
    isPlayerExpanded: Boolean,
    onSetPlayerExpanded: (Boolean) -> Unit,
    showDapQueue: Boolean,
    onSetShowDapQueue: (Boolean) -> Unit,
    showOutputHubSheet: Boolean,
    onSetShowOutputHubSheet: (Boolean) -> Unit,
    showPreDazzSheet: Boolean,
    onSetShowPreDazzSheet: (Boolean) -> Unit,
    clusterLaunch: app.dazzit.player.ui.components.ClusterLaunch,
    paintDropletState: PaintDropletTransitionState,
    playerArtworkMorphProgress: Float,
    navigateTopLevel: (PrimaryNavTab) -> Unit,
    openSettingsPage: (app.dazzit.player.data.SettingsCategory) -> Unit,
) {
    // Global top floating pill notification:
    // - Preserves last text during exit so it never shrinks into a lone circle while sliding up.
    // - Tapping expands in place and pins the full text with no timeout. Newer statuses wait
    //   underneath; only Dismiss or a collapse tap closes the expanded pill.
    // - Shows a bottom-right action button when the notification reports a problem/issue.
    var lastPillText by remember { mutableStateOf("") }
    val pillPin = vm.statusPillPin.value
    val pillExpanded = pillPin != null
    LaunchedEffect(uiState.transientStatus) {
        val incoming = uiState.transientStatus
        if (!incoming.isNullOrBlank()) {
            lastPillText = incoming
        }
    }
    val displayPillText = app.dazzit.player.ui.components.statusPillText(uiState.transientStatus, pillPin, lastPillText)
    val pillLower = displayPillText.lowercase()
    val isIssuePill = pillLower.contains("fail") ||
        pillLower.contains("error") ||
        pillLower.contains("could not") ||
        pillLower.contains("couldn't") ||
        pillLower.contains("unable") ||
        pillLower.contains("disconnect") ||
        pillLower.contains("missing") ||
        pillLower.contains("denied") ||
        pillLower.contains("blocked") ||
        pillLower.contains("warning") ||
        pillLower.contains("stopped") ||
        pillLower.contains("no usb") ||
        pillLower.contains("unverified") ||
        pillLower.contains("permission")
    val issueAction = pillAction(displayPillText, isIssuePill)
    val rejection = (pillPin?.event ?: uiState.statusEvent)?.takeIf { event ->
        val song = event.rejectedLyrics?.track
        song != null && uiState.statusEvent === event &&
            song.id == uiState.activeTrack?.id && song.uri == uiState.activeTrack.uri
    }
    val undoLyrics: (@Composable () -> Unit)? = if (rejection == null) null else {
        {
            app.dazzit.player.ui.hig.HigButton(
                text = "Undo",
                style = app.dazzit.player.ui.hig.HigButtonStyle.Plain,
                size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                onClick = {
                    if (vm.statusPillPin.value === pillPin) vm.statusPillPin.value = null
                    vm.undoLyricsRejection(rejection)
                },
            )
        }
    }
    TopStatusPill(
        notificationVisible = notificationVisible,
        speakerStatus = speakerStatus,
        onStop = { vm.cast.stop() },
        modifier = Modifier.align(Alignment.TopCenter),
    ) {
        FloatingStatusPill(
            text = displayPillText,
            iconDescription = "Notification",
            issue = isIssuePill,
            expanded = pillExpanded,
            singleLine = true,
            modifier = Modifier
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    stateDescription = if (pillExpanded) "Expanded" else "Collapsed"
                }
                .higPressable(onClick = {
                    vm.statusPillPin.value = if (pillPin != null) null
                    else app.dazzit.player.ui.components.StatusPillPin.expand(uiState.statusEvent)
                })
                .testTag("top_notification_pill"),
            trailing = undoLyrics,
            expandedActions = {
                undoLyrics?.invoke()
                app.dazzit.player.ui.hig.HigButton(
                    text = "Dismiss",
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Plain,
                    size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                    onClick = {
                        if (pillPin != null && vm.statusPillPin.value === pillPin) {
                            vm.statusPillPin.value = null
                            vm.clearTransientStatus(pillPin.event)
                        }
                    },
                )
                // User-initiated official-player fallback for a refused stream.
                // Shown only after a failure offered it; never auto-launches. Once the
                // status moves on, the pinned button stays visible but disabled.
                val offer = pillPin?.offer
                if (offer != null) {
                    Spacer(Modifier.width(6.dp))
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Open in YouTube",
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                        enabled = pillPin?.offerEnabled(uiState.statusEvent) == true,
                        onClick = { vm.openStreamInYouTube(offer) },
                    )
                }
                if (issueAction != null) {
                    Spacer(Modifier.width(6.dp))
                    app.dazzit.player.ui.hig.HigButton(
                        text = issueAction.label,
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                        // Navigates only; the pinned message stays until the user dismisses it.
                        onClick = {
                            val category = issueAction.category
                            if (category != null) openSettingsPage(category)
                            else navigateTopLevel(PrimaryNavTab.SETTINGS)
                        },
                    )
                }
            },
        )
    }
    app.dazzit.player.ui.components.VolumeHudHost()
    app.dazzit.player.dap.DapRadialQuickMenuOverlay(
        navigationMode = dapControls::isNavMode,
        isPlaying = uiState.isPlaying,
        onPlayPause = { vm.togglePlayPause() },
        onToggleLyrics = {
            onSetPlayerExpanded(true)
            vm.toggleLyrics()
        },
        onPrevious = { vm.skipPrevious() },
        onNext = { vm.skipNext() },
        onOrder = { vm.cyclePlaybackMode() },
        onOpenQueue = { onSetShowDapQueue(true) },
        onToggleLike = { vm.tapLikeTrack() },
        onSwitchMode = {
            dapControls.toggleNavMode()
            dapKeys.value = dapControls.isNavMode()
        },
    )
    if (showDapQueue) CompositionLocalProvider(app.dazzit.player.dap.LocalDapMenu provides true) {
        app.dazzit.player.ui.hig.HigSheet(onDismissRequest = { onSetShowDapQueue(false) }) {
            CompositionLocalProvider(
                app.dazzit.player.ui.screens.LocalSortQueueByHarmony provides vm::sortUpNextByAutomixHarmony,
            ) {
                app.dazzit.player.ui.screens.QueueSheet(
                    uiState = uiState,
                    onPlayFromUpNext = { onSetShowDapQueue(false); vm.playFromUpNext(it) },
                    onMoveUpNext = vm::moveUpNext,
                    onRemoveFromUpNext = vm::removeFromUpNext,
                    onClearUpNext = vm::clearUpNext,
                    onToggleAutoContinue = vm::setQueueAutoContinueEnabled,
                    onToggleStopAfterTrack = vm::toggleStopAfterTrack,
                )
            }
        }
    }
    clusterLaunch.flight?.let { source ->
        if (isPlayerExpanded && playerArtworkMorphProgress < 0.999f) {
            app.dazzit.player.ui.components.ClusterFlight(
                source, { paintDropletState.targetBoundsInRoot }, { playerArtworkMorphProgress },
                with(sharedTransitionScope) {
                    Modifier.fillMaxSize().renderInSharedTransitionScopeOverlay(zIndexInOverlay = 15f)
                },
            )
        }
    }
    PaintDropletFlightOverlay(
        state = paintDropletState,
        modifier = with(sharedTransitionScope) {
            Modifier
                .fillMaxSize()
                .renderInSharedTransitionScopeOverlay(
                    zIndexInOverlay = 14f,
                    renderInOverlay = {
                        paintDropletState.isDropletRevealRunning() &&
                            paintDropletState.progress < 0.62f
                    },
                )
        },
    )
    val requests = vm.roster.requests.collectAsState()
    val pcRequest = vm.pcApproval.collectAsState()
    val guest = requests.value.firstOrNull()
    val peer = pcRequest.value
    if (guest != null) {
        HigSimpleAlertDialog(
            title = "Join Widdit?",
            message = guest.name,
            confirmLabel = "Dazzit!",
            dismissLabel = "Noddit",
            onConfirm = { vm.roster.decide(guest.id, true) },
            onDismissRequest = { vm.roster.decide(guest.id, false) },
        )
    } else if (peer != null) {
        HigSimpleAlertDialog(
            title = "Allow computer?",
            message = "${peer.name}\n${peer.address}",
            confirmLabel = "Allow",
            dismissLabel = "Deny",
            onConfirm = { vm.decidePcApproval(peer.id, true) },
            onDismissRequest = { vm.decidePcApproval(peer.id, false) },
        )
    }
    if (showOutputHubSheet) {
        val widditState by vm.widditController.state.collectAsStateWithLifecycle()
        OutputCastWidditSheet(
    offlineActive = uiState.offlineRoom != null,
    streamBusy = uiState.offlineRoom == null && (uiState.dacItStatus != null ||
        uiState.sendingTrack != null || uiState.receiverSnapshot.listening || uiState.reconnectStatus != null),
    stopStream = vm::leaveStreamForWiddit,
    offlineContent = { app.dazzit.player.ui.components.OfflinePanel(uiState, vm) },
    speakerContent = { app.dazzit.player.ui.components.CastSpeakerSection(vm, autoSearch = true) },
            outputStatus = uiState.outputStatus,
            currentTrack = uiState.activeTrack,
            widditState = widditState,
            onDismiss = { onSetShowOutputHubSheet(false) },
            onSelectTransport = vm.widditController::selectTransport,
            onSetCustomServerUrl = vm.widditController::setCustomServerUrl,
            onStartWidditHost = vm.widditController::startHostRoom,
            onJoinWidditRoom = vm.widditController::joinRoom,
            onCancelPendingJoin = vm.widditController::cancelPendingJoin,
            onApproveJoinRequest = vm.widditController::approveJoinRequest,
            onDeclineJoinRequest = vm.widditController::declineJoinRequest,
            onToggleGuestControl = vm.widditController::setAllowGuestControl,
            onAddCurrentTrackToWidditQueue = {
                uiState.activeTrack?.let { vm.widditController.addTrackToSharedQueue(it) }
            },
            onPlayWidditQueueItem = vm.widditController::playFromSharedQueue,
            onRemoveWidditQueueItem = vm.widditController::removeFromSharedQueue,
            onLeaveOrEndWiddit = vm.widditController::leaveOrEndRoom,
            onBeforeWidditSignOut = vm.widditController::cleanupBeforeSignOut,
            onSelectedOutputDevice = { endpoint ->
                vm.setTransientStatus("Output: ${endpoint.name}")
                vm.scanOutputs()
            },
            widditDisplayName = uiState.settings.widditDisplayName,
            onSaveWidditDisplayName = vm::setWidditDisplayName,
        )
    }
    if (showPreDazzSheet) {
        app.dazzit.player.ui.components.PreDazzSheet(
            localTracks = uiState.queue,
            readMain = vm::preDazzMain,
            mainOutputsIdle = {
                val live = vm.uiState.value
                live.playbackState == app.dazzit.player.core.PlaybackState.Stopped && !live.isPlaying &&
                    app.dazzit.player.ui.components.dualMainIdle(
                        vm.directUsbId(), vm.localEngine.playbackThread?.isAlive == true, vm.androidMainPorts(),
                    )
            },
            mainStopped = uiState.playbackState == app.dazzit.player.core.PlaybackState.Stopped && !uiState.isPlaying,
            onPlayNext = vm::playNext,
            onAddToQueue = vm::enqueueTrack,
            onDismiss = { onSetShowPreDazzSheet(false) },
        )
    }
}
