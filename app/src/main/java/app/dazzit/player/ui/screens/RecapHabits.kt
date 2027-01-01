package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.formatWrappedDuration
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.InterFontFamily
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class PeakMoment(
    val time: String,
    val mood: String,
)

/**
 * Full-size recap chapter — a gig-poster 24-hour listening clock with peak hour and busiest slots.
 * The host owns the story header, progress bars, and footer outside this viewport.
 */
@Composable
internal fun RecapRhythm(summary: DazzWazzItSummary) {
    val adaptive = LocalDazzitAdaptive.current
    val scheme = MaterialTheme.colorScheme

    val hourly = remember(summary.hourlyPlays) {
        List(24) { hour -> summary.hourlyPlays.getOrElse(hour) { 0 }.coerceAtLeast(0) }
    }
    val totalHourlyPlays = remember(hourly) { hourly.sumOf { it.toLong() } }
    val hasHourlyData = totalHourlyPlays > 0L
    val hasPlays = summary.totalPlays.coerceAtLeast(0) > 0
    val maxHourPlays = remember(hourly) { hourly.maxOrNull()?.coerceAtLeast(0) ?: 0 }
    val peakHour = remember(hourly, maxHourPlays, hasHourlyData) {
        if (hasHourlyData) hourly.indexOfFirst { it == maxHourPlays } else -1
    }
    val peakPlays = if (peakHour in 0..23 && maxHourPlays > 0) hourly[peakHour] else 0
    val peakShare = if (hasHourlyData && peakPlays > 0) {
        ((peakPlays.toDouble() / totalHourlyPlays.toDouble()) * 100.0)
            .roundToInt()
            .coerceIn(0, 100)
    } else {
        0
    }
    val peakMoment = remember(peakHour, summary.peakHour, summary.peakHourLabel) {
        if (peakHour in 0..23) resolvePeakMoment(summary, peakHour) else null
    }
    val busiestHours = remember(hourly) {
        hourly.withIndex()
            .filter { it.value > 0 }
            .sortedWith(compareByDescending<IndexedValue<Int>> { it.value }.thenBy { it.index })
            .take(3)
    }

    val headline = when {
        !hasHourlyData && !hasPlays -> "NO HOURS\nLOGGED YET"
        !hasHourlyData -> "HOURS\nMISSING"
        else -> "LISTENING\nCLOCK"
    }
    val subline = when {
        !hasHourlyData && !hasPlays -> "Your 24-hour dial starts with your first play."
        !hasHourlyData -> "Plays are logged, but this range has no hour timestamps. Try All-Time or keep listening."
        else -> "${playCountLabel(totalHourlyPlays).uppercase(Locale.US)} · PEAK AT ${peakMoment?.time ?: "—"}"
    }

    val peakValue = peakMoment?.time ?: "—"
    val peakDetail = peakMoment?.mood ?: when {
        !hasPlays -> "No plays logged yet"
        else -> "Hourly timestamps missing"
    }
    val peakCountValue = if (hasHourlyData) playCountLabel(peakPlays) else "—"
    val peakCountDetail = if (hasHourlyData) {
        "$peakShare% of hourly plays"
    } else if (!hasPlays) {
        "Waiting for your first play"
    } else {
        "No hourly plays to share"
    }

    val horizontalPad = maxOf(adaptive.horizontalPadding, HigSpacing.x2)
    val verticalPad = if (adaptive.isTinyScreen) HigSpacing.x2 else HigSpacing.x3
    val sectionGap = if (adaptive.isTinyScreen) HigSpacing.x2 else HigSpacing.x3

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.surface)
            .testTag("recap_rhythm_chapter"),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPad, vertical = verticalPad),
        ) {
            val contentWidth = maxWidth
            val stackStats = contentWidth < 330.dp
            val stackedLegend = contentWidth < 280.dp
            val statColumnWidth = if (stackStats) contentWidth else (contentWidth - HigSpacing.x2) / 2f
            val statLongestValue = maxOf(peakValue.length, peakCountValue.length).coerceAtLeast(1)
            val statValueSizeSp = ((statColumnWidth.value * 0.94f) / (statLongestValue * 0.62f))
                .coerceIn(21f, 30f)

            val tailReveal = rememberHabitReveal(order = 5)
            val footnoteReveal = rememberHabitReveal(order = 6)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(sectionGap),
            ) {
                PosterMasthead(
                    kicker = "24-HOUR LISTENING",
                    tag = "RHYTHM",
                    modifier = Modifier.habitReveal(rememberHabitReveal(order = 0)),
                )
                PosterHeadlineBlock(
                    headline = headline,
                    subline = subline,
                    availableWidth = contentWidth,
                    underlineLead = scheme.primary,
                    underlineTail = scheme.tertiary,
                    modifier = Modifier.habitReveal(rememberHabitReveal(order = 1)),
                )
                ListeningClockDial(
                    hourly = hourly,
                    totalHourlyPlays = totalHourlyPlays,
                    hasHourlyData = hasHourlyData,
                    hasPlays = hasPlays,
                    peakHour = peakHour,
                    peakPlays = peakPlays,
                    peakMoment = peakMoment,
                    modifier = Modifier
                        .fillMaxWidth()
                        .habitReveal(
                            progress = rememberHabitReveal(order = 2),
                            rise = 22.dp,
                            initialScale = 0.94f,
                        ),
                )
                DialLegend(
                    stacked = stackedLegend,
                    modifier = Modifier
                        .fillMaxWidth()
                        .habitReveal(
                            progress = rememberHabitReveal(order = 3),
                            rise = 12.dp,
                            initialScale = 0.98f,
                        ),
                )

                val statsReveal = rememberHabitReveal(order = 4)
                if (stackStats) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .habitReveal(statsReveal),
                        verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                    ) {
                        PosterStatBlock(
                            label = "PEAK HOUR",
                            value = peakValue,
                            detail = peakDetail,
                            accent = scheme.primary,
                            valueFontSizeSp = statValueSizeSp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        PosterStatBlock(
                            label = "AT THE PEAK",
                            value = peakCountValue,
                            detail = peakCountDetail,
                            accent = scheme.tertiary,
                            valueFontSizeSp = statValueSizeSp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .habitReveal(statsReveal),
                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                    ) {
                        PosterStatBlock(
                            label = "PEAK HOUR",
                            value = peakValue,
                            detail = peakDetail,
                            accent = scheme.primary,
                            valueFontSizeSp = statValueSizeSp,
                            modifier = Modifier.weight(1f),
                        )
                        PosterStatBlock(
                            label = "AT THE PEAK",
                            value = peakCountValue,
                            detail = peakCountDetail,
                            accent = scheme.tertiary,
                            valueFontSizeSp = statValueSizeSp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (!hasHourlyData) {
                    val noticeEyebrow = if (hasPlays) "MISSING HOURS" else "EMPTY CLOCK"
                    val noticeTitle = if (hasPlays) {
                        "No hour stamps in this range"
                    } else {
                        "The clock starts with your first play"
                    }
                    val noticeBody = if (hasPlays) {
                        "Your plays are counted, but their start hours aren't recorded for this range. Switch to All-Time or keep listening to fill the dial."
                    } else {
                        "Press play once and this 24-hour record will start mapping the hours you listen."
                    }
                    RecapEmptyNotice(
                        eyebrow = noticeEyebrow,
                        title = noticeTitle,
                        body = noticeBody,
                        accent = scheme.primary,
                        secondary = scheme.tertiary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .habitReveal(tailReveal),
                    )
                } else {
                    BusiestHoursList(
                        hours = busiestHours,
                        maxPlays = maxHourPlays,
                        modifier = Modifier
                            .fillMaxWidth()
                            .habitReveal(tailReveal),
                    )
                }

                Text(
                    text = "Counts are logged plays with a recorded start hour. Hours without plays stay empty.",
                    style = MonoSmStyle.copy(lineHeight = 15.sp),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .habitReveal(
                            progress = footnoteReveal,
                            rise = 10.dp,
                            initialScale = 1f,
                        ),
                )
            }
        }
    }
}

