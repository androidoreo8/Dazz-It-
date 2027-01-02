package app.dazzit.player.ui.screens

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.DazzUDelayMatcher
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PreferenceAxis
import app.dazzit.player.core.dsp.PreferenceChoice
import app.dazzit.player.core.dsp.PreferenceTest
import app.dazzit.player.core.dsp.PreferenceTestDepth
import app.dazzit.player.core.dsp.SavedTargetGraph
import app.dazzit.player.core.dsp.SoundProfilePreferenceEngine
import app.dazzit.player.core.dsp.SquigAutoEq
import app.dazzit.player.core.dsp.SquigAutoEqParams
import app.dazzit.player.core.dsp.SquigFrCurve
import app.dazzit.player.core.dsp.SquigLinkCrawler
import app.dazzit.player.core.dsp.SquigPhoneEntry
import app.dazzit.player.core.dsp.TargetGraphReference
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigProgressBar
import app.dazzit.player.ui.hig.HigProgressTone
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigSelectRow
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.pow
import kotlin.math.roundToInt

private const val TARGET_GRAPH_PREFS = "dazzu_target_graphs"
private const val OLD_GRAPHS = "saved_graphs_v1"
private const val SAVED_GRAPHS = "saved_graphs_v2"

/**
 * DazzU. First the headphone is corrected from its measured graph, then a blind A/B test
 * at equal loudness finds what this listener likes on top of that.
 */
