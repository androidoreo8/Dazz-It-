package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.dsp.PreferenceAxis
import app.dazzit.player.core.dsp.PreferenceChoice
import app.dazzit.player.core.dsp.PreferenceTestDepth
import app.dazzit.player.core.dsp.SoundProfilePreferenceEngine
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.components.LocalAppUiShell
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigProgressBar
import app.dazzit.player.ui.hig.HigProgressTone
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale

/**
 * DazzU — clean-room adaptive A/B blind listening test to build a personalized
 * parametric EQ profile with equal-loudness gain compensation and auto-preamp.
 * Accessible across both `Daxx` and `Obby` inside the EQ page.
 */
@Composable
fun DazzUSoundProfileScreen(
    onBack: () -> Unit,
    onPreviewApo: (String) -> Unit = {},
    onApplyProfile: (name: String, apoText: String) -> Unit,
) {
    val colors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    val isObby = LocalAppUiShell.current == AppUiShell.OBBY
    val baseBg = if (isObby) Color.Black else MaterialTheme.colorScheme.surface

    var depth by remember { mutableStateOf(PreferenceTestDepth.STANDARD) }
    var roundIdx by remember { mutableIntStateOf(0) }
    var gains by remember { mutableStateOf<Map<PreferenceAxis, Float>>(emptyMap()) }
    var axisHits by remember { mutableStateOf<Map<PreferenceAxis, Int>>(emptyMap()) }
    var activeAudition by remember { mutableStateOf<PreferenceChoice?>(null) }
    var started by remember { mutableStateOf(false) }

    val finished = started && roundIdx >= depth.totalRounds
    val currentRound = remember(depth, roundIdx, gains, axisHits, started, finished) {
        if (started && !finished) {
            SoundProfilePreferenceEngine.buildNextRound(depth, roundIdx, gains, axisHits)
        } else null
    }
    val finalProfile = remember(gains, finished) {
        if (finished) SoundProfilePreferenceEngine.buildProfile(gains) else null
    }

    fun previewCandidate(choice: PreferenceChoice) {
        val round = currentRound ?: return
        activeAudition = choice
        val tempGains = gains.toMutableMap().apply {
            val g = if (choice == PreferenceChoice.A) round.candidateAGainDb else round.candidateBGainDb
            put(round.axis, g)
        }
        onPreviewApo(SoundProfilePreferenceEngine.buildProfile(tempGains).apoText)
    }

    fun commitChoice(choice: PreferenceChoice) {
        val round = currentRound ?: return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        gains = SoundProfilePreferenceEngine.applyChoice(round, choice, gains)
        axisHits = axisHits.toMutableMap().apply { put(round.axis, (get(round.axis) ?: 0) + 1) }
        activeAudition = null
        roundIdx += 1
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(baseBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState())
            .testTag("dazzu_sound_profile_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("dazzu_back")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = colors.label,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("DazzU", style = HigType.title2, color = colors.label)
                Text(
                    text = "Personalized blind A/B sound profile",
                    style = HigType.footnote,
                    color = colors.secondaryLabel,
                )
            }
        }

        if (!started) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.secondaryGroupedBackground)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Test Depth", style = HigType.headline, color = colors.label)
                HigSegmentedControl(
                    options = PreferenceTestDepth.entries.map { "${it.label} (${it.totalRounds})" },
                    selectedIndex = depth.ordinal,
                    onSelect = { idx -> depth = PreferenceTestDepth.entries[idx] },
                    modifier = Modifier.fillMaxWidth().testTag("dazzu_depth_control"),
                )
                Text(
                    text = "Play any track you know well. DazzU compares equal-loudness A/B variants across ${if (depth == PreferenceTestDepth.QUICK) 4 else if (depth == PreferenceTestDepth.STANDARD) 6 else 7} psychoacoustic bands with zero clipping.",
                    style = HigType.subheadline,
                    color = colors.secondaryLabel,
                )
                HigButton(
                    text = "Start DazzU Test",
                    onClick = {
                        gains = emptyMap()
                        axisHits = emptyMap()
                        roundIdx = 0
                        activeAudition = null
                        started = true
                    },
                    style = HigButtonStyle.Filled,
                    size = HigButtonSize.Large,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                )
            }
        } else if (!finished && currentRound != null) {
            val frac = (roundIdx.toFloat() / depth.totalRounds.toFloat()).coerceIn(0f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("ROUND ${roundIdx + 1} / ${depth.totalRounds}", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
                    Text("${(frac * 100).toInt()}%", style = MonoSmStyle, color = colors.secondaryLabel)
                }
                HigProgressBar(progress = frac, height = 6.dp, tone = HigProgressTone.Accent)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(colors.secondaryGroupedBackground)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(currentRound.axis.title, style = HigType.title3, color = colors.label, textAlign = TextAlign.Center)
                Text(currentRound.axis.description, style = HigType.footnote, color = colors.secondaryLabel, textAlign = TextAlign.Center)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(PreferenceChoice.A to "A", PreferenceChoice.B to "B").forEach { (choice, label) ->
                        val active = activeAudition == choice
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(86.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                                    else colors.tertiaryGroupedBackground,
                                )
                                .border(
                                    width = if (active) 2.dp else 1.dp,
                                    color = if (active) MaterialTheme.colorScheme.primary else colors.separator,
                                    shape = RoundedCornerShape(18.dp),
                                )
                                .higPressable(
                                    onClick = { previewCandidate(choice) },
                                    pressedScale = 0.96f,
                                )
                                .testTag("dazzu_audition_${label.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(label, style = HigType.largeTitle, color = colors.label)
                                Text(
                                    text = if (active) "Listening" else "Tap to hear",
                                    style = HigType.caption2,
                                    color = if (active) MaterialTheme.colorScheme.primary else colors.secondaryLabel,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HigButton(
                        text = "Prefer A",
                        onClick = { commitChoice(PreferenceChoice.A) },
                        style = HigButtonStyle.Filled,
                        size = HigButtonSize.Medium,
                        modifier = Modifier.weight(1f).height(44.dp),
                    )
                    HigButton(
                        text = "Same",
                        onClick = { commitChoice(PreferenceChoice.SAME) },
                        style = HigButtonStyle.Gray,
                        size = HigButtonSize.Medium,
                        modifier = Modifier.weight(0.85f).height(44.dp),
                    )
                    HigButton(
                        text = "Prefer B",
                        onClick = { commitChoice(PreferenceChoice.B) },
                        style = HigButtonStyle.Filled,
                        size = HigButtonSize.Medium,
                        modifier = Modifier.weight(1f).height(44.dp),
                    )
                }
            }
        } else if (finalProfile != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(colors.secondaryGroupedBackground)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Your DazzU Profile Is Ready", style = HigType.title3, color = colors.label)
                Text(
                    text = String.format(Locale.US, "Auto-Preamp: %.1f dB (headroom protected)", finalProfile.preampDb),
                    style = MonoSmStyle,
                    color = Color(0xFF30D158),
                )
                PreferenceAxis.entries.forEach { axis ->
                    val g = finalProfile.axisGainsDb[axis] ?: 0f
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(axis.title, style = HigType.subheadline, color = colors.label)
                        Text(
                            text = String.format(Locale.US, "%+.1f dB", g),
                            style = MonoSmStyle.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                HigButton(
                    text = "Dazzit! Apply to PEQ",
                    onClick = {
                        onApplyProfile("DazzU Profile", finalProfile.apoText)
                        onBack()
                    },
                    style = HigButtonStyle.Filled,
                    size = HigButtonSize.Large,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                )
                HigButton(
                    text = "Retake Test",
                    onClick = {
                        gains = emptyMap()
                        axisHits = emptyMap()
                        roundIdx = 0
                        activeAudition = null
                        started = false
                    },
                    style = HigButtonStyle.Gray,
                    size = HigButtonSize.Medium,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                )
            }
        }
    }
}