/**
 * Full-size recap chapter — listener persona paired with the audio-format story.
 * The host owns the story header, progress bars, and footer outside this viewport.
 */
@Composable
internal fun RecapSound(summary: DazzWazzItSummary) {
    val adaptive = LocalDazzitAdaptive.current
    val scheme = MaterialTheme.colorScheme

    val hasPlays = summary.totalPlays.coerceAtLeast(0) > 0
    val totalPlays = summary.totalPlays.coerceAtLeast(0)
    val totalListeningMs = summary.totalListeningMs.coerceAtLeast(0L)
    val topCodec = summary.topCodec?.trim()?.takeIf { it.isNotEmpty() && it != "—" }
    val peakFormat = summary.peakFormatLabel.trim().takeIf { it.isNotEmpty() && it != "—" }
    val losslessPercent = summary.losslessPercent.coerceIn(0, 100)
    // A zero share needs track-level evidence; a codec label or listening time alone
    // can exist without lossless flags, so do not turn that into a 0% claim.
    val hasLosslessShare = hasPlays && (
        losslessPercent > 0 ||
            summary.topTracks.isNotEmpty() ||
            summary.topArtists.isNotEmpty()
        )

    val headline = if (hasPlays) {
        stackPersonaWords(summary.listenerPersona)
    } else {
        "FIRST\nPRESSING"
    }
    val subline = if (hasPlays) {
        buildList {
            if (totalListeningMs > 0L) add(formatWrappedDuration(totalListeningMs))
            add(playCountLabel(totalPlays))
        }.joinToString(" · ")
    } else {
        "No plays in this range yet. Press play to cut your first pressing."
    }

    val horizontalPad = maxOf(adaptive.horizontalPadding, HigSpacing.x2)
    val verticalPad = if (adaptive.isTinyScreen) HigSpacing.x2 else HigSpacing.x3
    val sectionGap = if (adaptive.isTinyScreen) HigSpacing.x2 else HigSpacing.x3

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.surface)
            .testTag("recap_sound_chapter"),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPad, vertical = verticalPad),
        ) {
            val contentWidth = maxWidth
            val footnoteReveal = rememberHabitReveal(order = 3)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(sectionGap),
            ) {
                PosterMasthead(
                    kicker = "PERSONA · FORMAT",
                    tag = "SOUND",
                    modifier = Modifier.habitReveal(rememberHabitReveal(order = 0)),
                )
                PosterHeadlineBlock(
                    headline = headline,
                    subline = subline,
                    availableWidth = contentWidth,
                    underlineLead = scheme.tertiary,
                    underlineTail = scheme.primary,
                    modifier = Modifier.habitReveal(rememberHabitReveal(order = 1)),
                )
                SoundHeroPanel(
                    hasPlays = hasPlays,
                    hasLosslessShare = hasLosslessShare,
                    losslessPercent = losslessPercent,
                    totalListeningMs = totalListeningMs,
                    topCodec = if (hasPlays) topCodec else null,
                    peakFormat = if (hasPlays) peakFormat else null,
                    availableWidth = contentWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .habitReveal(
                            progress = rememberHabitReveal(order = 2),
                            rise = 22.dp,
                            initialScale = 0.96f,
                        ),
                )
                Text(
                    text = "Formats come from the tracks saved in your stats, not from your DAC or output path.",
                    style = MonoSmStyle.copy(lineHeight = 15.sp),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .habitReveal(
                            progress = footnoteReveal,
                            rise = 10.dp,
                            initialScale = 1f,
                        ),
                )
            }
        }
    }
}