@Composable
fun DazzUSoundProfileScreen(
    onBack: () -> Unit,
    onApplyProfile: (name: String, apoText: String) -> Unit,
    delayMatch: DazzUDelayMatcher.Match? = null,
) {
    val context = LocalContext.current
    val vm = LocalAudioTools.current ?: playerModel()
    val state by vm.uiState.collectAsState()
    val colors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    val prefs = remember(context) { context.getSharedPreferences(TARGET_GRAPH_PREFS, Context.MODE_PRIVATE) }
    var saved by remember {
        mutableStateOf(
            prefs.getString(SAVED_GRAPHS, null)?.let(SoundProfilePreferenceEngine::decodeSavedGraphs)
                ?: SoundProfilePreferenceEngine.decodeOldGraphs(prefs.getString(OLD_GRAPHS, null)),
        )
    }

    var headphone by remember { mutableStateOf<SquigFrCurve?>(null) }
    var target by remember { mutableStateOf(SquigLinkCrawler.builtInTargets.first()) }
    var reference by remember { mutableStateOf(TargetGraphReference.BUILT_IN.first()) }
    var depth by remember { mutableStateOf(PreferenceTestDepth.STANDARD) }
    var preparing by remember { mutableStateOf(false) }
    var base by remember { mutableStateOf<PeqPreset?>(null) }
    var test by remember { mutableStateOf<PreferenceTest?>(null) }
    var heard by remember { mutableStateOf(emptySet<PreferenceChoice>()) }
    var playing by remember { mutableStateOf<PreferenceChoice?>(null) }
    var excerptEnabled by remember { mutableStateOf(true) }
    var excerpt by remember { mutableStateOf<DazzUDelayMatcher.ExcerptWindow?>(null) }
    val scope = rememberCoroutineScope()

    // Leaving at any point brings the saved sound back.
    DisposableEffect(vm) { onDispose { vm.auditionEq(null) } }

    // Clear the locked clip if the user swaps songs so the new track can anchor cleanly.
    LaunchedEffect(state.activeTrack?.id) {
        excerpt = null
    }

    // Loop the active excerpt window smoothly so both sides always repeat the same musical phrase.
    LaunchedEffect(excerptEnabled, excerpt, state.isPlaying, state.positionMs, test != null) {
        val window = excerpt ?: return@LaunchedEffect
        if (test == null || !excerptEnabled || !state.isPlaying || !window.isValid) return@LaunchedEffect
        if (state.positionMs >= window.endMs) {
            vm.seekTo(window.startMs)
        }
    }

    val tasteReference = reference.takeIf { headphone == null }
    fun sound(gains: Map<PreferenceAxis, Float>) = SoundProfilePreferenceEngine.preset("DazzU", gains, tasteReference, base)

    fun lockExcerptHere() {
        val dur = state.durationMs
        if (dur <= 0L) return
        excerpt = DazzUDelayMatcher.computeExcerptWindow(state.positionMs, dur)
    }

    fun seekToExcerptStart() {
        if (!excerptEnabled) return
        val window = excerpt ?: run {
            val dur = state.durationMs
            if (dur <= 0L) return
            DazzUDelayMatcher.computeExcerptWindow(state.positionMs, dur).also { excerpt = it }
        }
        if (window.isValid && state.activeTrack != null) {
            vm.seekTo(window.startMs)
        }
    }

    val now = test
    val round = now?.round
    val sides = remember(now, base) {
        if (now == null || round == null) null else {
            SoundProfilePreferenceEngine.matched(
                sound(now.gains + (round.axis to round.candidateAGainDb)),
                sound(now.gains + (round.axis to round.candidateBGainDb)),
                sound(emptyMap()),
            )
        }
    }
    val result = remember(now, base) { if (now?.finished == true) sound(now.settled) else null }
    LaunchedEffect(result) { if (result != null) vm.auditionEq(result) }

    fun listen(choice: PreferenceChoice) {
        val pair = sides ?: return
        playing = choice
        heard = heard + choice
        seekToExcerptStart()
        vm.auditionEq(if (choice == PreferenceChoice.A) pair.first else pair.second)
    }

    fun answer(choice: PreferenceChoice) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        test = test?.answer(choice)
        heard = emptySet()
        playing = null
    }

    fun restart() {
        vm.auditionEq(null)
        test = null
        heard = emptySet()
        playing = null
        excerpt = null
    }

    Column(
        Modifier.fillMaxSize().background(colors.groupedBackground).statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(bottom = HigSpacing.x3).testTag("dazzu_sound_profile_screen"),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = HigSpacing.half), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("dazzu_back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = colors.label)
            }
            Text("DazzU", style = HigType.title2, color = colors.label)
        }

        when {
            now == null -> {
                HeadphonePicker(headphone, online = !state.localOnly) { headphone = it }
                if (state.roomAvailable()) SharedEarSeal(vm, state)
                if (headphone == null) {
                    HigListSection(header = "Starting sound", footer = "Without your IEM, this result only fits the pair you test with.") {
                        TargetGraphReference.BUILT_IN.forEachIndexed { index, option ->
                            HigSelectRow(
                                option.name, selected = option == reference, onClick = { reference = option },
                                subtitle = option.description, showDivider = index < TargetGraphReference.BUILT_IN.lastIndex,
                                modifier = Modifier.testTag("dazzu_ref_${option.id}"),
                            )
                        }
                    }
                } else {
                    val targets = SquigLinkCrawler.builtInTargets.filterNot { it.id == "flat_0db" }
                    HigListSection(header = "Correct it to", footer = "The A/B test then adjusts this to your taste.") {
                        targets.forEachIndexed { index, option ->
                            HigSelectRow(
                                option.name, selected = option.id == target.id, onClick = { target = option },
                                showDivider = index < targets.lastIndex, modifier = Modifier.testTag("dazzu_target_${option.id}"),
                            )
                        }
                    }
                }
                Column(Modifier.padding(horizontal = HigSpacing.x2), verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                    HigSegmentedControl(
                        options = PreferenceTestDepth.entries.map { "${it.label} (${it.totalRounds})" },
                        selectedIndex = depth.ordinal,
                        onSelect = { depth = PreferenceTestDepth.entries[it] },
                        modifier = Modifier.fillMaxWidth().testTag("dazzu_depth_control"),
                    )
                    Text(
                        "Use a song you know well. It gets a little quieter so both sides can match.",
                        style = HigType.footnote, color = colors.secondaryLabel,
                    )
                    HigButton(
                        if (preparing) "Preparing…" else "Start",
                        enabled = !preparing, size = HigButtonSize.Large,
                        modifier = Modifier.fillMaxWidth().testTag("dazzu_start"),
                        onClick = {
                            preparing = true
                            val curve = headphone
                            val goal = target
                            scope.launch {
                                base = if (curve == null) null else withContext(Dispatchers.Default) {
                                    // Graphs are least reliable at the very top, so the correction stops at 8 kHz.
                                    SquigAutoEq.solveAutoEq(curve, goal, SquigAutoEqParams(maxFreqHz = 8_000f, maxGainDb = 9f))
                                }
                                if (excerptEnabled && excerpt == null && state.durationMs > 0L) {
                                    excerpt = DazzUDelayMatcher.computeExcerptWindow(state.positionMs, state.durationMs)
                                }
                                test = PreferenceTest(depth, seed = System.nanoTime())
                                preparing = false
                            }
                        },
                    )
                }
                if (saved.isNotEmpty()) SavedProfiles(saved, onApplyProfile)
            }

            round != null -> {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HigProgressBar(
                        progress = (round.number - 1f) / round.totalRounds, height = 6.dp, tone = HigProgressTone.Accent,
                    )
                    Text("Round ${round.number} of ${round.totalRounds}", style = HigType.footnote, color = colors.secondaryLabel)
                    Text(round.axis.title, style = HigType.title3, color = colors.label, textAlign = TextAlign.Center)
                    Text(round.axis.description, style = HigType.footnote, color = colors.secondaryLabel, textAlign = TextAlign.Center)
                    if (!state.isPlaying) {
                        HigButton(
                            if (state.activeTrack == null) "Play a song first" else "Play",
                            onClick = { vm.togglePlayPause() }, enabled = state.activeTrack != null, style = HigButtonStyle.Tinted,
                            modifier = Modifier.testTag("dazzu_play"),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                        for (choice in listOf(PreferenceChoice.A, PreferenceChoice.B)) {
                            SideCard(choice.name, playing == choice, Modifier.weight(1f).testTag("dazzu_audition_${choice.name.lowercase(Locale.US)}")) {
                                listen(choice)
                            }
                        }
                    }
                    val ready = state.isPlaying && heard.size == 2
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                        HigButton("A", { answer(PreferenceChoice.A) }, Modifier.weight(1f).testTag("dazzu_pick_a"), enabled = ready)
                        HigButton("Same", { answer(PreferenceChoice.SAME) }, Modifier.weight(1f).testTag("dazzu_pick_same"), HigButtonStyle.Gray, enabled = ready)
                        HigButton("B", { answer(PreferenceChoice.B) }, Modifier.weight(1f).testTag("dazzu_pick_b"), enabled = ready)
                    }
                    Text(
                        if (ready) "Which do you like more?" else "Listen to both sides, then choose.",
                        style = HigType.footnote, color = colors.secondaryLabel,
                    )
                }
                ExcerptAlignmentControls(
                    enabled = excerptEnabled,
                    window = excerpt,
                    canLock = state.durationMs > 0L,
                    delayMatch = delayMatch,
                    sampleRateHz = state.activeTrack?.format?.sampleRate ?: 48_000,
                    onToggle = { on ->
                        excerptEnabled = on
                        if (on && excerpt == null && state.durationMs > 0L) lockExcerptHere()
                    },
                    onMoveHere = ::lockExcerptHere,
                )
                Column(Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2), horizontalAlignment = Alignment.CenterHorizontally) {
                    HigButton("Start over", ::restart, style = HigButtonStyle.Plain)
                }
            }

            result != null -> {
                var name by remember { mutableStateOf(headphone?.let { "${it.name} DazzU" }?.take(48) ?: "My sound") }
                val tasteText = now.settled
                Column(Modifier.padding(horizontal = HigSpacing.x2), verticalArrangement = Arrangement.spacedBy(HigSpacing.x2)) {
                    Text("Your sound", style = HigType.title3, color = colors.label)
                    EqCurve(result, Modifier.fillMaxWidth().height(120.dp))
                    Text(consistencyText(now), style = HigType.subheadline, color = colors.secondaryLabel, modifier = Modifier.testTag("dazzu_consistency"))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                        val heardNow = state.eqAudition
                        HigButton(
                            "Mine", {
                                seekToExcerptStart()
                                vm.auditionEq(result)
                            }, Modifier.weight(1f).testTag("dazzu_hear_mine"),
                            if (heardNow == result) HigButtonStyle.Filled else HigButtonStyle.Gray,
                        )
                        // No EQ, at the same loudness as the result, so the comparison is fair.
                        val plain = remember(result) {
                            PeqPreset("No EQ", (SoundProfilePreferenceEngine.loudnessDb(result) + result.preampDb).coerceAtMost(0f), emptyList())
                        }
                        HigButton(
                            "No EQ", {
                                seekToExcerptStart()
                                vm.auditionEq(plain)
                            },
                            Modifier.weight(1f).testTag("dazzu_hear_plain"),
                            if (heardNow != null && heardNow != result) HigButtonStyle.Filled else HigButtonStyle.Gray,
                        )
                    }
                }
                ExcerptAlignmentControls(
                    enabled = excerptEnabled,
                    window = excerpt,
                    canLock = state.durationMs > 0L,
                    delayMatch = delayMatch,
                    sampleRateHz = state.activeTrack?.format?.sampleRate ?: 48_000,
                    onToggle = { on ->
                        excerptEnabled = on
                        if (on && excerpt == null && state.durationMs > 0L) lockExcerptHere()
                    },
                    onMoveHere = ::lockExcerptHere,
                )
                HigListSection(header = "Your taste") {
                    val rows = depth.axes
                    rows.forEachIndexed { index, axis ->
                        HigListRow(
                            axis.title, showDivider = index < rows.lastIndex,
                            trailing = {
                                Text(
                                    String.format(Locale.US, "%+.1f dB", tasteText[axis] ?: 0f),
                                    style = HigType.body, color = colors.secondaryLabel,
                                )
                            },
                        )
                    }
                }
                Column(Modifier.padding(horizontal = HigSpacing.x2), verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it.take(48) }, label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("dazzu_name"),
                    )
                    HigButton(
                        "Save and use", size = HigButtonSize.Large, modifier = Modifier.fillMaxWidth().testTag("dazzu_save"),
                        onClick = {
                            val title = name.trim().ifBlank { "My sound" }
                            val entry = SavedTargetGraph(
                                id = UUID.randomUUID().toString(), name = title,
                                referenceName = if (headphone == null) reference.name else target.name,
                                apoText = PeqEngine.toText(result), headphone = headphone?.name.orEmpty(),
                                createdAtMs = System.currentTimeMillis(),
                            )
                            saved = (listOf(entry) + saved).take(12)
                            prefs.edit().putString(SAVED_GRAPHS, SoundProfilePreferenceEngine.encodeSavedGraphs(saved)).apply()
                            vm.auditionEq(null)
                            onApplyProfile(title, entry.apoText)
                        },
                    )
                    HigButton("Start over", ::restart, Modifier.fillMaxWidth(), HigButtonStyle.Plain)
                }
            }
        }
    }
}

