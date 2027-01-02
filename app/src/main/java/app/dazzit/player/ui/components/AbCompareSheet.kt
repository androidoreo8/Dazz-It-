package app.dazzit.player.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.AbAutoSwitchInterval
import app.dazzit.player.core.AbCompareCandidate
import app.dazzit.player.core.AbCompareState
import app.dazzit.player.core.AbDifficulty
import app.dazzit.player.core.AbRouteTarget
import app.dazzit.player.core.AbSlot
import app.dazzit.player.core.AbTestLength
import app.dazzit.player.core.DualDacMode
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigArmAndConfirmButton
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigSwitch
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MonoSmStyle

/**
 * HIG-styled A/B Comparison sheet launched from the `A/B` swipebar action.
 * Uses continuous squircle corners, obsidian grouped surfaces, 1px hairline separators,
 * spring press feedback, and full Blind A/B masking across Format, Dual-DAC, and Route modes.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AbCompareSheet(
    visible: Boolean,
    state: AbCompareState,
    candidates: List<AbCompareCandidate>,
    onDismiss: () -> Unit,
    onToggleActive: (Boolean) -> Unit = {},
    onToggleSlot: () -> Unit,
    onToggleBlindMode: (Boolean) -> Unit,
    onToggleLoudnessMatch: (Boolean) -> Unit,
    onToggleBypassAllEq: (Boolean) -> Unit = {},
    onSelectAutoSwitch: (AbAutoSwitchInterval) -> Unit = {},
    onSelectTestLength: (AbTestLength) -> Unit = {},
    onSelectDifficulty: (AbDifficulty) -> Unit = {},
    onResetBlindScore: () -> Unit = {},
    onSelectDualDacMode: (DualDacMode) -> Unit,
    onSelectRouteA: (AbRouteTarget) -> Unit = {},
    onSelectRouteB: (AbRouteTarget) -> Unit = {},
    onToggleRouteSlot: () -> Unit = {},
    onSubmitBlindGuess: (AbSlot) -> Unit,
    onPickSlotB: (AbCompareCandidate) -> Unit,
) {
    if (!visible) return
    val colors = rememberHigColors()
    val haptics = LocalHapticFeedback.current
    val compactLabels = LocalDazzitAdaptive.current.isTinyScreen || LocalDensity.current.fontScale >= 1.25f
    val cardShape = ContinuousRoundedShape(HigRadius.group)
    val rowShape = ContinuousRoundedShape(HigRadius.control)

    HigSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1)
                .testTag("ab_compare_sheet"),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "A/B Compare",
                        style = HigType.title2.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.label,
                    )
                    Text(
                        text = if (state.active) "Active — close this sheet anytime to control playback" else "Toggle on to compare A ↔ B while listening",
                        style = HigType.caption1,
                        color = colors.secondaryLabel,
                    )
                }
                HigSwitch(
                    checked = state.active,
                    onCheckedChange = onToggleActive,
                    modifier = Modifier.testTag("ab_session_active_toggle"),
                )
            }

            // Active A / B tactile squircle cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                listOf(AbSlot.A, AbSlot.B).forEach { slot ->
                    val selected = state.activeSlot == slot
                    val bg by animateColorAsState(
                        targetValue = if (selected) colors.accent.copy(alpha = 0.18f) else colors.secondaryGroupedBackground,
                        animationSpec = higSnappySpring(),
                        label = "abSlotBg",
                    )
                    val borderCol by animateColorAsState(
                        targetValue = if (selected) colors.accent else colors.separator.copy(alpha = 0.45f),
                        animationSpec = higSnappySpring(),
                        label = "abSlotBorder",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 72.dp)
                            .clip(cardShape)
                            .background(bg)
                            .border(width = if (selected) 1.5.dp else 0.75.dp, color = borderCol, shape = cardShape)
                            .higPressable(
                                pressedScale = 0.97f,
                                onClick = {
                                    if (!selected) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleSlot()
                                    }
                                },
                            )
                            .padding(HigSpacing.x2)
                            .testTag("ab_slot_${slot.name.lowercase()}"),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = slot.name,
                                style = HigType.title3.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) colors.accent else colors.label,
                            )
                            Text(
                                text = state.displayLabelFor(slot),
                                style = MonoSmStyle,
                                color = colors.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Blind mode guess CTA
            if (state.blindMode && !state.revealed) {
                Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.half)) {
                    Text(
                        text = "Which sounds higher quality?",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                    ) {
                        HigButton(
                            text = "Guess A",
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onSubmitBlindGuess(AbSlot.A)
                            },
                            modifier = Modifier.weight(1f).testTag("ab_guess_a"),
                        )
                        HigButton(
                            text = "Guess B",
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onSubmitBlindGuess(AbSlot.B)
                            },
                            modifier = Modifier.weight(1f).testTag("ab_guess_b"),
                        )
                    }
                }
            } else if (state.blindTrials > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${state.blindWins} of ${state.blindTrials} correct",
                        style = MonoSmStyle,
                        color = colors.accent,
                    )
                    HigArmAndConfirmButton(
                        idleLabel = "Reset",
                        armedLabel = "Tap to reset",
                        onConfirm = onResetBlindScore,
                        modifier = Modifier.testTag("ab_reset_score"),
                    )
                }
            }

            // Gamified Rank, XP & Scientific Confidence Banner
            if (state.blindTrials > 0 || state.difficulty.autoClipOnly) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .background(colors.secondaryGroupedBackground)
                        .padding(horizontal = HigSpacing.x2, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${state.rankTitle}, ${state.xp} XP (${state.streakMultiplier}×)",
                            style = MonoSmStyle,
                            color = colors.accent,
                        )
                        Text(
                            text = "${state.scoreVerdict}, ${state.confidenceLabel}",
                            style = HigType.caption1,
                            color = colors.secondaryLabel,
                        )
                    }
                    if (state.difficulty.autoClipOnly) {
                        Text(
                            text = "♥".repeat(state.livesRemaining) + "♡".repeat((3 - state.livesRemaining).coerceAtLeast(0)),
                            style = HigType.subheadline,
                            color = colors.systemRed,
                        )
                    }
                }
            }

            // Test Length (Short 6 / Medium 12 / Long 20 — matching DazzU) & Difficulty
            Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.half)) {
                Text("TEST LENGTH", style = HigType.footnote, color = colors.secondaryLabel)
                HigSegmentedControl(
                    options = AbTestLength.entries.map {
                        if (compactLabels) "${it.trials}" else it.label
                    },
                    selectedIndex = state.testLength.ordinal,
                    onSelect = { idx -> onSelectTestLength(AbTestLength.entries[idx]) },
                    modifier = Modifier.fillMaxWidth().testTag("ab_length_control"),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.half)) {
                Text("DIFFICULTY", style = HigType.footnote, color = colors.secondaryLabel)
                HigSegmentedControl(
                    options = AbDifficulty.entries.map { it.label },
                    selectedIndex = state.difficulty.ordinal,
                    onSelect = { idx -> onSelectDifficulty(AbDifficulty.entries[idx]) },
                    modifier = Modifier.fillMaxWidth().testTag("ab_difficulty_control"),
                )
                Text(
                    text = state.difficulty.description,
                    style = HigType.caption1,
                    color = colors.secondaryLabel,
                )
            }

            // Hands-free Auto-Switch Loop (close your eyes & listen)
            Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.half)) {
                Text("AUTO-SWITCH LOOP", style = HigType.footnote, color = colors.secondaryLabel)
                HigSegmentedControl(
                    options = AbAutoSwitchInterval.entries.map { it.label },
                    selectedIndex = state.autoSwitchInterval.ordinal,
                    onSelect = { idx -> onSelectAutoSwitch(AbAutoSwitchInterval.entries[idx]) },
                    modifier = Modifier.fillMaxWidth().testTag("ab_autoswitch_control"),
                )
            }

            // Grouped HIG toggle card (Blind A/B + Loudness Match with hairline divider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(colors.secondaryGroupedBackground),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Blind A/B Mode", style = HigType.body, color = colors.label)
                        Text(
                            "Hide format, route & DAC labels until you guess",
                            style = HigType.caption1,
                            color = colors.secondaryLabel,
                        )
                    }
                    HigSwitch(
                        checked = state.blindMode,
                        onCheckedChange = onToggleBlindMode,
                        modifier = Modifier.testTag("ab_blind_toggle"),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = HigSpacing.x2)
                        .height(0.5.dp)
                        .background(colors.separator.copy(alpha = 0.45f)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Loudness Match", style = HigType.body, color = colors.label)
                        Text(
                            "Trim gain so louder masters don't bias your ear",
                            style = HigType.caption1,
                            color = colors.secondaryLabel,
                        )
                    }
                    HigSwitch(
                        checked = state.loudnessMatchEnabled,
                        onCheckedChange = onToggleLoudnessMatch,
                        modifier = Modifier.testTag("ab_loudness_toggle"),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = HigSpacing.x2)
                        .height(0.5.dp)
                        .background(colors.separator.copy(alpha = 0.45f)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bypass All EQ & DSP", style = HigType.body, color = colors.label)
                        Text(
                            "Turns off PEQ, GEQ, DazzU & DSP (keeps A/B trim active)",
                            style = HigType.caption1,
                            color = colors.secondaryLabel,
                        )
                    }
                    HigSwitch(
                        checked = state.bypassAllEq,
                        onCheckedChange = onToggleBypassAllEq,
                        modifier = Modifier.testTag("ab_bypass_eq_toggle"),
                    )
                }
            }

            // Dual-DAC Output selector
            Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.half)) {
                Text("DUAL-DAC OUTPUT", style = HigType.footnote, color = colors.secondaryLabel)
                HigSegmentedControl(
                    options = DualDacMode.entries.map { mode ->
                        if (compactLabels) {
                            when (mode) {
                                DualDacMode.OFF -> "Single"
                                DualDacMode.AB_SWITCH -> "A/B"
                                DualDacMode.SIMULTANEOUS -> "Mirror"
                            }
                        } else {
                            mode.label
                        }
                    },
                    selectedIndex = state.dualDacMode.ordinal,
                    onSelect = { idx -> onSelectDualDacMode(DualDacMode.entries[idx]) },
                    modifier = Modifier.fillMaxWidth().testTag("ab_dual_dac_control"),
                )
                Text(
                    text = if (state.blindMode && !state.revealed) {
                        "${state.dualDacMode.label}, ${state.displayDacLabel()}"
                    } else {
                        state.dualDacMode.subtitle
                    },
                    style = HigType.caption1,
                    color = colors.secondaryLabel,
                )
            }

            // Output Route A/B (Wired / USB DAC / Bluetooth / Wi-Fi / Cast)
            Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.half)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    Text(
                        "OUTPUT ROUTE A/B",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .defaultMinSize(minHeight = HigSpacing.minTouch)
                            .clip(CircleShape)
                            .background(colors.accent.copy(alpha = 0.16f))
                            .higPressable(
                                pressedScale = 0.95f,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleRouteSlot()
                                },
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("ab_route_swap"),
                    ) {
                        val currentLabel = state.displayRouteLabelFor(state.activeRouteSlot)
                        Text(
                            text = "Active: ${state.activeRouteSlot.name} ($currentLabel)",
                            style = MonoSmStyle,
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (state.blindMode && !state.revealed) {
                    Text(
                        text = "Routes hidden until you guess. Tap Active to switch.",
                        style = HigType.caption1,
                        color = colors.secondaryLabel,
                    )
                } else {
                    val routeLabels = AbRouteTarget.entries.map { target ->
                        if (compactLabels) {
                            when (target) {
                                AbRouteTarget.WIRED -> "Wired"
                                AbRouteTarget.USB_DAC -> "USB"
                                AbRouteTarget.BLUETOOTH -> "BT"
                                AbRouteTarget.WIFI_CAST -> "Cast"
                            }
                        } else {
                            target.label
                        }
                    }
                    Text("Route A", style = HigType.caption1, color = colors.secondaryLabel)
                    HigSegmentedControl(
                        options = routeLabels,
                        selectedIndex = state.routeA.ordinal,
                        onSelect = { idx -> onSelectRouteA(AbRouteTarget.entries[idx]) },
                        modifier = Modifier.fillMaxWidth().testTag("ab_route_a_control"),
                    )
                    Text("Route B", style = HigType.caption1, color = colors.secondaryLabel)
                    HigSegmentedControl(
                        options = routeLabels,
                        selectedIndex = state.routeB.ordinal,
                        onSelect = { idx -> onSelectRouteB(AbRouteTarget.entries[idx]) },
                        modifier = Modifier.fillMaxWidth().testTag("ab_route_b_control"),
                    )
                }
            }

            // Matched versions list
            if (candidates.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.half)) {
                    Text(
                        text = "MATCHED VERSIONS (${candidates.size})",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(colors.secondaryGroupedBackground),
                    ) {
                        candidates.drop(1).take(4).forEachIndexed { idx, cand ->
                            if (idx > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = HigSpacing.x2)
                                        .height(0.5.dp)
                                        .background(colors.separator.copy(alpha = 0.45f)),
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = HigSpacing.minTouch)
                                    .higPressable(
                                        pressedScale = 0.98f,
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onPickSlotB(cand)
                                        },
                                    )
                                    .padding(horizontal = HigSpacing.x2, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (state.blindMode && !state.revealed) "Hidden Format" else cand.specLabel,
                                    style = MonoSmStyle,
                                    color = colors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Set B",
                                    style = HigType.subheadline.copy(fontWeight = FontWeight.Medium),
                                    color = colors.accent,
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "No other copy found yet. Add another version of this song to compare.",
                    style = HigType.caption1,
                    color = colors.secondaryLabel,
                )
            }

            Spacer(Modifier.height(HigSpacing.x1))
        }
    }
}

/**
 * Self-contained host wiring [AbCompareSheet] and [AbCompareResultsCard] directly
 * to any Now Playing deck with zero duplicated state boilerplate.
 */