@Composable
private fun rememberHabitReveal(order: Int): Animatable<Float, AnimationVector1D> {
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val animate = motion.enabled && !deepPerf
    val progress = remember(animate, order) { Animatable(if (animate) 0f else 1f) }

    LaunchedEffect(animate, order, motion.clampedSpeed) {
        if (!animate) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        if (order > 0) delay(order * 55L)
        progress.animateTo(1f, motion.smoothSpringSpec<Float>())
    }
    return progress
}

private fun Modifier.habitReveal(
    progress: Animatable<Float, AnimationVector1D>,
    rise: Dp = 16.dp,
    initialScale: Float = 0.97f,
): Modifier = graphicsLayer {
    val revealed = progress.value.coerceIn(0f, 1f)
    alpha = revealed
    translationY = (1f - revealed) * rise.toPx()
    val scale = initialScale + (1f - initialScale) * revealed
    scaleX = scale
    scaleY = scale
    transformOrigin = TransformOrigin.Center
}

@Composable
private fun PosterMasthead(
    kicker: String,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val hairline = higHairline()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(scheme.primary),
        )
        Text(
            text = kicker.uppercase(Locale.US),
            style = MonoSmStyle.copy(letterSpacing = 1.0.sp),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(hairline)
                .background(scheme.outlineVariant.copy(alpha = 0.75f)),
        )
        Text(
            text = tag.uppercase(Locale.US),
            style = MonoSmStyle.copy(letterSpacing = 1.0.sp),
            color = scheme.tertiary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun PosterHeadlineBlock(
    headline: String,
    subline: String,
    availableWidth: Dp,
    underlineLead: Color,
    underlineTail: Color,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val lines = remember(headline) { headline.split('\n') }
    val longestLine = remember(lines) { lines.maxOfOrNull { it.length }?.coerceAtLeast(1) ?: 1 }
    val headlineSizeSp = posterHeadlineSizeSp(availableWidth, longestLine)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Text(
            text = headline,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = headlineSizeSp.sp,
            lineHeight = (headlineSizeSp * 0.88f).sp,
            letterSpacing = (-(headlineSizeSp * 0.028f)).sp,
            color = scheme.onSurface,
            maxLines = lines.size.coerceAtLeast(1),
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            Box(
                modifier = Modifier
                    .width(52.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(underlineLead),
            )
            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(underlineTail),
            )
        }
        Text(
            text = subline,
            style = MonoMdStyle.copy(
                fontSize = 11.sp,
                lineHeight = 15.sp,
                letterSpacing = 0.2.sp,
            ),
            color = scheme.onSurfaceVariant,
        )
    }
}

private fun posterHeadlineSizeSp(availableWidth: Dp, longestLineChars: Int): Float {
    val width = availableWidth.value.coerceAtLeast(120f)
    val heightLimited = width * 0.165f
    val widthLimited = (width * 0.94f) / (longestLineChars.coerceAtLeast(1) * 0.68f)
    return minOf(heightLimited, widthLimited).coerceIn(24f, 72f)
}