@Composable
private fun ExcerptAlignmentControls(
    enabled: Boolean,
    window: DazzUDelayMatcher.ExcerptWindow?,
    canLock: Boolean,
    delayMatch: DazzUDelayMatcher.Match?,
    sampleRateHz: Int,
    onToggle: (Boolean) -> Unit,
    onMoveHere: () -> Unit,
) {
    val colors = rememberHigColors()
    val subtitle = when {
        !enabled -> "Plays straight through"
        window != null && window.isValid -> "Same clip, ${window.formatRange()}"
        else -> "Restarts each switch on one clip"
    }
    HigListSection(modifier = Modifier.fillMaxWidth().testTag("dazzu_excerpt_controls")) {
        HigToggleRow(
            title = "Match clip",
            subtitle = subtitle,
            checked = enabled,
            onCheckedChange = onToggle,
            showDivider = (enabled && canLock) || delayMatch != null,
        )
        if (enabled && canLock) {
            HigListRow(
                title = "Clip start",
                subtitle = window?.takeIf { it.isValid }?.formatRange() ?: "Ready to lock",
                showDivider = delayMatch != null,
                trailing = {
                    HigButton(
                        text = "Move here",
                        onClick = onMoveHere,
                        style = HigButtonStyle.Tinted,
                        size = HigButtonSize.Small,
                        modifier = Modifier.testTag("dazzu_excerpt_lock"),
                    )
                },
            )
        }
        if (delayMatch != null) {
            HigListRow(
                title = "Measured delay",
                subtitle = if (delayMatch.isReliable) {
                    "${DazzUDelayMatcher.formatOffsetMs(delayMatch.shiftSamples, sampleRateHz)} (${(delayMatch.confidence * 100).roundToInt()}% match)"
                } else {
                    "Timing unverified"
                },
                showDivider = false,
                trailing = {
                    Text(
                        text = if (delayMatch.isReliable) "${delayMatch.shiftSamples} smp" else "—",
                        style = HigType.footnote.copy(fontFeatureSettings = "tnum"),
                        color = colors.secondaryLabel,
                    )
                },
            )
        }
    }
}