@Composable
fun AbCompareSheetHost(
    visible: Boolean,
    uiState: app.dazzit.player.ui.DazzitUiState,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val track = uiState.activeTrack ?: uiState.queue.firstOrNull() ?: return
    val candidates = androidx.compose.runtime.remember(track.id, uiState.queue.size) {
        app.dazzit.player.core.AbCompareEngine.findMatches(track, uiState.queue)
    }
    var abState by androidx.compose.runtime.remember(track.id) {
        androidx.compose.runtime.mutableStateOf(
            if (candidates.size >= 2) {
                app.dazzit.player.core.AbCompareEngine.startSession(candidates[0], candidates[1], blindMode = false)
            } else {
                app.dazzit.player.core.AbCompareState(active = true, slotA = candidates.firstOrNull())
            },
        )
    }
    var showResults by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    // Publish live spoiler-shield state & live audio path hooks to Lyrics, Audio Info, Pipeline, and ViewModel.
    androidx.compose.runtime.LaunchedEffect(abState.shouldMaskAudioSpoilers, abState.blindTrials) {
        app.dazzit.player.core.AbCompareSessionBus.maskSpoilers = abState.shouldMaskAudioSpoilers
        app.dazzit.player.core.AbCompareSessionBus.spoilerSeed = abState.blindTrials + track.id.hashCode()
    }
    androidx.compose.runtime.LaunchedEffect(abState.active, abState.bypassAllEq) {
        val wantBypass = abState.active && abState.bypassAllEq
        app.dazzit.player.core.AbCompareSessionBus.bypassAllEqActive = wantBypass
        app.dazzit.player.core.AbCompareSessionBus.onApplyBypassAllEq?.invoke(wantBypass)
    }
    androidx.compose.runtime.LaunchedEffect(abState.active, abState.activeSlot) {
        if (!abState.active) return@LaunchedEffect
        val targetTrack = (if (abState.activeSlot == app.dazzit.player.core.AbSlot.A) abState.slotA else abState.slotB)?.track
        if (targetTrack != null && targetTrack.id != track.id) {
            app.dazzit.player.core.AbCompareSessionBus.onSwapTrackAtPosition?.invoke(targetTrack, uiState.positionMs)
        }
    }
    androidx.compose.runtime.LaunchedEffect(abState.active, abState.activeRouteSlot, abState.routeA, abState.routeB) {
        if (!abState.active) return@LaunchedEffect
        val route = if (abState.activeRouteSlot == app.dazzit.player.core.AbSlot.A) abState.routeA else abState.routeB
        app.dazzit.player.core.AbCompareSessionBus.onSelectRoute?.invoke(route)
    }

    if (showResults) {
        app.dazzit.player.ui.hig.HigOverlayDialog(onDismissRequest = { showResults = false }) {
            AbCompareResultsCard(
                state = abState,
                onDismiss = {
                    showResults = false
                    onDismiss()
                },
            )
        }
    } else {
        AbCompareSheet(
            visible = true,
            state = abState,
            candidates = candidates,
            onDismiss = onDismiss,
            onToggleActive = { on -> abState = abState.copy(active = on) },
            onToggleSlot = { abState = app.dazzit.player.core.AbCompareEngine.toggleSlot(abState) },
            onToggleBlindMode = { blind -> abState = abState.copy(blindMode = blind, revealed = !blind) },
            onToggleLoudnessMatch = { lm -> abState = abState.copy(loudnessMatchEnabled = lm) },
            onToggleBypassAllEq = { bp -> abState = abState.copy(bypassAllEq = bp) },
            onSelectAutoSwitch = { iv -> abState = abState.copy(autoSwitchInterval = iv) },
            onSelectTestLength = { len -> abState = abState.copy(testLength = len) },
            onSelectDifficulty = { diff -> abState = abState.copy(difficulty = diff) },
            onResetBlindScore = { abState = app.dazzit.player.core.AbCompareEngine.resetBlindScore(abState) },
            onSelectDualDacMode = { mode -> abState = abState.copy(dualDacMode = mode) },
            onSelectRouteA = { r -> abState = abState.copy(routeA = r) },
            onSelectRouteB = { r -> abState = abState.copy(routeB = r) },
            onToggleRouteSlot = { abState = app.dazzit.player.core.AbCompareEngine.toggleRouteSlot(abState) },
            onSubmitBlindGuess = { guess ->
                abState = if (abState.abxEnabled) {
                    app.dazzit.player.core.AbCompareEngine.submitAbxGuess(abState, guess)
                } else {
                    app.dazzit.player.core.AbCompareEngine.submitBlindGuess(abState, guess)
                }
                if (abState.blindTrials >= abState.testLength.trials) {
                    showResults = true
                }
            },
            onPickSlotB = { cand ->
                abState = abState.copy(slotB = cand, active = true)
            },
        )
    }
}