@Composable
private fun ListeningClockDial(
    hourly: List<Int>,
    totalHourlyPlays: Long,
    hasHourlyData: Boolean,
    hasPlays: Boolean,
    peakHour: Int,
    peakPlays: Int,
    peakMoment: PeakMoment?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = rememberHigColors()
    val isDark = colors.isDark
    val showPeak = hasHourlyData && peakMoment != null
    val dialDescription = when {
        showPeak && peakMoment != null ->
            "24-hour listening clock. Peak at ${peakMoment.time}, ${peakMoment.mood}, " +
                "with $peakPlays of $totalHourlyPlays hourly plays."
        hasHourlyData -> "24-hour listening clock with hourly listening data."
        hasPlays -> "24-hour listening clock. Hourly listening data is missing for this range."
        else -> "24-hour listening clock. No listening hours logged yet."
    }

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val dialSide = minOf(maxWidth, 340.dp)
        val centerDiscSize = dialSide * 0.40f
        val centerTimeSize = (dialSide.value * 0.085f).coerceIn(20f, 30f).sp
        val edgePad = dialSide * 0.028f
        val centerFill = if (showPeak) scheme.primary else scheme.surfaceContainerHigh
        val centerInk = if (showPeak) scheme.onPrimary else scheme.onSurfaceVariant
        val centerBorder = if (showPeak) {
            scheme.tertiary.copy(alpha = 0.85f)
        } else {
            scheme.outlineVariant
        }
        val hourLabelStyle = MonoSmStyle.copy(
            fontSize = 9.sp,
            lineHeight = 11.sp,
            letterSpacing = 0.6.sp,
        )

        Box(
            modifier = Modifier
                .size(dialSide)
                .testTag("recap_rhythm_dial"),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clearAndSetSemantics { contentDescription = dialDescription },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val radius = minOf(size.width, size.height) / 2f
                    if (radius <= 0f) return@Canvas
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val discRadius = radius * 0.82f

                    // Tertiary misregistration echo behind the vinyl disc
                    val echoShiftX = radius * 0.021f
                    val echoShiftY = radius * 0.016f
                    drawCircle(
                        color = scheme.tertiary.copy(alpha = if (isDark) 0.50f else 0.42f),
                        radius = discRadius,
                        center = Offset(center.x + echoShiftX, center.y + echoShiftY),
                    )

                    // Main disc + rim
                    drawCircle(color = scheme.surfaceContainerLow, radius = discRadius, center = center)
                    drawCircle(
                        color = scheme.outlineVariant.copy(alpha = 0.9f),
                        radius = discRadius,
                        center = center,
                        style = Stroke(width = (radius * 0.0075f).coerceAtLeast(1.dp.toPx())),
                    )

                    // Concentric vinyl grooves in primary / tertiary
                    val grooveFractions = floatArrayOf(0.795f, 0.75f, 0.705f, 0.66f, 0.615f, 0.57f, 0.525f)
                    grooveFractions.forEachIndexed { index, fraction ->
                        val grooveColor = if (index % 2 == 0) scheme.primary else scheme.tertiary
                        drawCircle(
                            color = grooveColor.copy(alpha = if (isDark) 0.24f else 0.20f),
                            radius = radius * fraction,
                            center = center,
                            style = Stroke(width = (radius * 0.004f).coerceAtLeast(0.8.dp.toPx())),
                        )
                    }

                    // Sweeping accent groove arcs near the rim
                    val arcRadius = radius * 0.807f
                    val arcStroke = (radius * 0.012f).coerceAtLeast(1.6.dp.toPx())
                    drawArc(
                        color = scheme.tertiary.copy(alpha = 0.9f),
                        startAngle = 200f,
                        sweepAngle = 70f,
                        useCenter = false,
                        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                        size = Size(arcRadius * 2f, arcRadius * 2f),
                        style = Stroke(width = arcStroke, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = scheme.primary.copy(alpha = 0.85f),
                        startAngle = 22f,
                        sweepAngle = 88f,
                        useCenter = false,
                        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                        size = Size(arcRadius * 2f, arcRadius * 2f),
                        style = Stroke(width = arcStroke, cap = StrokeCap.Round),
                    )

                    // Outer 24-hour tick ring (cardinal slots are labelled 00 / 06 / 12 / 18)
                    val tickInner = radius * 0.842f
                    val tickOuterShort = radius * 0.866f
                    val tickOuterLong = radius * 0.878f
                    for (index in 0 until 24) {
                        if (index % 6 == 0) continue
                        val angleDeg = -90f + index * 15f
                        val rad = angleDeg * (PI / 180.0)
                        val dx = cos(rad).toFloat()
                        val dy = sin(rad).toFloat()
                        val longTick = index % 3 == 0
                        val outer = if (longTick) tickOuterLong else tickOuterShort
                        drawLine(
                            color = if (longTick) {
                                scheme.primary.copy(alpha = 0.82f)
                            } else {
                                scheme.outline.copy(alpha = 0.62f)
                            },
                            start = Offset(center.x + dx * tickInner, center.y + dy * tickInner),
                            end = Offset(center.x + dx * outer, center.y + dy * outer),
                            strokeWidth = if (longTick) {
                                (radius * 0.011f).coerceAtLeast(1.3.dp.toPx())
                            } else {
                                (radius * 0.006f).coerceAtLeast(0.8.dp.toPx())
                            },
                            cap = StrokeCap.Round,
                        )
                    }

                    // Inner reference ring for the 24 hour bars
                    val barInner = radius * 0.445f
                    drawCircle(
                        color = scheme.outlineVariant.copy(alpha = 0.55f),
                        radius = barInner,
                        center = center,
                        style = Stroke(width = (radius * 0.0055f).coerceAtLeast(0.8.dp.toPx())),
                    )

                    val maxBarOuter = radius * 0.772f
                    val minBarExtension = radius * 0.075f
                    val maxPlays = hourly.maxOrNull()?.coerceAtLeast(1) ?: 1
                    val normalStroke = (radius * 0.032f).coerceAtLeast(3.2.dp.toPx())
                    val peakStroke = (radius * 0.052f).coerceAtLeast(4.8.dp.toPx())
                    val zeroDotDistance = barInner + radius * 0.042f
                    val zeroDotRadius = (radius * 0.0105f).coerceAtLeast(1.4.dp.toPx())

                    for (hour in 0 until 24) {
                        val plays = hourly.getOrElse(hour) { 0 }.coerceAtLeast(0)
                        val angleDeg = -90f + hour * 15f
                        val rad = angleDeg * (PI / 180.0)
                        val dx = cos(rad).toFloat()
                        val dy = sin(rad).toFloat()
                        if (plays <= 0) {
                            drawCircle(
                                color = scheme.onSurfaceVariant.copy(alpha = 0.48f),
                                radius = zeroDotRadius,
                                center = Offset(
                                    center.x + dx * zeroDotDistance,
                                    center.y + dy * zeroDotDistance,
                                ),
                            )
                        } else {
                            val isPeak = hour == peakHour
                            val stroke = if (isPeak) peakStroke else normalStroke
                            val fraction = (plays.toFloat() / maxPlays.toFloat()).coerceIn(0f, 1f)
                            val outerDistance = barInner + minBarExtension +
                                (maxBarOuter - barInner - minBarExtension) * fraction
                            val startDistance = barInner + stroke * 0.5f
                            drawLine(
                                color = if (isPeak) {
                                    scheme.tertiary
                                } else {
                                    scheme.primary.copy(alpha = 0.88f)
                                },
                                start = Offset(center.x + dx * startDistance, center.y + dy * startDistance),
                                end = Offset(center.x + dx * outerDistance, center.y + dy * outerDistance),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }

                Text(
                    text = "00",
                    style = hourLabelStyle,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = edgePad),
                )
                Text(
                    text = "06",
                    style = hourLabelStyle,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = edgePad),
                )
                Text(
                    text = "12",
                    style = hourLabelStyle,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = edgePad),
                )
                Text(
                    text = "18",
                    style = hourLabelStyle,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = edgePad),
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(centerDiscSize)
                        .clip(CircleShape)
                        .background(centerFill)
                        .border(
                            width = (dialSide.value * 0.0045f).coerceIn(1f, 2f).dp,
                            color = centerBorder,
                            shape = CircleShape,
                        )
                        .padding(horizontal = dialSide * 0.03f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (showPeak && peakMoment != null) {
                        Text(
                            text = "PEAK",
                            style = MonoSmStyle.copy(
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                letterSpacing = 1.4.sp,
                            ),
                            color = centerInk.copy(alpha = 0.78f),
                            maxLines = 1,
                        )
                        Text(
                            text = peakMoment.time,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = centerTimeSize,
                            lineHeight = (centerTimeSize.value * 0.98f).sp,
                            letterSpacing = (-(centerTimeSize.value * 0.03f)).sp,
                            color = centerInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = peakMoment.mood.uppercase(Locale.US),
                            style = MonoSmStyle.copy(
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                letterSpacing = 0.8.sp,
                            ),
                            color = centerInk.copy(alpha = 0.84f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            text = "NO DATA",
                            style = MonoSmStyle.copy(
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                letterSpacing = 1.1.sp,
                            ),
                            color = centerInk.copy(alpha = 0.78f),
                            maxLines = 1,
                        )
                        Text(
                            text = "—",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = centerTimeSize,
                            lineHeight = (centerTimeSize.value * 0.98f).sp,
                            color = centerInk,
                            maxLines = 1,
                        )
                        Text(
                            text = "NO HOURS",
                            style = MonoSmStyle.copy(
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                letterSpacing = 0.8.sp,
                            ),
                            color = centerInk.copy(alpha = 0.84f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DialLegend(
    stacked: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val listening: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(12.dp)
                    .clip(CircleShape)
                    .background(scheme.primary),
            )
            Text(
                text = "Listening",
                style = MonoSmStyle.copy(letterSpacing = 0.2.sp),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
    val peakHour: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(scheme.tertiary),
            )
            Text(
                text = "Peak hour",
                style = MonoSmStyle.copy(letterSpacing = 0.2.sp),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
    val noPlays: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(scheme.onSurfaceVariant.copy(alpha = 0.55f)),
            )
            Text(
                text = "No plays",
                style = MonoSmStyle.copy(letterSpacing = 0.2.sp),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }

    if (stacked) {
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2),
            ) {
                listening()
                peakHour()
            }
            noPlays()
        }
    } else {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2, Alignment.CenterHorizontally),
        ) {
            listening()
            peakHour()
            noPlays()
        }
    }
}

@Composable
private fun PosterStatBlock(
    label: String,
    value: String,
    detail: String,
    accent: Color,
    valueFontSizeSp: Float,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Text(
            text = label,
            style = MonoSmStyle.copy(letterSpacing = 1.2.sp),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = valueFontSizeSp.sp,
            lineHeight = (valueFontSizeSp * 1.1f).sp,
            letterSpacing = (-(valueFontSizeSp * 0.022f)).sp,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = detail,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BusiestHoursList(
    hours: List<IndexedValue<Int>>,
    maxPlays: Int,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val hairline = higHairline()
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = HigSpacing.x1),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "BUSIEST HOURS",
                style = MonoSmStyle.copy(letterSpacing = 1.1.sp),
                color = scheme.primary,
                maxLines = 1,
            )
            Text(
                text = "BY PLAYS",
                style = MonoSmStyle.copy(letterSpacing = 0.8.sp),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(hairline)
                .background(scheme.outlineVariant.copy(alpha = 0.72f)),
        )
        hours.forEachIndexed { rowIndex, entry ->
            val hour = entry.index
            val plays = entry.value
            val fraction = (plays.toFloat() / maxPlays.coerceAtLeast(1).toFloat()).coerceIn(0.08f, 1f)
            val accent = if (rowIndex == 0) scheme.tertiary else scheme.primary
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = HigSpacing.x1 + HigSpacing.half)
                    .semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = String.format(Locale.US, "%02d", rowIndex + 1),
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        lineHeight = 20.sp,
                        color = accent,
                        maxLines = 1,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = formatClockHour(hour),
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            lineHeight = 21.sp,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = moodForHour(hour),
                            style = MonoSmStyle.copy(letterSpacing = 0.2.sp),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = playCountLabel(plays),
                        style = MonoSmStyle.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.2.sp,
                        ),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 34.dp)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(scheme.surfaceContainerHigh),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(accent),
                    )
                }
            }
            if (rowIndex < hours.lastIndex) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(hairline)
                        .background(scheme.outlineVariant.copy(alpha = 0.55f)),
                )
            }
        }
    }
}

