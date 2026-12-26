package app.dazzit.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.EarmaginationEngine
import app.dazzit.player.core.EarmaginationState
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.SquigAutoEq
import app.dazzit.player.core.dsp.SquigFrCurve
import app.dazzit.player.core.dsp.SquigLinkCrawler
import app.dazzit.player.core.dsp.SquigPhoneEntry
import app.dazzit.player.core.dsp.SquigReviewerSite
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.components.LocalAppUiShell
import app.dazzit.player.ui.components.NumericReadout
import app.dazzit.player.ui.components.rememberSliderDetent
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigAlertDialog
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigMaterial
import app.dazzit.player.ui.hig.HigMenuItem
import app.dazzit.player.ui.hig.HigPopoverMenu
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSelectRow
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.LiquidGlassStyle
import app.dazzit.player.ui.hig.higLiquidGlass
import app.dazzit.player.ui.hig.higMaterial
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.CancellationException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

private val EarmaginationTargetCurveDark = Color(0xFFFFB84D)
private val EarmaginationTargetCurveLight = Color(0xFFD97706)
private val EarmaginationTargetIconBg = Color(0xFFD97706)

private enum class PickerRole { SOURCE, TARGET }

/**
 * Earmagination: pick your IEM/headphone (source), pick the IEM/headphone you want to hear (target),
 * review both measurement curves, adjust preamp, and apply DSP after the bit-perfect warning.
 */
