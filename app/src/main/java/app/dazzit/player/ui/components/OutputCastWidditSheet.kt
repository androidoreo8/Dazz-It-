package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.hig.higHairline
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SpeakerGroup
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import app.dazzit.player.ui.hig.HigSpacing
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.hardware.AudioOutputController
import app.dazzit.player.hardware.AudioOutputEndpoint
import app.dazzit.player.hardware.CastRouteInfo
import app.dazzit.player.hardware.DapDirectOutput
import app.dazzit.player.hardware.OutputEndpointKind
import app.dazzit.player.hardware.WiredRouteMatchState
import app.dazzit.player.hardware.WiredRouteTruth
import app.dazzit.player.integrations.widdit.WidditJoinRequest
import app.dazzit.player.integrations.widdit.WidditProtocol
import app.dazzit.player.integrations.widdit.WidditQueueItem
import app.dazzit.player.integrations.widdit.WidditRoomRole
import app.dazzit.player.integrations.widdit.WidditSessionUiState
import app.dazzit.player.integrations.widdit.WidditSyncTransport
import app.dazzit.player.integrations.widdit.attemptWidditAutoSignIn
import app.dazzit.player.integrations.widdit.onWidditGoogleSignInClicked
import app.dazzit.player.integrations.widdit.signOutWiddit
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.rememberPopupCardSurface
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlin.math.roundToInt

