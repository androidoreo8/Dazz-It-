package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.HigSlider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigSwitch
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.screens.LocalAudioTools
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

private const val NEUTRAL_HZ = 440.0
private const val MIN_A4_HZ = 400.0
private const val MAX_A4_HZ = 480.0
private const val MIN_SPEED = 0.75f
private const val MAX_SPEED = 1.25f
private const val SPEED_STEP = 0.01f
private const val MIN_SEMITONES = -1.5
private const val MAX_SEMITONES = 1.5
private const val PITCH_STEP_ST = 0.05

private fun semitonesToHz(semitones: Double): Double =
    (NEUTRAL_HZ * 2.0.pow(semitones / 12.0)).coerceIn(MIN_A4_HZ, MAX_A4_HZ)

private fun hzToSemitones(hz: Double): Double =
    12.0 * log2(hz.coerceIn(MIN_A4_HZ, MAX_A4_HZ) / NEUTRAL_HZ)

private fun roundSpeed(speed: Float): Float =
    ((speed * 100f).roundToInt() / 100f).coerceIn(MIN_SPEED, MAX_SPEED)

private fun snapSemitones(semitones: Double): Double =
    ((semitones / PITCH_STEP_ST).roundToInt() * PITCH_STEP_ST).coerceIn(MIN_SEMITONES, MAX_SEMITONES)

private fun formatSpeed(speed: Float): String =
    String.format(Locale.US, "%.2f× (%d%%)", speed, (speed * 100f).roundToInt())

private fun formatPitch(semitones: Double, hz: Double): String {
    val cleanSt = if (abs(semitones) < 0.005) 0.0 else semitones
    val c5Suffix = if (abs(hz - Tuning432Settings.C5_528_AS_A4) < 0.05) " · C5 528" else ""
    return String.format(Locale.US, "%+.2f st · A4 %.1f Hz%s", cleanSt, hz, c5Suffix)
}