@Composable
fun EarmaginationScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialState: EarmaginationState = EarmaginationState(),
    sampleRate: Int = EarmaginationEngine.DEFAULT_SAMPLE_RATE,
    onStateChange: (EarmaginationState) -> Unit = {},
) {
    BackHandler(onBack = onBack)

    val colors = rememberHigColors()
    val adaptive = LocalDazzitAdaptive.current
    val isObby = LocalAppUiShell.current == AppUiShell.OBBY
    val baseBg = if (isObby) colors.groupedBackground else MaterialTheme.colorScheme.surface

    val initialSeed = remember {
        EarmaginationEngine.sortReviewersAlphabetically(
            SquigLinkCrawler.officialIndexedSeedSites + SquigLinkCrawler.unindexedCommunitySites,
        )
    }
    val resolvedInitialDb = initialState.reviewerDatabase
        ?: initialState.sourceModel?.site
        ?: initialState.targetModel?.site
        ?: initialSeed.firstOrNull()

    var reviewers by remember {
        mutableStateOf(
            EarmaginationEngine.sortReviewersAlphabetically(
                initialSeed + listOfNotNull(initialState.reviewerDatabase, resolvedInitialDb),
            ),
        )
    }
    var state by remember {
        mutableStateOf(
            if (initialState.reviewerDatabase == null && resolvedInitialDb != null) {
                initialState.copy(reviewerDatabase = resolvedInitialDb)
            } else {
                initialState
            },
        )
    }

    var databaseMenuOpen by remember { mutableStateOf(false) }
    var pickerRole by remember { mutableStateOf<PickerRole?>(null) }
    var showWarningDialog by remember { mutableStateOf(false) }
    var pendingEnableState by remember { mutableStateOf<EarmaginationState?>(null) }

    var models by remember { mutableStateOf<List<SquigPhoneEntry>>(emptyList()) }
    var modelsLoading by remember { mutableStateOf(false) }
    var modelsError by remember { mutableStateOf<String?>(null) }
    var modelsReloadKey by remember { mutableIntStateOf(0) }

    var sourceCurve by remember { mutableStateOf<SquigFrCurve?>(null) }
    var targetCurve by remember { mutableStateOf<SquigFrCurve?>(null) }
    var curvesLoading by remember { mutableStateOf(false) }
    var curvesError by remember { mutableStateOf<String?>(null) }
    var curveReloadKey by remember { mutableIntStateOf(0) }

    val selectedDb = state.reviewerDatabase
    val sameModel = state.sourceModel != null && state.targetModel != null &&
        state.sourceModel?.uniqueId == state.targetModel?.uniqueId
    val dspReady = state.sourceModel != null && state.targetModel != null && state.bands.isNotEmpty()
    val hapticDetent = rememberSliderDetent(0f, 1.5f)
    var sliderValue by remember { mutableFloatStateOf(state.preampDb.coerceIn(-PeqEngine.MAX_UI_GAIN_DB, PeqEngine.MAX_UI_GAIN_DB)) }

    fun applySelection(transform: () -> EarmaginationState) {
        val current = state
        val raw = runCatching(transform).getOrNull() ?: return
        if (raw == current) return
        val next = if (current.enabled) EarmaginationEngine.setEnabled(raw, false) else raw
        state = next
        if (current.enabled) onStateChange(next)
    }

    fun commitPreampIfChanged() {
        val current = state
        val next = EarmaginationEngine.withPreamp(current, sliderValue)
        if (next != current) {
            state = next
            if (current.enabled) onStateChange(next)
        }
    }

    LaunchedEffect(state.preampDb) {
        sliderValue = state.preampDb.coerceIn(-PeqEngine.MAX_UI_GAIN_DB, PeqEngine.MAX_UI_GAIN_DB)
    }

    // Refresh the reviewer directory from squig.link; keep the seeded alphabetical list if offline.
    LaunchedEffect(Unit) {
        try {
            val loaded = EarmaginationEngine.loadSortedReviewers()
            if (loaded.isNotEmpty()) {
                reviewers = EarmaginationEngine.sortReviewersAlphabetically(
                    loaded + listOfNotNull(reviewers.firstOrNull { site ->
                        state.reviewerDatabase?.let { EarmaginationEngine.isSameDatabase(it, site) } == true
                    }),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep the built-in alphabetical seed list.
        }
    }

    // Load models strictly for the locked reviewer database.
    LaunchedEffect(selectedDb?.baseUrl, selectedDb?.dataPath, modelsReloadKey) {
        if (selectedDb == null) {
            models = emptyList()
            modelsError = null
            modelsLoading = false
            return@LaunchedEffect
        }
        modelsLoading = true
        modelsError = null
        try {
            val loaded = EarmaginationEngine.loadModelsForDatabase(selectedDb)
            models = loaded
            if (loaded.isEmpty()) {
                modelsError = "No models found in ${selectedDb.displayName}."
            }
            modelsLoading = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            models = emptyList()
            modelsError = e.message?.takeIf { it.isNotBlank() } ?: "Couldn't load models for ${selectedDb.displayName}."
            modelsLoading = false
        }
    }

    // Fetch measurement curves, then solve bands + delta + auto preamp once when a fresh pair is ready.
    val activeSourceModel = state.sourceModel
    val activeTargetModel = state.targetModel
    LaunchedEffect(activeSourceModel?.uniqueId, activeTargetModel?.uniqueId, curveReloadKey) {
        curvesError = null
        if (sourceCurve?.id != activeSourceModel?.uniqueId) sourceCurve = null
        if (targetCurve?.id != activeTargetModel?.uniqueId) targetCurve = null
        if (activeSourceModel == null && activeTargetModel == null) {
            curvesLoading = false
            return@LaunchedEffect
        }
        curvesLoading = true
        try {
            var failed = false
            var src = sourceCurve
            var tgt = targetCurve
            if (activeSourceModel != null && src?.id != activeSourceModel.uniqueId) {
                src = SquigLinkCrawler.fetchMeasurementCurve(activeSourceModel)
                if (src == null) failed = true
                if (state.sourceModel?.uniqueId == activeSourceModel.uniqueId) sourceCurve = src
            }
            if (activeTargetModel != null && tgt?.id != activeTargetModel.uniqueId) {
                tgt = SquigLinkCrawler.fetchMeasurementCurve(activeTargetModel)
                if (tgt == null) failed = true
                if (state.targetModel?.uniqueId == activeTargetModel.uniqueId) targetCurve = tgt
            }
            if (failed) {
                curvesError = "Couldn't load measurement curves."
            } else if (activeSourceModel != null && activeTargetModel != null && src != null && tgt != null) {
                val current = state
                if (current.sourceModel?.uniqueId == activeSourceModel.uniqueId &&
                    current.targetModel?.uniqueId == activeTargetModel.uniqueId &&
                    current.bands.isEmpty() &&
                    current.deltaCurve.isEmpty()
                ) {
                    state = EarmaginationEngine.computeFromCurves(
                        sourceModel = activeSourceModel,
                        targetModel = activeTargetModel,
                        sourceCurve = src,
                        targetCurve = tgt,
                        sampleRate = sampleRate,
                        enabled = false,
                    )
                }
            }
            curvesLoading = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            curvesError = e.message?.takeIf { it.isNotBlank() } ?: "Couldn't load measurement curves."
            curvesLoading = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("earmagination_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = adaptive.horizontalPadding, vertical = HigSpacing.x1),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                Box(
                    modifier = Modifier
                        .size(HigSpacing.minTouch)
                        .clip(CircleShape)
                        .higPressable(onClick = onBack, role = Role.Button, pressedScale = 0.94f)
                        .testTag("earmagination_back"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.label,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Earmagination",
                        style = HigType.title2,
                        color = colors.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Hear one model as another",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val useSingleScroll = adaptive.isTinyScreen || adaptive.heightDp < 660.dp
            val upperSection: @Composable (Modifier, androidx.compose.ui.unit.Dp?) -> Unit = { sectionMod, graphHeight ->
                Column(
                    modifier = sectionMod
                        .fillMaxWidth()
                        .padding(horizontal = adaptive.horizontalPadding),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = HigSpacing.x6)
                                .higLiquidGlass(LiquidGlassStyle.NavPill, CircleShape)
                                .higPressable(
                                    onClick = { databaseMenuOpen = true },
                                    role = Role.Button,
                                    pressedScale = 0.985f,
                                )
                                .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1)
                                .testTag("earmagination_database_dropdown"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Reviewer database",
                                    style = HigType.caption2,
                                    color = colors.secondaryLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = selectedDb?.displayName ?: "Choose database",
                                    style = HigType.footnote.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                tint = colors.secondaryLabel,
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        HigPopoverMenu(
                            expanded = databaseMenuOpen,
                            onDismissRequest = { databaseMenuOpen = false },
                        ) {
                            Column(
                                modifier = Modifier
                                    .heightIn(max = 300.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                reviewers.forEachIndexed { index, site ->
                                    val isSelected = selectedDb?.let {
                                        EarmaginationEngine.isSameDatabase(it, site)
                                    } == true
                                    HigMenuItem(
                                        title = site.displayName,
                                        onClick = {
                                            databaseMenuOpen = false
                                            applySelection { EarmaginationEngine.selectDatabase(state, site) }
                                        },
                                        checked = isSelected,
                                        showDivider = index < reviewers.lastIndex,
                                    )
                                }
                            }
                        }
                    }

                    EarmaginationGraphCard(
                        sourceModel = state.sourceModel,
                        targetModel = state.targetModel,
                        sourceCurve = sourceCurve,
                        targetCurve = targetCurve,
                        loading = curvesLoading,
                        error = curvesError,
                        onRetry = { curveReloadKey++ },
                        modifier = (if (graphHeight != null) Modifier.height(graphHeight) else Modifier.weight(1f))
                            .fillMaxWidth()
                            .testTag("earmagination_graph_card"),
                    )
                }
            }

            val lowerSection: @Composable (Modifier) -> Unit = { sectionMod ->
                Column(
                    modifier = sectionMod
                        .fillMaxWidth()
                        .padding(top = HigSpacing.x2, bottom = HigSpacing.x3),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                ) {
                HigListSection(
                    header = "Models",
                    footer = selectedDb?.let { "Both models are locked to ${it.displayName}." }
                        ?: "Choose a reviewer database first.",
                ) {
                    HigListRow(
                        title = "1. Your IEM / Headphone",
                        subtitle = state.sourceModel?.displayLabel ?: "Choose your model",
                        leadingIcon = Icons.Outlined.Headphones,
                        leadingTint = MaterialTheme.colorScheme.primary,
                        showChevron = true,
                        onClick = if (selectedDb != null) {
                            { pickerRole = PickerRole.SOURCE }
                        } else null,
                        modifier = Modifier.testTag("earmagination_step_1"),
                    )
                    HigListRow(
                        title = "2. Hear as",
                        subtitle = state.targetModel?.displayLabel ?: "Choose the target model",
                        leadingIcon = Icons.Outlined.GraphicEq,
                        leadingTint = EarmaginationTargetIconBg,
                        showChevron = true,
                        showDivider = false,
                        onClick = if (selectedDb != null) {
                            { pickerRole = PickerRole.TARGET }
                        } else null,
                        modifier = Modifier.testTag("earmagination_step_2"),
                    )
                }

                HigListSection(header = "Preamp") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1 + HigSpacing.half),
                        verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Headroom",
                                    style = HigType.body,
                                    color = colors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = when {
                                        curvesLoading && state.sourceModel != null && state.targetModel != null -> "Computing EQ…"
                                        sameModel -> "Same model — no EQ needed"
                                        !dspReady -> "Choose both models first"
                                        state.enabled -> "Auto keeps peaks below 0 dBFS"
                                        else -> "Adjust or reset auto headroom"
                                    },
                                    style = HigType.footnote,
                                    color = colors.secondaryLabel,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val preampText = if (abs(sliderValue) < 0.05f) {
                                "0.0 dB"
                            } else {
                                String.format(Locale.US, "%+.1f dB", sliderValue)
                            }
                            NumericReadout(
                                text = preampText,
                                style = MonoMdStyle,
                                color = if (state.enabled) MaterialTheme.colorScheme.primary else colors.label,
                                modifier = Modifier.testTag("earmagination_preamp_value"),
                            )
                            HigButton(
                                text = "Auto",
                                onClick = {
                                    val current = state
                                    val next = EarmaginationEngine.resetAutoPreamp(current, sampleRate)
                                    sliderValue = next.preampDb
                                    if (next != current) {
                                        state = next
                                        if (current.enabled) onStateChange(next)
                                    }
                                },
                                enabled = dspReady,
                                style = HigButtonStyle.Tinted,
                                size = HigButtonSize.Small,
                                modifier = Modifier
                                    .heightIn(min = HigSpacing.minTouch)
                                    .testTag("earmagination_auto_preamp_button"),
                            )
                        }
                        Slider(
                            value = sliderValue.coerceIn(-PeqEngine.MAX_UI_GAIN_DB, PeqEngine.MAX_UI_GAIN_DB),
                            onValueChange = { raw ->
                                val snapped = (hapticDetent.snap(raw) * 10f).roundToInt() / 10f
                                sliderValue = snapped.coerceIn(-PeqEngine.MAX_UI_GAIN_DB, PeqEngine.MAX_UI_GAIN_DB)
                            },
                            onValueChangeFinished = {
                                hapticDetent.release()
                                commitPreampIfChanged()
                            },
                            enabled = dspReady,
                            valueRange = -PeqEngine.MAX_UI_GAIN_DB..PeqEngine.MAX_UI_GAIN_DB,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = colors.fill,
                                activeTickColor = Color.Transparent,
                                inactiveTickColor = Color.Transparent,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("earmagination_preamp_slider"),
                        )
                    }
                }

                HigListSection(
                    header = "Playback",
                    footer = if (state.enabled) {
                        "Bit-perfect playback is off while Earmagination is on."
                    } else {
                        "Turning on applies DSP and stops bit-perfect playback."
                    },
                    modifier = Modifier.testTag("earmagination_active_section"),
                ) {
                    HigToggleRow(
                        title = "Earmagination active",
                        subtitle = when {
                            state.enabled -> "On · ${state.targetModel?.displayLabel ?: "Target"}"
                            curvesLoading && state.sourceModel != null && state.targetModel != null -> "Loading curves…"
                            sameModel -> "Same model — no EQ needed"
                            dspReady -> "Tap to apply target sound"
                            else -> "Pick both models first"
                        },
                        checked = state.enabled,
                        enabled = dspReady,
                        leadingIcon = Icons.Outlined.GraphicEq,
                        leadingTint = if (state.enabled) MaterialTheme.colorScheme.primary else colors.secondaryLabel,
                        showDivider = false,
                        onCheckedChange = { want ->
                            if (want) {
                                if (!dspReady) return@HigToggleRow
                                val candidate = EarmaginationEngine.setEnabled(state, true)
                                if (candidate.requiresBitPerfectWarning) {
                                    pendingEnableState = candidate
                                    showWarningDialog = true
                                } else {
                                    state = candidate
                                    onStateChange(candidate)
                                }
                            } else {
                                val candidate = EarmaginationEngine.setEnabled(state, false)
                                state = candidate
                                onStateChange(candidate)
                            }
                        },
                        modifier = Modifier.testTag("earmagination_active_toggle"),
                    )
                }
                }
            }

            if (useSingleScroll) {
                val compactGraphHeight = (adaptive.heightDp * 0.42f).coerceIn(160.dp, 240.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    upperSection(Modifier, compactGraphHeight)
                    lowerSection(Modifier)
                }
            } else {
                upperSection(Modifier.weight(0.52f), null)
                lowerSection(
                    Modifier
                        .weight(0.48f)
                        .verticalScroll(rememberScrollState()),
                )
            }
        }
    }

    if (showWarningDialog) {
        HigAlertDialog(
            onDismissRequest = {
                showWarningDialog = false
                pendingEnableState = null
            },
            modifier = Modifier.testTag("earmagination_bitperfect_warning"),
            title = {
                Text(
                    text = "Apply Earmagination?",
                    style = HigType.headline,
                    color = colors.label,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                    Text(
                        text = "Earmagination applies DSP, so playback will no longer be bit-perfect while it is on.",
                        style = HigType.subheadline,
                        color = colors.label,
                    )
                    Text(
                        text = "The target sound is a rough rendition based on measurements, not a 100% recreation of the target IEM or headphone.",
                        style = HigType.subheadline,
                        color = colors.secondaryLabel,
                    )
                }
            },
            dismissButton = {
                HigButton(
                    text = "Cancel",
                    onClick = {
                        showWarningDialog = false
                        pendingEnableState = null
                    },
                    style = HigButtonStyle.Gray,
                    size = HigButtonSize.Medium,
                    modifier = Modifier.heightIn(min = HigSpacing.minTouch),
                )
            },
            confirmButton = {
                HigButton(
                    text = "Apply",
                    onClick = {
                        val next = pendingEnableState ?: EarmaginationEngine.setEnabled(state, true)
                        state = next
                        onStateChange(next)
                        showWarningDialog = false
                        pendingEnableState = null
                    },
                    style = HigButtonStyle.Filled,
                    size = HigButtonSize.Medium,
                    modifier = Modifier
                        .heightIn(min = HigSpacing.minTouch)
                        .testTag("earmagination_warning_confirm"),
                )
            },
        )
    }

    val role = pickerRole
    if (role != null && selectedDb != null) {
        EarmaginationModelPickerSheet(
            role = role,
            reviewerDatabase = selectedDb,
            models = models,
            loading = modelsLoading,
            error = modelsError,
            selectedModel = if (role == PickerRole.SOURCE) state.sourceModel else state.targetModel,
            onSelect = { entry ->
                applySelection {
                    if (role == PickerRole.SOURCE) {
                        EarmaginationEngine.selectSourceModel(state, entry)
                    } else {
                        EarmaginationEngine.selectTargetModel(state, entry)
                    }
                }
                pickerRole = null
            },
            onRetry = { modelsReloadKey++ },
            onDismiss = { pickerRole = null },
            maxListHeight = (adaptive.heightDp * 0.45f).coerceIn(200.dp, 420.dp),
        )
    }
}