enum class OutputHubTab(val title: String) {
    OUTPUT("Audio Output"),
    CAST("Cast"),
    WIDDIT("Widdit"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutputCastWidditSheet(
    outputStatus: OutputStatus,
    currentTrack: LibraryTrack?,
    widditState: WidditSessionUiState,
    onDismiss: () -> Unit,
    onSelectTransport: (WidditSyncTransport) -> Unit,
    onSetCustomServerUrl: (String) -> Unit,
    onStartWidditHost: () -> Unit,
    onJoinWidditRoom: (String) -> Unit,
    onCancelPendingJoin: () -> Unit,
    onApproveJoinRequest: (WidditJoinRequest) -> Unit,
    onDeclineJoinRequest: (WidditJoinRequest) -> Unit,
    onToggleGuestControl: (Boolean) -> Unit,
    onAddCurrentTrackToWidditQueue: () -> Unit,
    onPlayWidditQueueItem: (WidditQueueItem) -> Unit,
    onRemoveWidditQueueItem: (Int) -> Unit,
    onLeaveOrEndWiddit: () -> Unit,
    onBeforeWidditSignOut: suspend () -> Unit,
    offlineActive: Boolean = false,
    streamBusy: Boolean = false,
    stopStream: () -> Unit = {},
    offlineContent: @Composable () -> Unit = {},
    speakerContent: @Composable () -> Unit = {},
    onSelectedOutputDevice: (AudioOutputEndpoint) -> Unit = {},
    widditDisplayName: String = "",
    onSaveWidditDisplayName: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val controller = remember(context) { AudioOutputController(context) }

    var selectedTab by remember { mutableStateOf(OutputHubTab.OUTPUT) }
    var confirmSwitch by remember { mutableStateOf(false) }
    if (confirmSwitch) app.dazzit.player.ui.hig.HigSimpleAlertDialog(
        title = "Stop DAC It! to use Widdit?",
        message = "Switching to Widdit stops the active DAC It! stream.",
        confirmLabel = "Stop stream",
        dismissLabel = "Keep streaming",
        onConfirm = {
            confirmSwitch = false
            if (streamBusy) stopStream()
            selectedTab = OutputHubTab.WIDDIT
        },
        onDismissRequest = { confirmSwitch = false },
    )
    var offline by remember(offlineActive) { mutableStateOf(offlineActive) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var selectedEndpointId by remember { mutableStateOf<Int?>(null) }
    var endpoints by remember { mutableStateOf<List<AudioOutputEndpoint>>(emptyList()) }
    var castRoutes by remember { mutableStateOf<List<CastRouteInfo>>(emptyList()) }
    var wiredRouteTruth by remember { mutableStateOf<WiredRouteTruth?>(null) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refreshNonce, selectedEndpointId) {
        endpoints = controller.listOutputEndpoints(selectedEndpointId)
        castRoutes = controller.listCastRoutes()
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        wiredRouteTruth = am?.let { DapDirectOutput.inspectWiredRouteTruth(context, it) }
    }

    app.dazzit.player.ui.hig.HigSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("output_cast_widdit_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Output & Widdit",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (widditState.active) {
                            "Widdit Live · Room ${widditState.room?.roomCode} (${widditState.room?.memberUids?.size ?: 1}/${WidditProtocol.MAX_MEMBERS})"
                        } else {
                            "Switch outputs, cast or open Widdit"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = { refreshNonce++ },
                    modifier = Modifier.testTag("output_hub_refresh_button"),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh outputs and cast routes")
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("output_hub_close_button"),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close output hub")
                }
            }

            // 3-Tab Switcher
            val tinyOutputHub = LocalDazzitAdaptive.current.isTinyScreen
            val (tabStripBg, tabStripBorder) = rememberPopupCardSurface(
                fallback = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            val tabStripShape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .clip(tabStripShape)
                    .background(tabStripBg)
                    .then(
                        if (tabStripBorder != null) Modifier.border(higHairline(), tabStripBorder, tabStripShape)
                        else Modifier,
                    )
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutputHubTab.entries.forEach { tab ->
                    val active = selectedTab == tab
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(11.dp))
                            .selectable(selected = active, role = Role.Tab) {
                                if (tab == OutputHubTab.WIDDIT && streamBusy) confirmSwitch = true else selectedTab = tab
                            }
                            .heightIn(min = HigSpacing.minTouch)
                            .testTag("output_hub_tab_${tab.name.lowercase()}"),
                        color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (tinyOutputHub) 4.dp else 8.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (tinyOutputHub && tab == OutputHubTab.OUTPUT) "Output" else tab.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (tab == OutputHubTab.WIDDIT && widditState.active) {
                                Spacer(Modifier.width(5.dp))
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF34D399)),
                                )
                            }
                        }
                    }
                }
            }

            feedbackBanner?.let { msg ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            when (selectedTab) {
                OutputHubTab.OUTPUT -> {
                    AudioOutputSection(
                        outputStatus = outputStatus,
                        endpoints = endpoints,
                        wiredRouteTruth = wiredRouteTruth,
                        onSelectEndpoint = { ep ->
                            val ok = controller.selectOutputEndpoint(ep.id)
                            if (ok) {
                                selectedEndpointId = ep.id
                                onSelectedOutputDevice(ep)
                            }
                            feedbackBanner = if (ok) {
                                "Requested ${ep.name}"
                            } else {
                                "Try the system output switcher."
                            }
                            refreshNonce++
                        },
                        onOpenSystemSwitcher = {
                            if (!controller.openSystemOutputSwitcher()) {
                                feedbackBanner = "System Output Switcher unavailable on this device"
                            }
                        },
                    )
                }

                OutputHubTab.CAST -> {
                    speakerContent()
                    CastRoutesSection(
                        routes = castRoutes,
                        onSelectRoute = { route ->
                            val ok = controller.selectCastRoute(route.id)
                            feedbackBanner = if (ok) {
                                "Casting audio to ${route.name}"
                            } else {
                                "Opening system Cast settings for ${route.name}"
                            }
                            if (!ok) controller.openSystemCastSettings()
                            refreshNonce++
                        },
                        onDisconnectCast = {
                            controller.disconnectCastToPhone()
                            feedbackBanner = "Returned audio output to this device"
                            refreshNonce++
                        },
                        onVolumeChange = { route, vol ->
                            controller.setCastRouteVolume(route.id, vol)
                        },
                        onOpenSystemCast = {
                            controller.openSystemCastSettings()
                        },
                    )
                }

                OutputHubTab.WIDDIT -> {
                    var draftName by remember(widditDisplayName) { mutableStateOf(widditDisplayName) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        androidx.compose.material3.OutlinedTextField(
                            value = draftName,
                            onValueChange = { draftName = it.take(32) },
                            label = { Text("Widdit username") },
                            placeholder = { Text("Display name") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("widdit_username_input"),
                        )
                        androidx.compose.material3.Button(
                            onClick = {
                                val clean = draftName.trim().take(32)
                                onSaveWidditDisplayName(clean)
                                feedbackBanner = if (clean.isNotEmpty()) "Widdit name set to $clean" else "Cleared Widdit name"
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("widdit_username_save_button"),
                        ) {
                            Text("Save")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.FilterChip(!offline, { offline = false }, { Text("Online") })
                        androidx.compose.material3.FilterChip(offline, { offline = true }, { Text("Offline") })
                    }
                    if (offline) offlineContent() else WidditSection(
                        currentTrack = currentTrack,
                        state = widditState,
                        onSelectTransport = onSelectTransport,
                        onSetCustomServerUrl = onSetCustomServerUrl,
                        onStartHost = onStartWidditHost,
                        onJoinRoom = onJoinWidditRoom,
                        onCancelPendingJoin = onCancelPendingJoin,
                        onApproveRequest = onApproveJoinRequest,
                        onDeclineRequest = onDeclineJoinRequest,
                        onToggleGuestControl = onToggleGuestControl,
                        onAddCurrentTrack = onAddCurrentTrackToWidditQueue,
                        onPlayQueueItem = onPlayWidditQueueItem,
                        onRemoveQueueItem = onRemoveWidditQueueItem,
                        onLeaveOrEnd = onLeaveOrEndWiddit,
                        onBeforeSignOut = onBeforeWidditSignOut,
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioOutputSection(
    outputStatus: OutputStatus,
    endpoints: List<AudioOutputEndpoint>,
    onSelectEndpoint: (AudioOutputEndpoint) -> Unit,
    onOpenSystemSwitcher: () -> Unit,
    wiredRouteTruth: WiredRouteTruth? = null,
) {
    val context = LocalContext.current
    val deepPerf = LocalDeepPerformanceMode.current
    val resolvedTruth = wiredRouteTruth ?: remember(context, endpoints) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        am?.let { DapDirectOutput.inspectWiredRouteTruth(context, it) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Active Rust Fidelity Readout
        val (activePathBg, activePathBorder) = rememberPopupCardSurface(
            fallback = MaterialTheme.colorScheme.surfaceContainerLow,
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = activePathBg,
            border = activePathBorder?.let { BorderStroke(0.75.dp, it) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Active Audio Path",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = when (outputStatus) {
                            OutputStatus.BIT_PERFECT -> "Bit-Perfect"
                            OutputStatus.PROCESSING -> "Processing"
                            OutputStatus.LOSSY -> "Lossy"
                            OutputStatus.IDLE -> "Idle"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                FidelityStatusPill(status = outputStatus)
            }
        }

        if (resolvedTruth != null) {
            val (badgeLabel, badgeTint) = when (resolvedTruth.matchState) {
                WiredRouteMatchState.MATCHED -> "Matched" to Color(0xFF34D399)
                WiredRouteMatchState.MISMATCH -> "Mismatch" to MaterialTheme.colorScheme.error
                WiredRouteMatchState.SINGLE_LOGICAL_PORT -> "1 Logical Port" to Color(0xFFFBBF24)
                WiredRouteMatchState.NO_WIRED_PORT -> "No Wired Port" to MaterialTheme.colorScheme.onSurfaceVariant
                WiredRouteMatchState.SPEAKER_OVERRIDE -> "Speaker" to MaterialTheme.colorScheme.primary
                WiredRouteMatchState.SYSTEM_AUTO -> "Auto" to MaterialTheme.colorScheme.onSurfaceVariant
            }
            val (truthCardBg, _) = rememberPopupCardSurface(
                fallback = MaterialTheme.colorScheme.surfaceContainerLow,
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = truthCardBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (deepPerf) Modifier else Modifier.border(
                            width = 1.dp,
                            color = badgeTint.copy(alpha = 0.28f),
                            shape = RoundedCornerShape(14.dp),
                        ),
                    )
                    .testTag("wired_route_truth_card"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Wired Route Truth",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (deepPerf) MaterialTheme.colorScheme.surfaceContainerHigh
                            else badgeTint.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = badgeTint,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Requested",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(68.dp),
                        )
                        Text(
                            text = resolvedTruth.requestedLabel,
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Actual",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(68.dp),
                        )
                        Text(
                            text = resolvedTruth.actualLabel,
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = resolvedTruth.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (resolvedTruth.hasFirmwareAmbiguity) badgeTint
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("wired_route_truth_note"),
                    )
                }
            }
        }

        if (endpoints.isEmpty()) {
            val (emptyCardBg, emptyCardBorder) = rememberPopupCardSurface(
                fallback = MaterialTheme.colorScheme.surfaceContainerLow,
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = emptyCardBg,
                border = emptyCardBorder?.let { BorderStroke(0.75.dp, it) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "No external audio outputs detected yet. Connect a USB DAC, Bluetooth device, or wired headphones.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            endpoints.forEach { ep ->
                val icon = when (ep.kind) {
                    OutputEndpointKind.USB_DAC -> Icons.Filled.Usb
                    OutputEndpointKind.BLUETOOTH -> Icons.Filled.BluetoothAudio
                    OutputEndpointKind.WIRED -> Icons.Filled.Headphones
                    OutputEndpointKind.SPEAKER -> Icons.Filled.Speaker
                    OutputEndpointKind.CAST -> Icons.Filled.Cast
                    OutputEndpointKind.OTHER -> Icons.Outlined.SpeakerGroup
                }
                val ratesSummary = ep.sampleRatesHz
                    .takeIf { it.isNotEmpty() }
                    ?.let { list ->
                        val maxKhz = list.max() / 1000.0
                        String.format("%.1f kHz max", maxKhz)
                    } ?: ep.kind.label

                val fallbackEpBg = if (ep.isActive) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                }
                val (epBg, epBorder) = rememberPopupCardSurface(
                    selected = ep.isActive,
                    fallback = fallbackEpBg,
                )
                val fallbackEpBorder = if (ep.isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = epBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            width = if (ep.isActive) 1.dp else if (epBorder != null) 0.75.dp else 1.dp,
                            color = if (ep.isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else (epBorder ?: fallbackEpBorder),
                            shape = RoundedCornerShape(14.dp),
                        )
                        .selectable(selected = ep.isActive, role = Role.RadioButton) { onSelectEndpoint(ep) }
                        .testTag("output_endpoint_${ep.id}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = ep.kind.label,
                            tint = if (ep.isActive) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ep.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (ep.isActive) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${ep.kind.label} · $ratesSummary",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (ep.isActive) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Active output",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        FilledTonalButton(
            onClick = onOpenSystemSwitcher,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("output_open_system_switcher_button"),
        ) {
            Icon(Icons.Outlined.SpeakerGroup, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Open Android Media Output Switcher")
        }
    }
}

@Composable
private fun CastRoutesSection(
    routes: List<CastRouteInfo>,
    onSelectRoute: (CastRouteInfo) -> Unit,
    onDisconnectCast: () -> Unit,
    onVolumeChange: (CastRouteInfo, Int) -> Unit,
    onOpenSystemCast: () -> Unit,
) {
    val activeWireless = routes.firstOrNull { it.isSelected && !it.isSystemRoute }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (activeWireless != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Casting Active", style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = activeWireless.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        OutlinedButton(
                            onClick = onDisconnectCast,
                            modifier = Modifier.testTag("cast_disconnect_button"),
                        ) {
                            Text("Disconnect")
                        }
                    }
                    HigSlider(
                        value = activeWireless.volume.toFloat(),
                        onValueChange = { onVolumeChange(activeWireless, it.roundToInt()) },
                        valueRange = 0f..activeWireless.maxVolume.toFloat().coerceAtLeast(1f),
                        modifier = Modifier.testTag("cast_volume_slider"),
                    )
                }
            }
        }

        if (routes.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Looking for speakers and TVs on Wi-Fi. If yours is missing, open Cast settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            routes.forEach { route ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (route.isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .selectable(selected = route.isSelected, role = Role.RadioButton) { onSelectRoute(route) }
                        .testTag("cast_route_${route.id}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Cast,
                            contentDescription = "Cast receiver",
                            tint = if (route.isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = route.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (route.isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                            Text(
                                text = route.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (route.isSelected) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Connected route",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        FilledTonalButton(
            onClick = onOpenSystemCast,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cast_open_system_settings_button"),
        ) {
            Icon(Icons.Filled.Cast, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Open Cast settings")
        }
    }
}

@Composable
private fun WidditSection(
    currentTrack: LibraryTrack?,
    state: WidditSessionUiState,
    onSelectTransport: (WidditSyncTransport) -> Unit,
    onSetCustomServerUrl: (String) -> Unit,
    onStartHost: () -> Unit,
    onJoinRoom: (String) -> Unit,
    onCancelPendingJoin: () -> Unit,
    onApproveRequest: (WidditJoinRequest) -> Unit,
    onDeclineRequest: (WidditJoinRequest) -> Unit,
    onToggleGuestControl: (Boolean) -> Unit,
    onAddCurrentTrack: () -> Unit,
    onPlayQueueItem: (WidditQueueItem) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onLeaveOrEnd: () -> Unit,
    onBeforeSignOut: suspend () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var currentUser by remember {
        mutableStateOf(runCatching { Firebase.auth.currentUser }.getOrNull())
    }
    var authLoading by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val auth = runCatching { Firebase.auth }.getOrNull()
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth?.addAuthStateListener(listener)
        onDispose { auth?.removeAuthStateListener(listener) }
    }

    LaunchedEffect(state.transport) {
        if (state.transport == WidditSyncTransport.FIRESTORE_CLOUD && currentUser == null) {
            attemptWidditAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = { currentUser = runCatching { Firebase.auth.currentUser }.getOrNull() },
                onUnauthenticated = {},
                scope = scope,
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Transport Selector: Cloud Sync (Firestore) vs Custom WebSocket Server
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WidditSyncTransport.entries.forEach { mode ->
                val selected = state.transport == mode
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .selectable(selected = selected, role = Role.RadioButton) { onSelectTransport(mode) }
                        .heightIn(min = HigSpacing.minTouch)
                        .testTag("widdit_transport_${mode.name.lowercase()}"),
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
        }

        if (state.transport == WidditSyncTransport.CUSTOM_WEBSOCKET) {
            OutlinedTextField(
                value = state.customServerUrl,
                onValueChange = onSetCustomServerUrl,
                label = { Text("Custom Widdit WebSocket URL") },
                placeholder = { Text("wss://party.example.com/ws") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("widdit_custom_server_input"),
            )
        }

        // Gate Cloud Sync strictly behind Google Sign-In
        if (state.transport == WidditSyncTransport.FIRESTORE_CLOUD && currentUser == null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("widdit_auth_gate_card"),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Groups,
                        contentDescription = "Widdit",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = "Widdit",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Sign in with Google to host or join cloud-synced Widdit rooms with 6-character codes, host join approval, and a separate shared party queue.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    authError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Button(
                        onClick = {
                            authLoading = true
                            authError = null
                            onWidditGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = {
                                    authLoading = false
                                    currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
                                },
                                onAuthError = { msg ->
                                    authLoading = false
                                    authError = msg
                                },
                                scope = scope,
                                onAuthCancelled = { authLoading = false },
                            )
                        },
                        enabled = !authLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("widdit_google_sign_in_button"),
                    ) {
                        if (authLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text("Sign in with Google")
                        }
                    }
                }
            }
            return@Column
        }

        val sessionKey = if (state.transport == WidditSyncTransport.FIRESTORE_CLOUD) {
            currentUser?.uid ?: "unauth"
        } else {
            "custom_ws"
        }

        key(sessionKey) {
            if (state.transport == WidditSyncTransport.FIRESTORE_CLOUD && currentUser != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Signed in as ${currentUser?.displayName ?: currentUser?.email ?: "Listener"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            signOutWiddit(
                                credentialManager = credentialManager,
                                scope = scope,
                                onBeforeSignOut = onBeforeSignOut,
                                onSignOutComplete = { currentUser = null },
                            )
                        },
                        modifier = Modifier.testTag("widdit_sign_out_button"),
                    ) {
                        Icon(Icons.Outlined.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sign out")
                    }
                }
            }

            state.errorMessage?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            state.statusMessage?.let { status ->
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            when {
                state.active && state.room != null -> {
                    ActiveWidditRoomCard(
                        currentTrack = currentTrack,
                        state = state,
                        onApproveRequest = onApproveRequest,
                        onDeclineRequest = onDeclineRequest,
                        onToggleGuestControl = onToggleGuestControl,
                        onAddCurrentTrack = onAddCurrentTrack,
                        onPlayQueueItem = onPlayQueueItem,
                        onRemoveQueueItem = onRemoveQueueItem,
                        onLeaveOrEnd = onLeaveOrEnd,
                    )
                }

                state.pendingRoomCode != null -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("widdit_pending_approval_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            Text(
                                text = "Waiting for ${state.pendingHostName ?: "Host"} to approve...",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Room ${state.pendingRoomCode} · Your personal queue stays safe until you join.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = onCancelPendingJoin,
                                modifier = Modifier.testTag("widdit_cancel_join_button"),
                            ) {
                                Text("Cancel Request")
                            }
                        }
                    }
                }

                else -> {
                    WidditIdleLobbyCard(
                        busy = state.busy,
                        onStartHost = onStartHost,
                        onJoinRoom = onJoinRoom,
                    )
                }
            }
        }
    }
}

@Composable
private fun WidditIdleLobbyCard(
    busy: Boolean,
    onStartHost: () -> Unit,
    onJoinRoom: (String) -> Unit,
) {
    var roomCodeInput by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Start a Widdit Party",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Create a private room with a 6-character code, approve friends who request to join (up to ${WidditProtocol.MAX_MEMBERS}), and sync playback with a separate shared queue.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onStartHost,
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("widdit_start_party_button"),
                ) {
                    Icon(Icons.Filled.Groups, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (busy) "Starting..." else "Start Widdit Party")
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Join a Friend's Room",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = roomCodeInput,
                        onValueChange = { roomCodeInput = WidditProtocol.normalizeRoomCode(it) },
                        label = { Text("6-Char Code") },
                        placeholder = { Text("DZ42AB") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("widdit_room_code_input"),
                    )
                    FilledTonalButton(
                        onClick = { onJoinRoom(roomCodeInput) },
                        enabled = !busy && WidditProtocol.isValidRoomCode(roomCodeInput),
                        modifier = Modifier.testTag("widdit_join_room_button"),
                    ) {
                        Text("Join")
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveWidditRoomCard(
    currentTrack: LibraryTrack?,
    state: WidditSessionUiState,
    onApproveRequest: (WidditJoinRequest) -> Unit,
    onDeclineRequest: (WidditJoinRequest) -> Unit,
    onToggleGuestControl: (Boolean) -> Unit,
    onAddCurrentTrack: () -> Unit,
    onPlayQueueItem: (WidditQueueItem) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onLeaveOrEnd: () -> Unit,
) {
    val room = state.room ?: return
    val isHost = state.role == WidditRoomRole.HOST
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val sharedQueue = remember(room.sharedQueue) { room.typedSharedQueue() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Large Room Code Banner
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("widdit_active_room_banner"),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = if (isHost) "HOSTING WIDDIT ROOM" else "JOINED WIDDIT ROOM",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = room.roomCode,
                            style = MonoMdStyle.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp),
                            modifier = Modifier.testTag("widdit_room_code_display"),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = { clipboard.setText(AnnotatedString(room.roomCode)) },
                            modifier = Modifier.testTag("widdit_copy_code_button"),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy Widdit room code")
                        }
                        IconButton(
                            onClick = {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(
                                        Intent.EXTRA_TEXT,
                                        "Join my Dazzit Widdit listening party! Room code: ${room.roomCode}",
                                    )
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(share, "Share Widdit Room"))
                                }
                            },
                            modifier = Modifier.testTag("widdit_share_code_button"),
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = "Share Widdit room code")
                        }
                    }
                }

                // Connected listeners
                Text(
                    text = "Listeners (${room.memberUids.size}/${WidditProtocol.MAX_MEMBERS}): " +
                        room.memberUids.joinToString(", ") { uid ->
                            val label = room.memberNames[uid] ?: "Listener"
                            if (uid == room.hostUid) "$label (Host)" else label
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (state.personalQueuePreservedCount > 0) {
                    Text(
                        text = "Your personal queue (${state.personalQueuePreservedCount} tracks) is preserved and will restore when you leave.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Host Controls: Guest Control Permission + Incoming Join Approvals
        if (isHost) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Allow Guest Controls", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = "Let approved friends play/pause, seek, and edit the shared queue",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    app.dazzit.player.ui.hig.HigSwitch(
                        checked = room.allowGuestControl,
                        onCheckedChange = onToggleGuestControl,
                        modifier = Modifier.testTag("widdit_guest_control_switch"),
                    )
                }
            }

            if (state.incomingRequests.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("widdit_join_requests_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Join Requests (${state.incomingRequests.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        state.incomingRequests.forEach { req ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = req.requesterName.ifBlank { "Listener" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = { onDeclineRequest(req) },
                                        modifier = Modifier.testTag("widdit_decline_${req.requesterUid}"),
                                    ) {
                                        Text("Decline")
                                    }
                                    Button(
                                        onClick = { onApproveRequest(req) },
                                        modifier = Modifier.testTag("widdit_allow_${req.requesterUid}"),
                                    ) {
                                        Text("Allow")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Separate Shared Widdit Queue
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("widdit_shared_queue_card"),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.QueueMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Shared Widdit Queue (${sharedQueue.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (currentTrack != null && (isHost || room.allowGuestControl)) {
                        TextButton(
                            onClick = onAddCurrentTrack,
                            modifier = Modifier.testTag("widdit_add_current_to_queue_button"),
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Current")
                        }
                    }
                }

                if (sharedQueue.isEmpty()) {
                    Text(
                        text = "No tracks in the shared party queue yet. Add the current track or pick any track to queue for everyone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    sharedQueue.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = isHost || room.allowGuestControl) {
                                    onPlayQueueItem(item)
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title.ifBlank { "Untitled Track" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = buildString {
                                        append(item.artist.ifBlank { "Unknown Artist" })
                                        if (item.addedByName.isNotBlank()) {
                                            append(" · added by ${item.addedByName}")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isHost || room.allowGuestControl) {
                                IconButton(
                                    onClick = { onRemoveQueueItem(idx) },
                                    modifier = Modifier.testTag("widdit_remove_queue_$idx"),
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove from shared queue")
                                }
                            }
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onLeaveOrEnd,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("widdit_leave_or_end_button"),
        ) {
            Text(if (isHost) "End Widdit Party & Restore Queue" else "Leave Widdit Room & Restore Queue")
        }
    }
}