/**
 * Shared accessible HIG sheet for the `Speed & Pitch` swipebar action across all players.
 * Maps directly onto existing [Tuning432Settings] via [onChange] with no audio logic here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedPitchSheet(
    visible: Boolean,
    settings: Tuning432Settings,
    onChange: (Tuning432Settings) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val colors = rememberHigColors()
    val haptics = LocalHapticFeedback.current
    val hPad = LocalDazzitAdaptive.current.horizontalPadding
    val cardShape = ContinuousRoundedShape(HigRadius.group)
    val noticeShape = ContinuousRoundedShape(HigRadius.control)

    val pitchLocked = !settings.speedChangeEnabled
    val minVarispeed = 0.92f
    val maxVarispeed = 1.09f

    val activeHz = if (settings.enabled) settings.referenceHz.coerceIn(MIN_A4_HZ, MAX_A4_HZ) else NEUTRAL_HZ
    val activeSpeed = when {
        !settings.enabled -> 1f
        settings.speedChangeEnabled -> (activeHz / NEUTRAL_HZ).toFloat().coerceIn(MIN_SPEED, MAX_SPEED)
        else -> settings.tempo.coerceIn(MIN_SPEED, MAX_SPEED)
    }

    var draftSpeed by remember(settings.enabled, settings.speedChangeEnabled, settings.tempo, settings.referenceHz) {
        mutableFloatStateOf(activeSpeed)
    }
    var draftHz by remember(settings.enabled, settings.referenceHz) {
        mutableDoubleStateOf(activeHz)
    }

    val draftSemitones = hzToSemitones(draftHz)
    val displayedSpeed = if (pitchLocked) draftSpeed else (draftHz / NEUTRAL_HZ).toFloat().coerceIn(MIN_SPEED, MAX_SPEED)
    val isNeutralBypassed = !settings.enabled && !settings.speedChangeEnabled && settings.tempo == 1f

    val speedDetent = rememberSliderDetent(1f, 0.012f)
    val pitchDetent = rememberSliderDetent(0f, 0.04f)

    fun commitSpeed(nextSpeed: Float) {
        val safe = roundSpeed(nextSpeed)
        if (pitchLocked) {
            val baseHz = if (settings.enabled) settings.referenceHz else NEUTRAL_HZ
            onChange(settings.copy(enabled = true, referenceHz = baseHz, tempo = safe).clamped())
        } else {
            val varispeed = safe.coerceIn(minVarispeed, maxVarispeed)
            val hz = (varispeed * NEUTRAL_HZ).coerceIn(MIN_A4_HZ, MAX_A4_HZ)
            onChange(settings.copy(enabled = true, referenceHz = hz, tempo = varispeed).clamped())
        }
    }

    fun commitPitch(semitones: Double) {
        val hz = semitonesToHz(semitones.coerceIn(MIN_SEMITONES, MAX_SEMITONES))
        val baseTempo = if (settings.enabled) settings.tempo else 1f
        val nextTempo = if (pitchLocked) baseTempo else (hz / NEUTRAL_HZ).toFloat().coerceIn(MIN_SPEED, MAX_SPEED)
        onChange(settings.copy(enabled = true, referenceHz = hz, tempo = nextTempo).clamped())
    }

    HigSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = hPad, vertical = HigSpacing.x1)
                .navigationBarsPadding()
                .testTag("speed_pitch_sheet"),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Speed & Pitch",
                        style = HigType.title2.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.label,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = when {
                            !settings.enabled -> "Bypassed · Neutral playback"
                            pitchLocked -> "Processing · Pitch lock"
                            else -> "Processing · Varispeed"
                        },
                        style = HigType.caption1,
                        color = if (settings.enabled) colors.accent else colors.secondaryLabel,
                    )
                }
                HigSwitch(
                    checked = settings.enabled,
                    onCheckedChange = { enabled ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onChange(settings.copy(enabled = enabled).clamped())
                    },
                    modifier = Modifier
                        .semantics { contentDescription = "Enable speed and pitch processing" }
                        .testTag("speed_pitch_enable_switch"),
                )
            }

            // Honest tuning & processed playback notice
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(noticeShape)
                    .background(colors.accent.copy(alpha = 0.12f))
                    .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1)
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Changes tuning and requires processed playback (not bit-perfect).",
                    style = HigType.footnote,
                    color = colors.label,
                )
            }

            // Pitch lock toggle (default ON)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(colors.secondaryGroupedBackground),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = HigSpacing.minTouch)
                        .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = HigSpacing.x1)) {
                        Text("Pitch lock", style = HigType.body, color = colors.label)
                        Text(
                            text = if (pitchLocked) {
                                "Speed and pitch adjust independently."
                            } else {
                                "Varispeed: tempo follows pitch (0.92×–1.09×)."
                            },
                            style = HigType.caption1,
                            color = colors.secondaryLabel,
                        )
                    }
                    HigSwitch(
                        checked = pitchLocked,
                        onCheckedChange = { locked ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val nextTempo = if (locked && settings.enabled) {
                                (activeHz / NEUTRAL_HZ).toFloat().coerceIn(MIN_SPEED, MAX_SPEED)
                            } else {
                                settings.tempo
                            }
                            onChange(settings.copy(speedChangeEnabled = !locked, tempo = nextTempo).clamped())
                        },
                        modifier = Modifier
                            .semantics { contentDescription = "Pitch lock" }
                            .testTag("speed_pitch_lock_switch"),
                    )
                }
            }

            // Speed & Pitch controls card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(colors.secondaryGroupedBackground)
                    .padding(HigSpacing.x2),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                // Speed control
                val speedText = formatSpeed(displayedSpeed)
                val speedRange = if (pitchLocked) MIN_SPEED..MAX_SPEED else minVarispeed..maxVarispeed
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Speed", style = HigType.headline, color = colors.label)
                    NumericReadout(
                        text = speedText,
                        style = MonoSmStyle,
                        color = if (settings.enabled) colors.accent else colors.secondaryLabel,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    FineStepButton(
                        icon = Icons.Outlined.Remove,
                        label = "Decrease speed by 1 percent",
                        enabled = displayedSpeed > speedRange.start + 0.001f,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val next = (displayedSpeed - SPEED_STEP).coerceIn(speedRange.start, speedRange.endInclusive)
                            draftSpeed = next
                            commitSpeed(next)
                        },
                        testTag = "speed_pitch_speed_minus",
                    )
                    HigSlider(
                        value = displayedSpeed.coerceIn(speedRange.start, speedRange.endInclusive),
                        onValueChange = { raw ->
                            val snapped = roundSpeed(speedDetent.snap(raw)).coerceIn(speedRange.start, speedRange.endInclusive)
                            draftSpeed = snapped
                            if (!pitchLocked) {
                                draftHz = (snapped * NEUTRAL_HZ).coerceIn(MIN_A4_HZ, MAX_A4_HZ)
                            }
                        },
                        onValueChangeFinished = {
                            speedDetent.release()
                            commitSpeed(draftSpeed)
                        },
                        valueRange = speedRange,
                        modifier = Modifier
                            .weight(1f)
                            .semantics {
                                contentDescription = "Playback speed"
                                stateDescription = speedText
                            }
                            .testTag("speed_pitch_speed_slider"),
                    )
                    FineStepButton(
                        icon = Icons.Outlined.Add,
                        label = "Increase speed by 1 percent",
                        enabled = displayedSpeed < speedRange.endInclusive - 0.001f,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val next = (displayedSpeed + SPEED_STEP).coerceIn(speedRange.start, speedRange.endInclusive)
                            draftSpeed = next
                            commitSpeed(next)
                        },
                        testTag = "speed_pitch_speed_plus",
                    )
                }

                HorizontalDivider(
                    thickness = higHairline(),
                    color = colors.separator.copy(alpha = 0.45f),
                )

                // Pitch control
                val pitchText = formatPitch(draftSemitones, draftHz)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Pitch", style = HigType.headline, color = colors.label)
                    NumericReadout(
                        text = pitchText,
                        style = MonoSmStyle,
                        color = if (settings.enabled) colors.accent else colors.secondaryLabel,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    FineStepButton(
                        icon = Icons.Outlined.Remove,
                        label = "Decrease pitch by 0.05 semitones",
                        enabled = draftSemitones > MIN_SEMITONES + 0.001,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val nextSt = snapSemitones(draftSemitones - PITCH_STEP_ST)
                            draftHz = semitonesToHz(nextSt)
                            commitPitch(nextSt)
                        },
                        testTag = "speed_pitch_pitch_minus",
                    )
                    HigSlider(
                        value = draftSemitones.toFloat().coerceIn(MIN_SEMITONES.toFloat(), MAX_SEMITONES.toFloat()),
                        onValueChange = { raw ->
                            val snapped = snapSemitones(pitchDetent.snap(raw).toDouble())
                            draftHz = semitonesToHz(snapped)
                        },
                        onValueChangeFinished = {
                            pitchDetent.release()
                            commitPitch(hzToSemitones(draftHz))
                        },
                        valueRange = MIN_SEMITONES.toFloat()..MAX_SEMITONES.toFloat(),
                        modifier = Modifier
                            .weight(1f)
                            .semantics {
                                contentDescription = "Pitch shift in semitones"
                                stateDescription = pitchText
                            }
                            .testTag("speed_pitch_pitch_slider"),
                    )
                    FineStepButton(
                        icon = Icons.Outlined.Add,
                        label = "Increase pitch by 0.05 semitones",
                        enabled = draftSemitones < MAX_SEMITONES - 0.001,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val nextSt = snapSemitones(draftSemitones + PITCH_STEP_ST)
                            draftHz = semitonesToHz(nextSt)
                            commitPitch(nextSt)
                        },
                        testTag = "speed_pitch_pitch_plus",
                    )
                }
            }

            // Reset to neutral/bypass & Done
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                HigButton(
                    text = "Reset",
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        draftSpeed = 1f
                        draftHz = NEUTRAL_HZ
                        onChange(
                            Tuning432Settings(
                                enabled = false,
                                speedChangeEnabled = false,
                                referenceHz = NEUTRAL_HZ,
                                tempo = 1f,
                            ),
                        )
                    },
                    enabled = !isNeutralBypassed,
                    style = HigButtonStyle.Gray,
                    size = HigButtonSize.Large,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = HigSpacing.minTouch)
                        .semantics { contentDescription = "Reset speed and pitch to neutral and bypass" }
                        .testTag("speed_pitch_reset"),
                )
                HigButton(
                    text = "Done",
                    onClick = onDismiss,
                    style = HigButtonStyle.Filled,
                    size = HigButtonSize.Large,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = HigSpacing.minTouch)
                        .testTag("speed_pitch_done"),
                )
            }

            Spacer(Modifier.height(HigSpacing.x1))
        }
    }
}

@Composable
private fun FineStepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val colors = rememberHigColors()
    val shape = ContinuousRoundedShape(HigRadius.control)
    Column(
        modifier = Modifier
            .size(HigSpacing.minTouch)
            .clip(shape)
            .background(colors.fill.copy(alpha = if (enabled) 0.7f else 0.3f), shape = shape)
            .higPressable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) colors.label else colors.tertiaryLabel,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Self-contained host wiring [SpeedPitchSheet] directly to any Now Playing deck
 * using the existing [LocalAudioTools] ViewModel and `setTuning432`.
 */
@Composable
fun SpeedPitchSheetHost(
    visible: Boolean,
    uiState: DazzitUiState,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val vm = LocalAudioTools.current
    SpeedPitchSheet(
        visible = true,
        settings = uiState.settings.tuning432,
        onChange = { next -> vm?.setTuning432(next) },
        onDismiss = onDismiss,
    )
}
