package app.dazzit.player

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.openStreamInYouTube
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.ui.hig.HigSimpleAlertDialog
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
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
import app.dazzit.player.ui.theme.DazzitMotionConfig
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
    motion: DazzitMotionConfig,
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
) {
    // Global top floating pill notification:
    // - Preserves last text during exit so it never shrinks into a lone circle while sliding up.
    // - Tapping expands in place and pins the full text with no timeout. Newer statuses wait
    //   underneath; only Dismiss or a collapse tap closes the expanded pill.
    // - Shows a bottom-right action button when the notification reports a problem/issue.
    var lastPillText by remember { mutableStateOf("") }
    var pillPin by app.dazzit.player.ui.components.statusPillPinState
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
    val issueActionLabel = when {
        pillLower.contains("usb") || pillLower.contains("dac") || pillLower.contains("output") || pillLower.contains("audio") || pillLower.contains("dsd") -> "Audio Settings"
        pillLower.contains("login") || pillLower.contains("sign in") || pillLower.contains("token") || pillLower.contains("spotify") || pillLower.contains("qobuz") || pillLower.contains("tidal") -> "Sources"
        isIssuePill -> "Settings"
        else -> null
    }
    val animatePill = motion.enabled && !uiState.settings.deepPerformanceMode
    AnimatedVisibility(
        visible = app.dazzit.player.ui.components.statusPillVisible(uiState.transientStatus, pillPin),
        enter = if (!animatePill) {
            EnterTransition.None
        } else {
            slideInVertically(motion.smoothSpringSpec()) { -it / 2 } +
                scaleIn(initialScale = 0.97f, animationSpec = motion.smoothSpringSpec()) +
                fadeIn(motion.smoothSpringSpec())
        },
        exit = if (!animatePill) {
            ExitTransition.None
        } else {
            slideOutVertically(motion.smoothSpringSpec()) { -it / 2 } +
                scaleOut(targetScale = 0.97f, animationSpec = motion.smoothSpringSpec()) +
                fadeOut(motion.smoothSpringSpec())
        },
        modifier = Modifier
            .align(Alignment.TopCenter)
            .statusBarsPadding()
            .padding(top = 12.dp, start = 20.dp, end = 20.dp),
    ) {
        val pillShape = RoundedCornerShape(HigSpacing.minTouch / 2)
        Surface(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .then(if (animatePill) Modifier.animateContentSize(animationSpec = motion.smoothSpringSpec(), alignment = Alignment.TopCenter) else Modifier)
                .clip(pillShape)
                .border(
                    width = higHairline(),
                    color = if (isIssuePill) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                    },
                    shape = pillShape,
                )
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    stateDescription = if (pillExpanded) "Expanded" else "Collapsed"
                }
                .higPressable(onClick = {
                    pillPin = if (pillPin != null) null
                    else app.dazzit.player.ui.components.StatusPillPin.expand(uiState.transientStatus, uiState.currentYouTubeOffer)
                })
                .testTag("top_notification_pill"),
            shape = pillShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.94f),
            shadowElevation = 6.dp,
        ) {
            if (pillExpanded) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (isIssuePill) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary,
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsActive,
                                contentDescription = "Notification",
                                tint = if (isIssuePill) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = displayPillText,
                            style = HigType.body,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        app.dazzit.player.ui.hig.HigButton(
                            text = "Dismiss",
                            style = app.dazzit.player.ui.hig.HigButtonStyle.Plain,
                            size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                            onClick = {
                                val pin = pillPin
                                pillPin = null
                                if (pin == null || pin.dismissClearsStatus(uiState.transientStatus)) vm.clearTransientStatus()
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
                                enabled = pillPin?.offerEnabled(uiState.currentYouTubeOffer) == true,
                                onClick = { vm.openStreamInYouTube(offer) },
                            )
                        }
                        if (issueActionLabel != null) {
                            Spacer(Modifier.width(6.dp))
                            app.dazzit.player.ui.hig.HigButton(
                                text = issueActionLabel,
                                style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                                size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                                // Navigates only; the pinned message stays until the user dismisses it.
                                onClick = { navigateTopLevel(PrimaryNavTab.SETTINGS) },
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .heightIn(min = HigSpacing.minTouch)
                        .padding(horizontal = HigSpacing.x1, vertical = HigSpacing.half),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (isIssuePill) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary,
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsActive,
                            contentDescription = "Notification",
                            tint = if (isIssuePill) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = displayPillText,
                        style = HigType.footnote,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
            }
        }
    }
    // The status message uses the same spot, so the banner steps aside for it (pinned included).
    if (!app.dazzit.player.ui.components.statusPillVisible(uiState.transientStatus, pillPin)) app.dazzit.player.ui.components.CastBanner(
        vm = vm,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    )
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
        onToggleLike = { vm.toggleLikeTrack() },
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
    requests.value.firstOrNull()?.let { guest ->
        HigSimpleAlertDialog(
            title = "Join Widdit?",
            message = guest.name,
            confirmLabel = "Dazzit!",
            dismissLabel = "Noddit",
            onConfirm = { vm.roster.decide(guest.id, true) },
            onDismissRequest = { vm.roster.decide(guest.id, false) },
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
