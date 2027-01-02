package app.dazzit.player.ui.screens
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material3.FilterChip

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.FrPoint
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.SquigAutoEq
import app.dazzit.player.core.dsp.SquigAutoEqParams
import app.dazzit.player.core.dsp.SquigFrCurve
import app.dazzit.player.core.dsp.SquigLinkCrawler
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private enum class SquigPanelTab(val label: String) {
    MODELS("Models"),
    TARGETS("Targets"),
    EQUALIZER("AutoEQ"),
}

/**
 * Interactive logarithmic FR graph replicating squig.link's visual hierarchy:
 * - Measurement curve: bold high-contrast cyan primary line
 * - Target curve: bold high-contrast warm amber primary line
 * - PEQ / AutoEQ curve: intentionally faded translucent line (~34% alpha) so it previews EQ
 *   without cluttering the two primary measurement/target lines.
 */
@Composable
fun SquigFrGraphCard(
    measurement: SquigFrCurve?,
    target: SquigFrCurve?,
    peqPreset: PeqPreset,
    peqEnabled: Boolean,
    sampleRate: Int,
    fullExtendedRange: Boolean,
    onToggleExtendedRange: () -> Unit,
    modifier: Modifier = Modifier,
    view: SquigViewport = remember { SquigViewport() },
    curves: List<SquigFrCurve> = listOfNotNull(measurement, target),
    onActivate: (SquigFrCurve) -> Unit = {},
    onRemove: (SquigFrCurve) -> Unit = {},
) {
    val minHz = view.frequency(0f, fullExtendedRange)
    val maxHz = view.frequency(1f, fullExtendedRange)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.36f)
    val lines = rememberGraphLines(curves)
    val fadedPeqColor = lines.colors[0].copy(alpha = if (peqEnabled) .52f else .24f)
    val compensatedGhostColor = lines.colors[1].copy(alpha = .82f)

    val compensatedPoints: List<FrPoint> = remember(measurement, peqPreset, sampleRate) {
        if (measurement != null && PeqEngine.changesAudio(peqPreset)) {
            SquigAutoEq.compensatedCurvePoints(
                measurement = measurement,
                preset = peqPreset,
                sampleRate = sampleRate,
                minFreqHz = 1f,
                maxFreqHz = 28000f,
                steps = 512,
            )
        } else {
            emptyList()
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.52f), RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("squig_fr_graph_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "SQUIG.LINK GRAPH PREVIEW",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = if (fullExtendedRange) "1 Hz – 28 kHz, ±20 dB" else "20 Hz – 20 kHz, ±20 dB",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onToggleExtendedRange)
                    .testTag("squig_graph_range_toggle"),
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            ) {
                Text(
                    text = if (fullExtendedRange) "1Hz–28k" else "20Hz–20k",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.wrapContentSize().padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(188.dp).clipToBounds().graphPinch(view),
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val logMin = ln(minHz.toDouble())
            val logMax = ln(maxHz.toDouble())
            val spanDb = 20f / view.y
            val midY = h * 0.5f

            fun freqToX(freqHz: Float): Float {
                val clamped = freqHz.coerceIn(minHz, maxHz)
                val t = ((ln(clamped.toDouble()) - logMin) / (logMax - logMin)).toFloat()
                return (t * w).coerceIn(0f, w)
            }

            fun dbToY(db: Float): Float {
                return midY - (db - view.center) / spanDb * midY
            }

            // Horizontal dB lines (-15, -10, -5, 0, +5, +10, +15 dB)
            for (dbStep in -200..200 step (if (spanDb < 8f) 1 else if (spanDb < 40f) 5 else 10)) {
                val y = dbToY(dbStep.toFloat())
                if (y !in 0f..h) continue
                drawLine(
                    color = if (dbStep == 0) gridColor.copy(alpha = 0.72f) else gridColor.copy(alpha = 0.30f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = if (dbStep == 0) 1.5f else 1f,
                )
            }

            // Logarithmic frequency grid lines
            val verticalFreqs = if (fullExtendedRange) {
                floatArrayOf(1f, 5f, 10f, 20f, 50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10_000f, 20_000f, 28_000f)
            } else {
                floatArrayOf(20f, 50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10_000f, 20_000f)
            }
            for (f in verticalFreqs) {
                if (f !in minHz..maxHz) continue
                val x = freqToX(f)
                drawLine(
                    color = if (f == 1000f) gridColor.copy(alpha = 0.65f) else gridColor.copy(alpha = 0.28f),
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = if (f == 1000f) 1.3f else 0.9f,
                )
            }

            fun buildCurvePath(points: List<FrPoint>): Path {
                val offset = SquigAutoEq.interpolateDb(points, view.hz)
                val p = Path()
                val steps = 140
                for (i in 0..steps) {
                    val t = i.toDouble() / steps.toDouble()
                    val freq = kotlin.math.exp(logMin + (logMax - logMin) * t).toFloat()
                    val db = SquigAutoEq.interpolateDb(points, freq) - offset
                    val x = freqToX(freq)
                    val y = dbToY(db)
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                return p
            }

            // 1) Faded PEQ EQ curve line (never clutters the 2 main measurement/target lines)
            if (lines.shown[0]) {
                val eqPath = Path()
                val steps = 140
                val displayPreset = peqPreset.copy(preampDb = 0f)
                for (i in 0..steps) {
                    val t = i.toDouble() / steps.toDouble()
                    val freq = kotlin.math.exp(logMin + (logMax - logMin) * t).toFloat()
                    val db = PeqEngine.responseDb(displayPreset, sampleRate, freq)
                    val x = freqToX(freq)
                    val y = dbToY(db)
                    if (i == 0) eqPath.moveTo(x, y) else eqPath.lineTo(x, y)
                }
                drawPath(
                    path = eqPath,
                    color = fadedPeqColor,
                    style = Stroke(
                        width = 2.4f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f),
                    ),
                )
            }

            // 2) Subtle EQ'd result ghost when both measurement & PEQ are active
            if (lines.shown[1] && compensatedPoints.isNotEmpty()) {
                drawPath(
                    path = buildCurvePath(compensatedPoints),
                    color = compensatedGhostColor,
                    style = Stroke(width = 2.0f, cap = StrokeCap.Round),
                )
            }

            curves.forEachIndexed { index, curve ->
                val slot = index + 2
                if (lines.shown[slot] && curve.points.size >= 2) {
                    val type = lines.styles[slot]
                    val effect = when (type) {
                        1 -> PathEffect.dashPathEffect(floatArrayOf(1f, 9f))
                        2 -> PathEffect.dashPathEffect(floatArrayOf(16f, 9f))
                        else -> null
                    }
                    drawPath(buildCurvePath(curve.points), lines.colors[slot],
                        alpha = if (type == 3) .36f else 1f,
                        style = Stroke(width = 3.4f, cap = StrokeCap.Round, pathEffect = effect))
                }
            }
        }

        // Frequency axis labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val labels = (0..4).map {
                val freq = view.frequency(it * .25f, fullExtendedRange)
                if (freq >= 1000) "%.2fk".format(freq / 1000) else "%.1f".format(freq)
            }
            labels.forEach { label ->
                Text(label, style = MonoSmStyle, color = MaterialTheme.colorScheme.outline)
            }
        }

        Text("%.1f … %.1f dB, %.1f Hz at %.1f dB".format(
            view.db + view.center - 20f / view.y, view.db + view.center + 20f / view.y,
            view.hz, view.db), style = MonoSmStyle)
        // Legend row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GraphLineOptions(lines)
            ViewportOptions(view)
            curves.forEachIndexed { index, curve ->
                val active = curve == measurement || curve == target
                FilterChip(selected = active, onClick = { onActivate(curve) }, label = {
                    SquigLegendChip(lines.colors[index + 2], lines.names[index + 2],
                        if (lines.shown[index + 2]) 1f else .38f)
                }, trailingIcon = {
                    IconButton(onClick = { onRemove(curve) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Remove " + curve.name)
                    }
                })
            }
            if (lines.shown[0]) SquigLegendChip(fadedPeqColor, "PEQ", .85f)
            if (lines.shown[1] && compensatedPoints.isNotEmpty()) SquigLegendChip(compensatedGhostColor, "Result", 1f)
        }
    measurement?.let {
        Text(it.sourceLabel, modifier = Modifier.align(Alignment.End), style = MonoSmStyle)
    }
    }
}