private fun consistencyText(test: PreferenceTest): String {
    val score = test.consistency
        ?: return if (test.settled.values.all { it == 0f }) "You chose Same every time, so your taste changed nothing."
        else "There was nothing to repeat, so this is a rough result."
    val percent = (score * 100).roundToInt()
    return when {
        score >= 0.75f -> "Your answers held up in $percent% of the hidden repeats."
        else -> "Your answers held up in $percent% of the hidden repeats, so the changes were kept smaller."
    }
}

@Composable
private fun HeadphonePicker(chosen: SquigFrCurve?, online: Boolean, onChoose: (SquigFrCurve?) -> Unit) {
    val colors = rememberHigColors()
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SquigPhoneEntry>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    if (chosen != null) {
        HigListSection(header = "Your IEM or headphones") {
            HigListRow(
                chosen.name, subtitle = chosen.sourceLabel, showDivider = false,
                trailing = {
                    HigButton("Change", { onChoose(null) }, style = HigButtonStyle.Tinted, size = HigButtonSize.Small)
                },
            )
        }
        return
    }

    fun search() {
        val text = query.trim()
        if (text.length < 2 || !online) return
        focus.clearFocus()
        job?.cancel()
        results = emptyList()
        status = "Searching…"
        job = scope.launch {
            try {
                results = SquigLinkCrawler.crawlAndSearch(
                    query = text,
                    sites = SquigLinkCrawler.officialIndexedSeedSites + SquigLinkCrawler.unindexedCommunitySites,
                    includeLinked = false,
                    progress = { hits, _, _ -> results = hits.take(12) },
                ).take(12)
                status = if (results.isEmpty()) "Nothing found. Try a shorter name." else null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = "Couldn't search right now."
            }
        }
    }

    Column(Modifier.padding(horizontal = HigSpacing.x2), verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, label = { Text("Your IEM or headphones") }, singleLine = true,
            enabled = online,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier.fillMaxWidth().testTag("dazzu_iem_search"),
        )
        Text(
            if (!online) "Turn off Local mode to look up graphs." else status ?: "Finds measured graphs on squig.link sites.",
            style = HigType.footnote, color = colors.secondaryLabel,
        )
    }
    if (results.isNotEmpty()) HigListSection {
        results.forEachIndexed { index, entry ->
            HigListRow(
                entry.displayLabel, subtitle = entry.site.displayName, showDivider = index < results.lastIndex,
                onClick = {
                    job?.cancel()
                    status = "Loading graph…"
                    job = scope.launch {
                        val curve = try {
                            SquigLinkCrawler.fetchMeasurementCurve(entry)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                        if (curve == null || curve.points.size < 10) status = "That graph couldn't be loaded. Try another one."
                        else onChoose(curve)
                    }
                },
            )
        }
    }
}