@Composable
private fun EarmaginationGraphCard(
    sourceModel: SquigPhoneEntry?,
    targetModel: SquigPhoneEntry?,
    sourceCurve: SquigFrCurve?,
    targetCurve: SquigFrCurve?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = rememberHigColors()
    val cardShape = remember { ContinuousRoundedShape(HigRadius.sheet) }
    val overlayShape = remember { ContinuousRoundedShape(HigRadius.control) }
    val sourceColor = MaterialTheme.colorScheme.primary
    val targetColor = if (colors.isDark) EarmaginationTargetCurveDark else EarmaginationTargetCurveLight
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)
    val zeroLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.68f)

    Column(
        modifier = modifier
            .higMaterial(HigMaterial.Regular, cardShape)
            .padding(horizontal = HigSpacing.x1 + HigSpacing.half, vertical = HigSpacing.x1 + HigSpacing.half),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.half + 2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            GraphLegendChip(
                color = sourceColor,
                label = sourceModel?.displayLabel ?: "Source",
                modifier = Modifier.weight(1f),
            )
            GraphLegendChip(
                color = targetColor,
                label = targetModel?.displayLabel ?: "Target",
                modifier = Modifier.weight(1f),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(ContinuousRoundedShape(HigRadius.control)),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas

                val minHz = 20.0
                val maxHz = 20_000.0
                val logMin = ln(minHz)
                val logMax = ln(maxHz)
                val maxDb = 20f
                val midY = h * 0.5f

                fun xFor(freqHz: Float): Float {
                    val clamped = freqHz.coerceIn(minHz.toFloat(), maxHz.toFloat())
                    val t = ((ln(clamped.toDouble()) - logMin) / (logMax - logMin)).toFloat()
                    return t * w
                }

                fun yFor(db: Float): Float = midY - (db / maxDb) * midY

                for (dbLine in -20..20 step 5) {
                    val y = yFor(dbLine.toFloat())
                    drawLine(
                        color = if (dbLine == 0) zeroLineColor else gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = if (dbLine == 0) 1.5f else 1f,
                    )
                }

                val freqs = floatArrayOf(20f, 50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f, 20000f)
                for (freq in freqs) {
                    val x = xFor(freq)
                    drawLine(
                        color = if (freq == 1000f) zeroLineColor else gridColor,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = if (freq == 1000f) 1.3f else 1f,
                    )
                }

                fun drawFrCurve(curve: SquigFrCurve, color: Color) {
                    if (curve.points.size < 2) return
                    val path = Path()
                    val steps = 160
                    for (i in 0..steps) {
                        val t = i.toDouble() / steps.toDouble()
                        val freq = exp(logMin + (logMax - logMin) * t).toFloat()
                        val db = SquigAutoEq.interpolateDb(curve.points, freq)
                        val x = xFor(freq)
                        val y = yFor(db)
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(
                            width = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                sourceCurve?.let { drawFrCurve(it, sourceColor) }
                targetCurve?.let { drawFrCurve(it, targetColor) }
            }

            when {
                loading -> Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(overlayShape)
                        .background(colors.secondaryGroupedBackground.copy(alpha = if (sourceCurve != null || targetCurve != null) 0.9f else 0f))
                        .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "Loading curves…",
                        style = HigType.caption1,
                        color = colors.secondaryLabel,
                    )
                }

                error != null -> Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = HigSpacing.x2)
                        .clip(overlayShape)
                        .background(colors.secondaryGroupedBackground.copy(alpha = if (sourceCurve != null || targetCurve != null) 0.92f else 0f))
                        .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    Text(
                        text = error,
                        style = HigType.caption1,
                        color = colors.secondaryLabel,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    HigButton(
                        text = "Retry",
                        onClick = onRetry,
                        style = HigButtonStyle.Gray,
                        size = HigButtonSize.Small,
                        modifier = Modifier.heightIn(min = HigSpacing.minTouch),
                    )
                }

                sourceCurve == null && targetCurve == null -> Text(
                    text = "Pick both models to see their curves",
                    style = HigType.caption1,
                    color = colors.secondaryLabel,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = HigSpacing.x2),
                )
            }

            if (sourceCurve != null || targetCurve != null) {
                Text(
                    text = "+20",
                    style = MonoSmStyle,
                    color = colors.tertiaryLabel,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = HigSpacing.half, top = 2.dp),
                )
                Text(
                    text = "0",
                    style = MonoSmStyle,
                    color = colors.tertiaryLabel,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = HigSpacing.half),
                )
                Text(
                    text = "−20",
                    style = MonoSmStyle,
                    color = colors.tertiaryLabel,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = HigSpacing.half, bottom = 2.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("20", "100", "1k", "10k", "20k").forEach { label ->
                Text(
                    text = label,
                    style = MonoSmStyle,
                    color = colors.tertiaryLabel,
                )
            }
        }
    }
}