@Composable
private fun SquigLegendChip(
    color: Color,
    label: String,
    alpha: Float,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = alpha)),
        )
        Text(
            text = label,
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Full Squig.link Studio card embedded in Dazzit's PEQ tab:
 * - Searches cached reviewer catalogs and loads the selected measurement or target.
 * - Previews Measurements & Targets on [SquigFrGraphCard] with faded PEQ overlay.
 * - Runs AutoEQ initialized to squig.link defaults (expandable up to 64 bands & 1 Hz – 28 kHz)
 *   and imports directly into Dazzit's active PEQ preset.
 */
@Composable
fun SquigLinkStudioCard(
    currentPreset: PeqPreset,
    eqEnabled: Boolean,
    sampleRate: Int,
    onApplyPreset: (PeqPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    var panelTab by remember { mutableStateOf(SquigPanelTab.MODELS) }
    val viewport = remember { SquigViewport() }
    var fullRangeGraph by remember { mutableStateOf(false) }
    val comparison: SquigComparison = androidx.lifecycle.viewmodel.compose.viewModel()
    val curves = comparison.curves
    val selectedMeasurement = comparison.measurement
    val selectedTarget = comparison.target
    fun activate(c: SquigFrCurve) = comparison.activate(c)
    fun add(c: SquigFrCurve) = comparison.add(c)
    fun remove(c: SquigFrCurve) = comparison.remove(c)
    fun useTarget(curve: SquigFrCurve) {
        add(curve)
        activate(curve)
    }
    var picker by remember { mutableStateOf<SquigPicker?>(null) }
    picker?.let { SquigCatalogSheet(it, comparison) { picker = null } }
    var autoEqParams by remember { mutableStateOf(SquigAutoEqParams.squigDefaults()) }
    var statusMessage by remember(selectedMeasurement, selectedTarget, autoEqParams) { mutableStateOf("") }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1) Interactive Squig.link Graph Preview (Measurement + Target + Faded PEQ)
        SquigFrGraphCard(
            measurement = selectedMeasurement,
            target = selectedTarget,
            peqPreset = currentPreset,
            peqEnabled = eqEnabled,
            sampleRate = sampleRate,
            fullExtendedRange = fullRangeGraph,
            onToggleExtendedRange = { fullRangeGraph = !fullRangeGraph },
            view = viewport,
            curves = curves,
            onActivate = ::activate,
            onRemove = ::remove,
        )
        if (curves.isNotEmpty()) {
            for (isTarget in listOf(false, true)) {
                val group = curves.filter { it.isTarget == isTarget }
                if (group.isEmpty()) continue
                Text(if (isTarget) "Added targets" else "Added graphs", style = MaterialTheme.typography.labelLarge)
                group.forEach { curve ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = curve == selectedMeasurement || curve == selectedTarget,
                            onClick = { activate(curve) },
                            modifier = Modifier.weight(1f),
                            label = { Text("${curve.name}, ${curve.sourceLabel}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        )
                        if (curve.isModel && curve != selectedMeasurement) {
                            TextButton(
                                onClick = {
                                    comparison.selectModel(curve, asTarget = !curve.isTarget)
                                },
                                modifier = Modifier.testTag("squig_switch_role_${curve.id}"),
                            ) { Text(if (curve.isTarget) "Use as source" else "Use as target") }
                        }
                        IconButton(onClick = { remove(curve) }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Remove " + curve.name)
                        }
                    }
                }
            }
        }
        LocalCurves(onSelect = ::add, onRemove = { id -> curves.firstOrNull { it.id == id }?.let(::remove) })

        // 2) Squig.link Drawer Panel (Models / Targets / AutoEQ)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("squig_studio_panel"),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "squig.link Studio",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }

                // Squig.link sub-tab bar (Models | Targets | AutoEQ)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SquigPanelTab.entries.forEach { tab ->
                        val selected = panelTab == tab
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { panelTab = tab }
                                .testTag("squig_tab_${tab.name.lowercase(Locale.US)}"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                },
                            ),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }

                when (panelTab) {
                    SquigPanelTab.MODELS -> {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth().testTag("squig_browse_models"),
                            onClick = { picker = SquigPicker.SOURCE },
                        ) {
                            Icon(Icons.Outlined.Search, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Browse IEMs and headphones")
                        }
                        selectedMeasurement?.let { Text("Source: ${it.name}, ${it.sourceLabel}") }
                    }

                    SquigPanelTab.TARGETS -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth().testTag("squig_target_models"),
                                onClick = { picker = SquigPicker.MODEL_TARGET },
                            ) { Text("Use an IEM model as target") }
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth().testTag("squig_target_curves"),
                                onClick = { picker = SquigPicker.TARGET },
                            ) { Text("Browse target curves") }
                            selectedTarget?.let { current ->
                                TextButton(onClick = { remove(current) }) {
                                    Text("Clear ${current.name}, ${current.sourceLabel}")
                                }
                            }
                            Text("Built-in targets", style = MaterialTheme.typography.labelLarge)
                            SquigLinkCrawler.builtInTargets.forEach { target ->
                                val isSelected = selectedTarget == target
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { useTarget(target) }
                                        .testTag("squig_target_${target.id}"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                    border = BorderStroke(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = target.name,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            )
                                            Text(
                                                text = target.sourceLabel,
                                                style = MonoSmStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (!isSelected) TextButton(onClick = { useTarget(target) }) { Text("Add") }
                                        if (isSelected) {
                                            Icon(
                                                Icons.Outlined.Check,
                                                contentDescription = "Selected target",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SquigPanelTab.EQUALIZER -> {
                        // Squig.link AutoEQ configuration panel (initialized to squig.link defaults, expandable to 64 bands & 1Hz-28kHz)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "AutoEQ Parameters",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                                TextButton(
                                    onClick = { autoEqParams = SquigAutoEqParams.squigDefaults() },
                                    modifier = Modifier.testTag("squig_autoeq_reset_defaults"),
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Squig Defaults")
                                }
                            }

                            selectedMeasurement?.let { Text("Source: ${it.name}, ${it.sourceLabel}") }
                            selectedTarget?.let { Text("Target: ${it.name}, ${it.sourceLabel}") }

                            // Max Bands (default 10, max 64)
                            SquigParamSliderRow(
                                label = "Filter Bands",
                                valueText = "${autoEqParams.bandCount} of ${PeqEngine.MAX_BANDS}",
                                numericText = autoEqParams.bandCount.toString(),
                                unitLabel = "/ ${PeqEngine.MAX_BANDS}",
                                isInteger = true,
                                value = autoEqParams.bandCount.toFloat(),
                                range = 1f..PeqEngine.MAX_BANDS.toFloat(),
                                onChange = {
                                    autoEqParams = autoEqParams.copy(bandCount = it.roundToInt()).clamped()
                                },
                                tag = "squig_autoeq_bands_slider",
                            )

                            // Min Frequency (default 20 Hz, min 1 Hz)
                            SquigParamSliderRow(
                                label = "Min Frequency",
                                valueText = "${autoEqParams.minFreqHz.roundToInt()} Hz",
                                numericText = autoEqParams.minFreqHz.roundToInt().toString(),
                                unitLabel = "Hz",
                                isInteger = true,
                                value = (ln(autoEqParams.minFreqHz.coerceIn(1f, 2000f)) / ln(2000f)).coerceIn(0f, 1f),
                                range = 0f..1f,
                                onChange = { t ->
                                    val hz = 1f * 2000f.pow(t)
                                    autoEqParams = autoEqParams.copy(minFreqHz = hz).clamped()
                                },
                                onNumericCommit = { hz ->
                                    autoEqParams = autoEqParams.copy(minFreqHz = hz.coerceIn(1f, 2000f)).clamped()
                                },
                                tag = "squig_autoeq_min_freq_slider",
                            )

                            // Max Frequency (default 10,000 Hz, max 28,000 Hz)
                            SquigParamSliderRow(
                                label = "Max Frequency",
                                valueText = "${autoEqParams.maxFreqHz.roundToInt()} Hz",
                                numericText = autoEqParams.maxFreqHz.roundToInt().toString(),
                                unitLabel = "Hz",
                                isInteger = true,
                                value = (ln(autoEqParams.maxFreqHz.coerceIn(100f, 28_000f) / 100f) / ln(28_000f / 100f)).coerceIn(0f, 1f),
                                range = 0f..1f,
                                onChange = { t ->
                                    val hz = 100f * (28_000f / 100f).pow(t)
                                    autoEqParams = autoEqParams.copy(maxFreqHz = hz).clamped()
                                },
                                onNumericCommit = { hz ->
                                    autoEqParams = autoEqParams.copy(maxFreqHz = hz.coerceIn(100f, 28_000f)).clamped()
                                },
                                tag = "squig_autoeq_max_freq_slider",
                            )

                            // Max Gain (default 12 dB, max 30 dB)
                            SquigParamSliderRow(
                                label = "Gain Limit (±)",
                                valueText = String.format(Locale.US, "±%.1f dB", autoEqParams.maxGainDb),
                                numericText = String.format(Locale.US, "%.1f", autoEqParams.maxGainDb),
                                unitLabel = "dB",
                                value = autoEqParams.maxGainDb,
                                range = 1f..PeqEngine.MAX_UI_GAIN_DB,
                                onChange = { g ->
                                    autoEqParams = autoEqParams.copy(minGainDb = -g, maxGainDb = g).clamped()
                                },
                                onNumericCommit = { g ->
                                    val clamped = g.coerceIn(1f, PeqEngine.MAX_UI_GAIN_DB)
                                    autoEqParams = autoEqParams.copy(minGainDb = -clamped, maxGainDb = clamped).clamped()
                                },
                                tag = "squig_autoeq_gain_slider",
                            )

                            // Max Q (default 5.0, max 40.0)
                            SquigParamSliderRow(
                                label = "Max Q Factor",
                                valueText = String.format(Locale.US, "%.2f (min %.2f)", autoEqParams.maxQ, autoEqParams.minQ),
                                numericText = String.format(Locale.US, "%.2f", autoEqParams.maxQ),
                                unitLabel = "Q",
                                value = autoEqParams.maxQ,
                                range = 0.5f..PeqEngine.MAX_Q,
                                onChange = { q ->
                                    autoEqParams = autoEqParams.copy(maxQ = q).clamped()
                                },
                                onNumericCommit = { q ->
                                    autoEqParams = autoEqParams.copy(maxQ = q.coerceIn(0.5f, PeqEngine.MAX_Q)).clamped()
                                },
                                tag = "squig_autoeq_max_q_slider",
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Include shelves", style = MaterialTheme.typography.bodySmall)
                                app.dazzit.player.ui.hig.HigSwitch(
                                    checked = autoEqParams.useBassShelf || autoEqParams.useTrebleShelf,
                                    onCheckedChange = { enabled ->
                                        autoEqParams = autoEqParams.copy(
                                            useBassShelf = enabled,
                                            useTrebleShelf = enabled,
                                        )
                                    },
                                    modifier = Modifier.testTag("squig_autoeq_shelves_switch"),
                                )
                            }

                            if (statusMessage.isNotEmpty()) Text(statusMessage)
                            Button(
                                onClick = {
                                    val meas = selectedMeasurement?.aligned(viewport.hz)
                                    val goal = selectedTarget?.aligned(viewport.hz)
                                    if (meas != null && goal != null) {
                                        val solved = SquigAutoEq.solveAutoEq(
                                            measurement = meas,
                                            target = goal,
                                            params = autoEqParams,
                                            sampleRate = sampleRate,
                                        )
                                        onApplyPreset(solved)
                                        statusMessage = "AutoEQ applied (${solved.bands.size} bands, preamp ${String.format(Locale.US, "%.1f", solved.preampDb)} dB)"
                                    } else {
                                        statusMessage = "Select a headphone measurement in Models first."
                                    }
                                },
                                enabled = selectedMeasurement != null && selectedTarget != null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("squig_run_autoeq_button"),
                            ) {
                                Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (selectedTarget == null) "Choose a target" else if (selectedMeasurement != null) {
                                        "AutoEQ to ${selectedTarget?.name}"
                                    } else {
                                        "Choose Measurement in Models First"
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SquigParamSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    tag: String,
    numericText: String = "",
    unitLabel: String = "",
    isInteger: Boolean = false,
    onNumericCommit: ((Float) -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    var draft by remember { mutableStateOf(numericText) }
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(numericText, isFocused) {
        if (!isFocused && numericText.isNotEmpty() && draft != numericText) {
            draft = numericText
        }
    }

    fun commitDraft(text: String) {
        val parsed = text.trim().replace(',', '.').toFloatOrNull() ?: run {
            draft = numericText
            return
        }
        if (onNumericCommit != null) {
            onNumericCommit(parsed)
        } else {
            onChange(parsed.coerceIn(range.start, range.endInclusive))
        }
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (numericText.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { next ->
                            val filtered = next.filter { ch ->
                                ch.isDigit() || (!isInteger && (ch == '.' || ch == ','))
                            }
                            draft = filtered
                            val parsed = filtered.replace(',', '.').toFloatOrNull()
                            if (parsed != null && onNumericCommit == null && parsed in range.start..range.endInclusive) {
                                onChange(parsed)
                            }
                        },
                        singleLine = true,
                        textStyle = MonoSmStyle.copy(color = MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (isInteger) KeyboardType.Number else KeyboardType.Decimal,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                commitDraft(draft)
                                focusManager.clearFocus()
                            },
                        ),
                        modifier = Modifier
                            .width(88.dp)
                            .onFocusChanged { state ->
                                if (isFocused && !state.isFocused) {
                                    commitDraft(draft)
                                }
                                isFocused = state.isFocused
                            }
                            .testTag("${tag}_input"),
                    )
                    if (unitLabel.isNotEmpty()) {
                        Text(
                            text = unitLabel,
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(valueText, style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** Keep the active pair alive when LazyColumn disposes the editor or SAF takes focus. */
class SquigComparison : androidx.lifecycle.ViewModel() {
    var curves by mutableStateOf(listOf<SquigFrCurve>())
        private set
    var measurement by mutableStateOf<SquigFrCurve?>(null)
        private set
    var target by mutableStateOf<SquigFrCurve?>(null)
        private set

    fun activate(c: SquigFrCurve) {
        if (c !in curves) return
        if (c.isTarget) target = c else measurement = c
    }
    fun add(c: SquigFrCurve) {
        if (curves.any { it.id == c.id && it.isModel == c.isModel }) return
        curves = curves + c
        if ((if (c.isTarget) target else measurement) == null) activate(c)
    }

    /** Keep one trace per model. Never turn the listener's active source into its own goal. */
    fun selectModel(model: SquigFrCurve, asTarget: Boolean) {
        if (!model.isModel || (asTarget && measurement?.id == model.id)) return
        val chosen = model.copy(isTarget = asTarget)
        val index = curves.indexOfFirst { it.isModel && it.id == model.id }
        curves = if (index < 0) curves + chosen else curves.toMutableList().also { it[index] = chosen }
        if (!asTarget && target?.isModel == true && target?.id == model.id) target = curves.firstOrNull { it.isTarget }
        activate(chosen)
    }

    fun remove(c: SquigFrCurve) {
        curves = curves - c
        if (c == target) target = curves.firstOrNull { it.isTarget }
        if (c == measurement) measurement = curves.firstOrNull { !it.isTarget }
    }
}
