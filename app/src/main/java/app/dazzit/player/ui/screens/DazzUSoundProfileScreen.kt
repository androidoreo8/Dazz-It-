package app.dazzit.player.ui.screens

import android.content.Context
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.dsp.PreferenceAxis
import app.dazzit.player.core.dsp.PreferenceChoice
import app.dazzit.player.core.dsp.PreferenceTestDepth
import app.dazzit.player.core.dsp.SavedTargetGraph
import app.dazzit.player.core.dsp.SoundProfilePreferenceEngine
import app.dazzit.player.core.dsp.TargetGraphReference
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.components.LocalAppUiShell
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigProgressBar
import app.dazzit.player.ui.hig.HigProgressTone
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import java.util.UUID

private const val TARGET_GRAPH_PREFS = "dazzu_target_graphs"
private const val TARGET_GRAPH_KEY = "saved_graphs_v1"

/**
 * DazzU — "Find My Target Graph":
 * Pick a starting FR reference graph (or saved personal target), run an adaptive
 * equal-loudness blind A/B preference test relative to it, and save a reusable
 * personal Target Graph + clipping-free PEQ profile.
 * Accessible across both `Daxx` and `Obby` inside the EQ page.
 */
@Composable
fun DazzUSoundProfileScreen(
    onBack: () -> Unit,
    onPreviewApo: (String) -> Unit = {},
    onApplyProfile: (name: String, apoText: String) -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(TARGET_GRAPH_PREFS, Context.MODE_PRIVATE) }
    val colors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    val isObby = LocalAppUiShell.current == AppUiShell.OBBY
    val baseBg = if (isObby) app.dazzit.player.ui.hig.rememberHigColors().groupedBackground else MaterialTheme.colorScheme.surface

    var savedGraphs by remember {
        mutableStateOf(SoundProfilePreferenceEngine.decodeSavedGraphs(prefs.getString(TARGET_GRAPH_KEY, null)))
    }
    var selectedRef by remember { mutableStateOf<TargetGraphReference?>(null) }
    var targetNameInput by remember { mutableStateOf("My Target Graph") }
    var savedBanner by remember { mutableStateOf(false) }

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
    val finalProfile = remember(gains, selectedRef, finished) {
        if (finished) SoundProfilePreferenceEngine.buildProfile(gains, selectedRef) else null
    }

    fun previewCandidate(choice: PreferenceChoice) {
        val round = currentRound ?: return
        activeAudition = choice
        val tempGains = gains.toMutableMap().apply {
            val g = if (choice == PreferenceChoice.A) round.candidateAGainDb else round.candidateBGainDb
            put(round.axis, g)
        }
        onPreviewApo(SoundProfilePreferenceEngine.buildProfile(tempGains, selectedRef).apoText)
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
                Text("DazzU · Target Graph", style = HigType.title2, color = colors.label)
                Text(
                    text = "Pick a reference FR curve, then A/B to find yours",
                    style = HigType.footnote,
                    color = colors.secondaryLabel,
                )
            }
        }

        if (!started) {
            // Step 1: Required FR Reference Graph selector
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.secondaryGroupedBackground)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("1. Choose Reference FR Graph", style = HigType.headline, color = colors.label)
                Text(
                    text = "Select your starting IEM or headphone target curve before running the adaptive test.",
                    style = HigType.caption1,
                    color = colors.secondaryLabel,
                )
                TargetGraphReference.BUILT_IN.forEach { ref ->
                    val isSelected = selectedRef?.id == ref.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                else colors.tertiaryGroupedBackground,
                            )
                            .border(
                                width = if (isSelected) 1.5.dp else 0.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .higPressable(onClick = { selectedRef = ref }, pressedScale = 0.98f)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("dazzu_ref_${ref.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ref.name, style = HigType.subheadline.copy(fontWeight = FontWeight.SemiBold), color = colors.label)
                            Text(ref.description, style = HigType.caption2, color = colors.secondaryLabel)
                        }
                        if (isSelected) {
                            HigCheckmark(visible = true)
                        }
                    }
                }
            }

            // Step 2: Saved Personal Target Graphs (if any)
            if (savedGraphs.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.secondaryGroupedBackground)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Saved Target Graphs", style = HigType.headline, color = colors.label)
                    savedGraphs.forEach { graph ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.tertiaryGroupedBackground)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(graph.name, style = HigType.subheadline.copy(fontWeight = FontWeight.SemiBold), color = colors.label)
                                Text("Base: ${graph.referenceName}", style = HigType.caption2, color = colors.secondaryLabel)
                            }
                            HigButton(
                                text = "Apply",
                                onClick = {
                                    onApplyProfile(graph.name, graph.apoText)
                                    onBack()
                                },
                                style = HigButtonStyle.Gray,
                                size = HigButtonSize.Small,
                            )
                        }
                    }
                }
            }

            // Step 3: Test Depth & Start
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.secondaryGroupedBackground)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("2. Test Depth", style = HigType.headline, color = colors.label)
                HigSegmentedControl(
                    options = PreferenceTestDepth.entries.map { "${it.label} (${it.totalRounds})" },
                    selectedIndex = depth.ordinal,
                    onSelect = { idx -> depth = PreferenceTestDepth.entries[idx] },
                    modifier = Modifier.fillMaxWidth().testTag("dazzu_depth_control"),
                )
                Text(
                    text = if (selectedRef == null) {
                        "Pick a reference graph above to unlock the adaptive test."
                    } else {
                        "Testing relative to ${selectedRef!!.name} across ${if (depth == PreferenceTestDepth.QUICK) 4 else if (depth == PreferenceTestDepth.STANDARD) 6 else 7} equal-loudness bands."
                    },
                    style = HigType.subheadline,
                    color = colors.secondaryLabel,
                )
                HigButton(
                    text = if (selectedRef == null) "Select Reference Graph First" else "Find My Target Graph",
                    onClick = {
                        if (selectedRef != null) {
                            gains = emptyMap()
                            axisHits = emptyMap()
                            roundIdx = 0
                            activeAudition = null
                            savedBanner = false
                            started = true
                        }
                    },
                    enabled = selectedRef != null,
                    style = HigButtonStyle.Filled,
                    size = HigButtonSize.Large,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                )
            }
        } else if (!finished && currentRound != null) {
            val frac = (roundIdx.toFloat() / depth.totalRounds.toFloat()).coerceIn(0f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        "ROUND ${roundIdx + 1} / ${depth.totalRounds} · ${selectedRef?.name.orEmpty().uppercase(Locale.US)}",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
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
                Text("Your Personal Target Graph", style = HigType.title3, color = colors.label)
                Text(
                    text = String.format(Locale.US, "Base: %s · Auto-Preamp: %.1f dB", finalProfile.referenceName, finalProfile.preampDb),
                    style = MonoSmStyle,
                    color = Color(0xFF30D158),
                )

                // Clean mini FR curve preview
                TargetCurvePreview(
                    gainsDb = finalProfile.axisGainsDb,
                    accent = MaterialTheme.colorScheme.primary,
                    gridColor = colors.separator.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.tertiaryGroupedBackground)
                        .padding(10.dp),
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

                OutlinedTextField(
                    value = targetNameInput,
                    onValueChange = { targetNameInput = it.take(32) },
                    label = { Text("Save Target Graph as") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (savedBanner) {
                    Text(
                        text = "Saved to your Target Graphs!",
                        style = HigType.caption1,
                        color = Color(0xFF30D158),
                    )
                }

                HigButton(
                    text = "Save Target Graph",
                    onClick = {
                        val name = targetNameInput.trim().ifBlank { "My Target Graph" }
                        val entry = SavedTargetGraph(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            referenceName = finalProfile.referenceName,
                            axisGainsDb = finalProfile.axisGainsDb,
                            preampDb = finalProfile.preampDb,
                            apoText = finalProfile.apoText,
                        )
                        val updated = (listOf(entry) + savedGraphs).take(12)
                        savedGraphs = updated
                        prefs.edit().putString(TARGET_GRAPH_KEY, SoundProfilePreferenceEngine.encodeSavedGraphs(updated)).apply()
                        savedBanner = true
                    },
                    style = HigButtonStyle.Gray,
                    size = HigButtonSize.Medium,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                )

                HigButton(
                    text = "Dazzit! Apply to PEQ",
                    onClick = {
                        onApplyProfile(targetNameInput.trim().ifBlank { "DazzU Target Graph" }, finalProfile.apoText)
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
                        savedBanner = false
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

@Composable
private fun TargetCurvePreview(
    gainsDb: Map<PreferenceAxis, Float>,
    accent: Color,
    gridColor: Color,
    modifier: Modifier = Modifier,
) {
    val axes = PreferenceAxis.entries
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h * 0.5f
        // Center 0 dB hairline + +/-4 dB guides
        drawLine(gridColor, Offset(0f, midY), Offset(w, midY), strokeWidth = 1.5f)
        drawLine(gridColor.copy(alpha = 0.25f), Offset(0f, h * 0.22f), Offset(w, h * 0.22f), strokeWidth = 1f)
        drawLine(gridColor.copy(alpha = 0.25f), Offset(0f, h * 0.78f), Offset(w, h * 0.78f), strokeWidth = 1f)

        val path = Path()
        axes.forEachIndexed { idx, axis ->
            val x = if (axes.size <= 1) w / 2f else (idx.toFloat() / (axes.size - 1)) * w
            val db = (gainsDb[axis] ?: 0f).coerceIn(-9f, 9f)
            val y = midY - (db / 9f) * (h * 0.44f)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            drawCircle(accent, radius = 4f, center = Offset(x, y))
        }
        drawPath(path, color = accent, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
    }
}