@Composable
private fun SideCard(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = rememberHigColors()
    val shape = remember { ContinuousRoundedShape(HigRadius.group) }
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier.height(96.dp).clip(shape)
            .background(if (active) accent.copy(alpha = 0.24f) else colors.secondaryGroupedBackground)
            .border(if (active) 2.dp else 1.dp, if (active) accent else colors.separator, shape)
            .higPressable(onClick = onClick)
            .semantics { stateDescription = if (active) "Playing" else "Not playing" },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = HigType.largeTitle, color = colors.label)
            Text(if (active) "Playing" else "Tap to hear", style = HigType.caption2, color = if (active) accent else colors.secondaryLabel)
        }
    }
}

@Composable
private fun SavedProfiles(saved: List<SavedTargetGraph>, onApply: (String, String) -> Unit) {
    HigListSection(header = "Saved") {
        saved.forEachIndexed { index, profile ->
            HigListRow(
                profile.name,
                subtitle = when {
                    profile.oldTest -> "Old test. The A and B buttons didn't work then, so take it again."
                    profile.headphone.isNotEmpty() -> "${profile.headphone} to ${profile.referenceName}"
                    else -> profile.referenceName
                },
                showDivider = index < saved.lastIndex,
                trailing = {
                    HigButton(
                        "Use", { onApply(profile.name, profile.apoText) }, style = HigButtonStyle.Tinted, size = HigButtonSize.Small,
                    )
                },
            )
        }
    }
}

/** The finished EQ from 20 Hz to 20 kHz, without the volume cut that keeps it from clipping. */
@Composable
private fun EqCurve(preset: PeqPreset, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val grid: Color = rememberHigColors().separator
    val points = remember(preset) {
        val plain = preset.copy(preampDb = 0f)
        List(97) { i -> PeqEngine.responseDb(plain, 48_000, 20f * 1000f.pow(i / 96f)) }
    }
    Canvas(modifier) {
        val range = 12f
        fun y(db: Float) = size.height * (0.5f - db.coerceIn(-range, range) / (2 * range))
        for (db in listOf(-6f, 0f, 6f)) {
            drawLine(grid.copy(alpha = if (db == 0f) 0.6f else 0.25f), Offset(0f, y(db)), Offset(size.width, y(db)), strokeWidth = 1.5f)
        }
        val path = Path()
        points.forEachIndexed { i, db ->
            val x = size.width * i / points.lastIndex
            if (i == 0) path.moveTo(x, y(db)) else path.lineTo(x, y(db))
        }
        drawPath(path, accent, style = Stroke(width = 4f, cap = StrokeCap.Round))
    }
}