@Composable
private fun GraphLegendChip(
    color: Color,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = rememberHigColors()
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color = color, shape = CircleShape),
        )
        Text(
            text = label,
            style = HigType.caption1.copy(fontWeight = FontWeight.Medium),
            color = colors.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EarmaginationModelPickerSheet(
    role: PickerRole,
    reviewerDatabase: SquigReviewerSite,
    models: List<SquigPhoneEntry>,
    loading: Boolean,
    error: String?,
    selectedModel: SquigPhoneEntry?,
    onSelect: (SquigPhoneEntry) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    maxListHeight: Dp,
) {
    val colors = rememberHigColors()
    var query by remember(reviewerDatabase, role) { mutableStateOf("") }
    val filtered = remember(models, reviewerDatabase, query) {
        EarmaginationEngine.filterModelsForDatabase(reviewerDatabase, models, query)
    }

    HigSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = HigSpacing.x2 + HigSpacing.half)
                .padding(bottom = HigSpacing.x2)
                .testTag("earmagination_model_picker"),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1 + 2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (role == PickerRole.SOURCE) "Your IEM / Headphone" else "Hear as",
                        style = HigType.title3,
                        color = colors.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Locked to ${reviewerDatabase.displayName}",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(HigSpacing.minTouch)
                        .clip(CircleShape)
                        .higPressable(onClick = onDismiss, role = Role.Button, pressedScale = 0.94f),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close",
                        tint = colors.label,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(
                        text = "Search models",
                        style = HigType.callout,
                        color = colors.secondaryLabel,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = colors.secondaryLabel,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = if (query.isNotBlank()) {
                    {
                        Box(
                            modifier = Modifier
                                .size(HigSpacing.minTouch)
                                .clip(CircleShape)
                                .higPressable(onClick = { query = "" }, role = Role.Button, pressedScale = 0.94f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Clear search",
                                tint = colors.secondaryLabel,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                } else null,
                singleLine = true,
                shape = ContinuousRoundedShape(HigRadius.control),
                textStyle = HigType.callout.copy(color = colors.label),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("earmagination_model_search"),
            )

            when {
                loading -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = HigSpacing.x3),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(HigSpacing.x1 + 2.dp))
                    Text(
                        text = "Loading models…",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                    )
                }

                error != null -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = HigSpacing.x2),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1 + 2.dp),
                ) {
                    Text(
                        text = error,
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                        textAlign = TextAlign.Center,
                    )
                    HigButton(
                        text = "Retry",
                        onClick = onRetry,
                        style = HigButtonStyle.Gray,
                        size = HigButtonSize.Small,
                        modifier = Modifier.heightIn(min = HigSpacing.minTouch),
                    )
                }

                filtered.isEmpty() -> Text(
                    text = if (query.isBlank()) {
                        "No models in this database."
                    } else {
                        "No models match \"${query.trim()}\"."
                    },
                    style = HigType.footnote,
                    color = colors.secondaryLabel,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = HigSpacing.x3),
                )

                else -> LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxListHeight),
                ) {
                    itemsIndexed(filtered, key = { _, entry -> entry.uniqueId }) { index, entry ->
                        HigSelectRow(
                            title = entry.displayLabel,
                            selected = selectedModel?.uniqueId == entry.uniqueId,
                            onClick = { onSelect(entry) },
                            showDivider = index < filtered.lastIndex,
                            modifier = Modifier.testTag("earmagination_model_option"),
                        )
                    }
                }
            }
        }
    }
}