@Composable
private fun RecapEmptyNotice(
    eyebrow: String,
    title: String,
    body: String,
    accent: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val hairline = higHairline()
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet) }
    Box(
        modifier = modifier
            .clip(shape)
            .background(scheme.surfaceContainerLow)
            .border(
                width = hairline,
                color = scheme.outlineVariant.copy(alpha = 0.75f),
                shape = shape,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(HigSpacing.x2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2),
        ) {
            MiniVinylMark(
                primary = accent,
                tertiary = secondary,
                modifier = Modifier.size(52.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                Text(
                    text = eyebrow.uppercase(Locale.US),
                    style = MonoSmStyle.copy(letterSpacing = 1.1.sp),
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = title,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                    lineHeight = 21.sp,
                    letterSpacing = (-0.25).sp,
                    color = scheme.onSurface,
                )
                Text(
                    text = body,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MiniVinylMark(
    primary: Color,
    tertiary: Color,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Canvas(modifier = modifier) {
        val radius = minOf(size.width, size.height) / 2f
        if (radius <= 0f) return@Canvas
        val center = Offset(size.width / 2f, size.height / 2f)
        val shift = radius * 0.07f
        drawCircle(
            color = tertiary.copy(alpha = 0.78f),
            radius = radius * 0.92f,
            center = Offset(center.x + shift, center.y + shift),
        )
        drawCircle(color = scheme.surfaceContainerHigh, radius = radius * 0.92f, center = center)
        drawCircle(
            color = primary,
            radius = radius * 0.92f,
            center = center,
            style = Stroke(width = (radius * 0.07f).coerceAtLeast(1.2.dp.toPx())),
        )
        drawCircle(
            color = primary.copy(alpha = 0.5f),
            radius = radius * 0.68f,
            center = center,
            style = Stroke(width = (radius * 0.045f).coerceAtLeast(0.8.dp.toPx())),
        )
        drawCircle(
            color = tertiary.copy(alpha = 0.85f),
            radius = radius * 0.47f,
            center = center,
            style = Stroke(width = (radius * 0.045f).coerceAtLeast(0.8.dp.toPx())),
        )
        drawCircle(color = primary, radius = radius * 0.25f, center = center)
        drawCircle(color = scheme.surfaceContainerLow, radius = radius * 0.07f, center = center)
    }
}

@Composable
private fun SoundHeroPanel(
    hasPlays: Boolean,
    hasLosslessShare: Boolean,
    losslessPercent: Int,
    totalListeningMs: Long,
    topCodec: String?,
    peakFormat: String?,
    availableWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = rememberHigColors()
    val isDark = colors.isDark
    val hairline = higHairline()
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet) }

    val showShareHero = hasPlays && hasLosslessShare
    val showCodecHero = hasPlays && !showShareHero && topCodec != null
    val heroCodec = topCodec?.uppercase(Locale.US).orEmpty()
    val hasAnyFormat = hasPlays && (hasLosslessShare || topCodec != null || peakFormat != null)

    val stackLedger = availableWidth < 300.dp
    val panelPadding = if (availableWidth < 330.dp) HigSpacing.x2 else HigSpacing.x3
    val heroHeight = if (availableWidth < 330.dp) 196.dp else 224.dp
    val heroNumberSize = (availableWidth.value * 0.25f).coerceIn(68f, 112f).sp
    val codecPanelWidth = (availableWidth.value - panelPadding.value * 2f - 4f).coerceAtLeast(80f)
    val codecFontSize = (
        codecPanelWidth / (heroCodec.length.coerceAtLeast(1).toFloat() * 0.72f)
        ).coerceIn(34f, 94f).sp
    val losslessFraction = losslessPercent.coerceIn(0, 100) / 100f

    val heroCaption = when {
        !hasPlays -> "FORMAT STORY STARTS WITH A PLAY"
        showShareHero -> if (totalListeningMs > 0L) {
            "LOSSLESS SHARE OF LISTENING TIME"
        } else {
            "LOSSLESS SHARE OF LOGGED PLAYS"
        }
        showCodecHero -> "TOP CODEC IN THIS RANGE"
        peakFormat != null -> "NO TOP CODEC OR SHARE RECORDED"
        else -> "NO FORMAT RECORDED FOR THIS RANGE"
    }

    val panelBorder = if (isDark) {
        scheme.primary.copy(alpha = 0.30f)
    } else {
        scheme.outlineVariant.copy(alpha = 0.80f)
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(scheme.surfaceContainerLow)
            .border(width = hairline, color = panelBorder, shape = shape),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight)
                    .testTag("recap_sound_hero"),
            ) {
                // Groove-sun backdrop
                Canvas(modifier = Modifier.matchParentSize()) {
                    val center = Offset(size.width * 0.76f, size.height * 0.50f)
                    val unit = size.height.coerceAtLeast(1f)
                    val baseAlpha = if (isDark) 0.40f else 0.34f

                    drawCircle(
                        color = scheme.tertiary.copy(alpha = if (isDark) 0.12f else 0.10f),
                        radius = unit * 0.30f,
                        center = Offset(center.x + unit * 0.035f, center.y + unit * 0.03f),
                    )
                    drawCircle(
                        color = scheme.primary.copy(alpha = if (isDark) 0.15f else 0.12f),
                        radius = unit * 0.27f,
                        center = center,
                    )

                    val ringFractions = floatArrayOf(0.34f, 0.44f, 0.54f, 0.64f, 0.75f, 0.87f, 0.99f)
                    ringFractions.forEachIndexed { index, fraction ->
                        val ringColor = if (index % 2 == 0) scheme.primary else scheme.tertiary
                        val alpha = (baseAlpha - index * 0.025f).coerceAtLeast(0.12f)
                        drawCircle(
                            color = ringColor.copy(alpha = alpha),
                            radius = unit * fraction,
                            center = center,
                            style = Stroke(
                                width = if (index == 0) {
                                    2.2.dp.toPx()
                                } else {
                                    1.3.dp.toPx()
                                },
                            ),
                        )
                    }

                    val arcRadius = unit * 0.72f
                    drawArc(
                        color = scheme.tertiary.copy(alpha = 0.9f),
                        startAngle = 200f,
                        sweepAngle = 78f,
                        useCenter = false,
                        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                        size = Size(arcRadius * 2f, arcRadius * 2f),
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                    )
                }

                if (showShareHero) {
                    Text(
                        text = buildAnnotatedString {
                            append(losslessPercent.toString())
                            withStyle(
                                SpanStyle(
                                    color = scheme.tertiary,
                                    fontSize = (heroNumberSize.value * 0.42f).sp,
                                    fontWeight = FontWeight.ExtraBold,
                                ),
                            ) {
                                append("%")
                            }
                        },
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = heroNumberSize,
                        lineHeight = (heroNumberSize.value * 0.86f).sp,
                        letterSpacing = (-(heroNumberSize.value * 0.04f)).sp,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(horizontal = panelPadding),
                    )
                } else if (showCodecHero) {
                    Text(
                        text = heroCodec,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = codecFontSize,
                        lineHeight = (codecFontSize.value * 0.88f).sp,
                        letterSpacing = (-(codecFontSize.value * 0.028f)).sp,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(horizontal = panelPadding),
                    )
                } else {
                    Text(
                        text = "—",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = heroNumberSize,
                        lineHeight = (heroNumberSize.value * 0.86f).sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(horizontal = panelPadding),
                    )
                }

                Text(
                    text = heroCaption,
                    style = MonoSmStyle.copy(letterSpacing = 1.0.sp, lineHeight = 14.sp),
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = panelPadding, end = panelPadding, bottom = 14.dp),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(hairline)
                    .background(scheme.outlineVariant.copy(alpha = 0.68f)),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(panelPadding),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
            ) {
                if (stackLedger) {
                    Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.x2)) {
                        FormatLedgerCell(
                            label = "TOP CODEC",
                            value = topCodec?.uppercase(Locale.US),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FormatLedgerCell(
                            label = "PEAK TRACK FORMAT",
                            value = peakFormat,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                    ) {
                        FormatLedgerCell(
                            label = "TOP CODEC",
                            value = topCodec?.uppercase(Locale.US),
                            modifier = Modifier.weight(1f),
                        )
                        FormatLedgerCell(
                            label = "PEAK TRACK FORMAT",
                            value = peakFormat,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (hasLosslessShare) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {},
                        verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "LOSSLESS SHARE",
                                style = MonoSmStyle.copy(letterSpacing = 1.1.sp),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Text(
                                text = "$losslessPercent%",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                lineHeight = 16.sp,
                                color = scheme.primary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(scheme.surfaceContainerHigh),
                        ) {
                            if (losslessFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(losslessFraction)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(scheme.primary, scheme.tertiary),
                                            ),
                                        ),
                                )
                            }
                        }
                        Text(
                            text = if (totalListeningMs > 0L) {
                                "Share of logged listening time in lossless formats."
                            } else {
                                "Based on track formats in your stats; listening time wasn't recorded."
                            },
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                } else if (hasAnyFormat) {
                    Text(
                        text = "Lossless share not recorded for this range.",
                        style = MonoSmStyle.copy(lineHeight = 15.sp),
                        color = scheme.onSurfaceVariant,
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousRoundedShape(HigRadius.control))
                            .background(scheme.surfaceContainerHigh.copy(alpha = 0.72f))
                            .padding(HigSpacing.x1 + HigSpacing.half)
                            .semantics(mergeDescendants = true) {},
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "No format data yet",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = if (hasPlays) {
                                "This range has plays, but no codec, format, or lossless share was saved with them."
                            } else {
                                "Press play and your track formats will fill this panel."
                            },
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatLedgerCell(
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val known = !value.isNullOrBlank()
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MonoSmStyle.copy(letterSpacing = 1.0.sp),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (known) value.orEmpty() else "Not recorded",
            fontFamily = InterFontFamily,
            fontWeight = if (known) FontWeight.ExtraBold else FontWeight.Medium,
            fontSize = 16.sp,
            lineHeight = 20.sp,
            letterSpacing = (-0.2).sp,
            color = if (known) scheme.onSurface else scheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun resolvePeakMoment(summary: DazzWazzItSummary, computedHour: Int): PeakMoment {
    val rawLabel = summary.peakHourLabel.trim()
    val useProvided = summary.peakHour == computedHour &&
        rawLabel.isNotEmpty() &&
        !rawLabel.equals("Anytime", ignoreCase = true)
    if (useProvided) {
        val parts = rawLabel.split("·", limit = 2).map { it.trim() }
        val providedTime = parts.getOrNull(0).orEmpty().takeIf { it.isNotEmpty() }
        val providedMood = parts.getOrNull(1).orEmpty().takeIf { it.isNotEmpty() }
        return PeakMoment(
            time = providedTime ?: formatClockHour(computedHour),
            mood = providedMood ?: moodForHour(computedHour),
        )
    }
    return PeakMoment(
        time = formatClockHour(computedHour),
        mood = moodForHour(computedHour),
    )
}

private fun formatClockHour(hour: Int): String {
    val safeHour = hour.coerceIn(0, 23)
    val suffix = if (safeHour < 12) "AM" else "PM"
    val displayHour = when (val mod = safeHour % 12) {
        0 -> 12
        else -> mod
    }
    return "$displayHour $suffix"
}

private fun moodForHour(hour: Int): String = when (hour.coerceIn(0, 23)) {
    in 5..11 -> "Morning"
    in 12..16 -> "Afternoon"
    in 17..20 -> "Evening"
    else -> "Late Night"
}

private fun stackPersonaWords(persona: String): String {
    val words = persona.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
    if (words.isEmpty()) return "YOUR\nSOUND STORY"
    return words.joinToString("\n") { word -> word.uppercase(Locale.US) }
}

internal fun playCountLabel(count: Int): String = playCountLabel(count.toLong())

internal fun playCountLabel(count: Long): String {
    val safeCount = count.coerceAtLeast(0L)
    val formatted = NumberFormat.getIntegerInstance(Locale.US).format(safeCount)
    return "$formatted ${if (safeCount == 1L) "play" else "plays"}"
}
