package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.core.AudioUiEnhancementPrefs
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.InterFontFamily
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.SuseFontFamily
import app.dazzit.player.ui.theme.contrastingInk
import app.dazzit.player.ui.theme.higSpringStiffness
import coil.compose.AsyncImage
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class PosterFeaturedTrack(
    val title: String,
    val artist: String,
    val isRecordedTop: Boolean,
    val artworkTrack: LibraryTrack?,
)

private fun resolvePosterFeaturedTrack(
    summary: DazzWazzItSummary,
    topTrack: LibraryTrack?,
): PosterFeaturedTrack? {
    val stat = summary.topTracks.firstOrNull()
    if (stat != null) {
        val matchesTrack = topTrack != null && (
            topTrack.id == stat.id || (
                topTrack.title.equals(stat.title, ignoreCase = true) &&
                    topTrack.artist.equals(stat.artist, ignoreCase = true)
                )
            )
        return PosterFeaturedTrack(
            title = stat.title,
            artist = stat.artist,
            isRecordedTop = true,
            artworkTrack = if (matchesTrack) topTrack else null,
        )
    }
    if (topTrack != null) {
        return PosterFeaturedTrack(
            title = topTrack.title,
            artist = topTrack.artist,
            isRecordedTop = false,
            artworkTrack = topTrack,
        )
    }
    return null
}

private fun formatGroupedCount(value: Int): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value.coerceAtLeast(0))

private fun pluralLabel(count: Int, singular: String, plural: String): String =
    if (count == 1) singular else plural

private fun posterNumeralSize(
    digits: Int,
    compactHeight: Boolean,
    ultraCompact: Boolean,
): TextUnit {
    val base = when {
        ultraCompact -> when {
            digits <= 2 -> 68f
            digits <= 4 -> 56f
            digits <= 6 -> 46f
            else -> 38f
        }
        compactHeight -> when {
            digits <= 2 -> 86f
            digits <= 4 -> 72f
            digits <= 6 -> 58f
            else -> 46f
        }
        else -> when {
            digits <= 2 -> 120f
            digits <= 4 -> 98f
            digits <= 6 -> 78f
            else -> 62f
        }
    }
    return base.sp
}

private fun posterInitials(title: String, artist: String): String {
    val source = title.trim().ifEmpty { artist.trim() }
    val words = source.split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        words.size >= 2 -> "${words[0].first()}${words[1].first()}".uppercase(Locale.getDefault())
        words.size == 1 -> words[0].take(2).uppercase(Locale.getDefault())
        else -> ""
    }
}

@Composable
private fun rememberPosterEntrance(key: Any): Float {
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val shouldAnimate = motion.enabled && !deepPerf
    val progress = remember(key) { Animatable(if (shouldAnimate) 0f else 1f) }
    LaunchedEffect(key, shouldAnimate, motion.clampedSpeed) {
        if (shouldAnimate) {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.86f,
                    stiffness = higSpringStiffness(
                        responseSeconds = 0.44f,
                        speed = motion.clampedSpeed,
                    ),
                ),
            )
        } else {
            progress.animateTo(1f, snap())
        }
    }
    return progress.value.coerceIn(0f, 1.04f)
}

/**
 * Side A opening gig poster showcasing total listening minutes inside orbiting vinyl grooves.
 */
@Composable
internal fun RecapHero(
    summary: DazzWazzItSummary,
    topTrack: LibraryTrack?,
    periodLabel: String,
    onStart: () -> Unit,
) {
    val adaptive = LocalDazzitAdaptive.current
    val colors = rememberHigColors()
    val scheme = MaterialTheme.colorScheme
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val animate = motion.enabled && !deepPerf
    val entrance = rememberPosterEntrance(key = "hero_$periodLabel")
    val featured = remember(summary.topTracks, topTrack) {
        resolvePosterFeaturedTrack(summary, topTrack)
    }
    val hasPlays = summary.totalPlays > 0
    val hasMinutes = summary.totalMinutes > 0
    val heroFigure = remember(hasPlays, hasMinutes, summary.totalMinutes, summary.formattedDuration) {
        when {
            hasMinutes -> formatGroupedCount(summary.totalMinutes)
            hasPlays -> summary.formattedDuration.ifBlank { "<1m" }
            else -> "0"
        }
    }
    val heroUnit = when {
        hasMinutes -> pluralLabel(summary.totalMinutes, "MINUTE", "MINUTES")
        hasPlays -> "ON THE RECORD"
        else -> "MINUTES YET"
    }
    val metaLine = remember(summary.totalPlays, summary.totalMinutes, summary.formattedDuration, summary.activeDaysCount) {
        if (summary.totalPlays <= 0) {
            "Press play to fill your pressing."
        } else {
            buildList {
                if (summary.totalMinutes >= 60) add(summary.formattedDuration)
                add("${formatGroupedCount(summary.totalPlays)} ${pluralLabel(summary.totalPlays, "play", "plays")}")
                if (summary.activeDaysCount > 0) {
                    add("${formatGroupedCount(summary.activeDaysCount)} ${pluralLabel(summary.activeDaysCount, "day", "days")}")
                }
            }.joinToString("  ·  ")
        }
    }
    val cleanPeriod = periodLabel.trim().ifEmpty { "Listening Recap" }.uppercase(Locale.getDefault())

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
    ) {
        val viewportHeight = maxHeight
        val compactHeight = maxHeight < 460.dp || adaptive.isTinyScreen
        val ultraCompact = maxHeight < 340.dp || maxWidth < 340.dp
        val horizontalPad = if (ultraCompact) HigSpacing.x2 else adaptive.horizontalPadding
        val verticalPad = when {
            ultraCompact -> HigSpacing.x1
            compactHeight -> HigSpacing.x2
            else -> HigSpacing.x3
        }
        val sectionGap = when {
            ultraCompact -> HigSpacing.x1 + HigSpacing.half
            compactHeight -> HigSpacing.x2
            else -> HigSpacing.x3
        }
        val sleeveSize = when {
            ultraCompact -> 64.dp
            compactHeight -> 82.dp
            else -> 104.dp
        }
        val numeralSize = posterNumeralSize(
            digits = heroFigure.length,
            compactHeight = compactHeight,
            ultraCompact = ultraCompact,
        )

        RecapOrbitBackdrop(
            isFinale = false,
            isDark = colors.isDark,
            primary = scheme.primary,
            tertiary = scheme.tertiary,
            surface = scheme.surface,
            entrance = entrance,
            animate = animate,
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .heightIn(min = viewportHeight)
                .padding(horizontal = horizontalPad, vertical = verticalPad),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = adaptive.contentMaxWidth)
                    .fillMaxWidth()
                    .graphicsLayer {
                        if (animate) {
                            alpha = entrance.coerceIn(0f, 1f)
                            translationY = (1f - entrance) * 20f
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(sectionGap),
            ) {
                RecapPosterStamp(
                    periodText = cleanPeriod,
                    sideLabel = "SIDE A",
                    accentColor = scheme.primary,
                    dividerColor = colors.separator,
                )

                // Oversized editorial listening minutes centerpiece
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(if (ultraCompact) 2.dp else HigSpacing.half),
                ) {
                    Text(
                        text = if (hasPlays) summary.listenerPersona.uppercase(Locale.getDefault()) else "YOUR PRESSING",
                        style = MonoSmStyle.copy(letterSpacing = 1.6.sp),
                        color = scheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = heroFigure,
                        fontFamily = SuseFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = numeralSize,
                        lineHeight = numeralSize * 0.9f,
                        letterSpacing = (-(numeralSize.value * 0.032f)).sp,
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = if (ultraCompact) 18.dp else 26.dp, height = 3.dp)
                                .clip(CircleShape)
                                .background(scheme.primary),
                        )
                        Text(
                            text = heroUnit,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (ultraCompact) 15.sp else if (compactHeight) 18.sp else 22.sp,
                            lineHeight = if (ultraCompact) 18.sp else if (compactHeight) 22.sp else 26.sp,
                            letterSpacing = 1.8.sp,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.height(if (ultraCompact) 2.dp else HigSpacing.half))
                    Text(
                        text = metaLine,
                        style = MonoMdStyle.copy(
                            fontSize = if (ultraCompact) 11.sp else 12.sp,
                            letterSpacing = 0.2.sp,
                        ),
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Editorial vinyl sleeve teaser paired from a single track record
                if (featured != null || !ultraCompact) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(higHairline())
                            .background(colors.separator.copy(alpha = 0.55f)),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {}
                            .graphicsLayer {
                                if (animate) {
                                    val delayed = ((entrance - 0.12f) / 0.88f).coerceIn(0f, 1.04f)
                                    alpha = delayed.coerceIn(0f, 1f)
                                    translationY = (1f - delayed) * 26f
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (ultraCompact) HigSpacing.x2 else HigSpacing.x3),
                    ) {
                        RecapSleeveWithVinyl(
                            track = featured?.artworkTrack,
                            fallbackTitle = featured?.title.orEmpty(),
                            fallbackArtist = featured?.artist.orEmpty(),
                            contentDescription = if (featured != null) {
                                "Artwork for ${featured.title} by ${featured.artist}"
                            } else {
                                "Recap vinyl emblem"
                            },
                            sleeveSize = sleeveSize,
                            primary = scheme.primary,
                            tertiary = scheme.tertiary,
                            isDark = colors.isDark,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = when {
                                    featured?.isRecordedTop == true -> "TOP SPIN"
                                    featured != null -> "ON DECK"
                                    else -> "FIRST SPIN"
                                },
                                style = MonoSmStyle.copy(letterSpacing = 1.4.sp),
                                color = scheme.primary,
                                maxLines = 1,
                            )
                            Text(
                                text = featured?.title ?: "Ready when you are",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (ultraCompact) 16.sp else 19.sp,
                                lineHeight = if (ultraCompact) 20.sp else 23.sp,
                                letterSpacing = (-0.4).sp,
                                color = scheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = featured?.artist?.takeIf { it.isNotBlank() }
                                    ?: "Play music to shape this poster",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                fontSize = if (ultraCompact) 13.sp else 14.sp,
                                lineHeight = if (ultraCompact) 17.sp else 19.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .widthIn(max = adaptive.contentMaxWidth)
                    .fillMaxWidth()
                    .padding(top = sectionGap)
                    .graphicsLayer {
                        if (animate) {
                            val settled = ((entrance - 0.18f) / 0.82f).coerceIn(0f, 1.03f)
                            alpha = settled.coerceIn(0f, 1f)
                            translationY = (1f - settled) * 18f
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                RecapActionButton(
                    text = "Start recap",
                    leadingIcon = Icons.Filled.PlayArrow,
                    filled = true,
                    onClick = onStart,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Side B keepsake gig poster pairing top song, top artist, minutes, and persona with share/replay.
 */
@Composable
internal fun RecapFinale(
    summary: DazzWazzItSummary,
    topTrack: LibraryTrack?,
    periodLabel: String,
    onShareCard: () -> Unit,
    onReplay: () -> Unit,
) {
    val adaptive = LocalDazzitAdaptive.current
    val colors = rememberHigColors()
    val scheme = MaterialTheme.colorScheme
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val animate = motion.enabled && !deepPerf
    val entrance = rememberPosterEntrance(key = "finale_$periodLabel")
    val featured = remember(summary.topTracks, topTrack) {
        resolvePosterFeaturedTrack(summary, topTrack)
    }
    val topArtist = summary.topArtists.firstOrNull()
    val hasPlays = summary.totalPlays > 0
    val cleanPeriod = periodLabel.trim().ifEmpty { "Listening Recap" }.uppercase(Locale.getDefault())
    val posterCardShape = remember { ContinuousRoundedShape(HigRadius.sheet) }
    val cardBg = scheme.surfaceContainerLowest.copy(alpha = if (colors.isDark) 0.94f else 0.97f)
    val cardBorderColor = if (colors.isDark) {
        scheme.primary.copy(alpha = 0.32f)
    } else {
        colors.separator.copy(alpha = 0.55f)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
    ) {
        val viewportHeight = maxHeight
        val compactHeight = maxHeight < 460.dp || adaptive.isTinyScreen
        val ultraCompact = maxHeight < 340.dp || maxWidth < 340.dp
        val stackButtons = maxWidth < 310.dp
        val stackTopSection = maxWidth < 290.dp
        val horizontalPad = if (ultraCompact) HigSpacing.x2 else adaptive.horizontalPadding
        val verticalPad = when {
            ultraCompact -> HigSpacing.x1
            compactHeight -> HigSpacing.x2
            else -> HigSpacing.x3
        }
        val cardPad = when {
            ultraCompact -> HigSpacing.x2
            compactHeight -> HigSpacing.x2 + HigSpacing.half
            else -> HigSpacing.x3
        }
        val sleeveSize = when {
            ultraCompact -> 66.dp
            compactHeight -> 80.dp
            else -> 98.dp
        }
        val hairline = higHairline()

        RecapOrbitBackdrop(
            isFinale = true,
            isDark = colors.isDark,
            primary = scheme.primary,
            tertiary = scheme.tertiary,
            surface = scheme.surface,
            entrance = entrance,
            animate = animate,
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .heightIn(min = viewportHeight)
                .padding(horizontal = horizontalPad, vertical = verticalPad),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = adaptive.contentMaxWidth)
                    .fillMaxWidth()
                    .graphicsLayer {
                        if (animate) {
                            alpha = entrance.coerceIn(0f, 1f)
                            translationY = (1f - entrance) * 20f
                            val s = 0.97f + 0.03f * entrance.coerceIn(0f, 1f)
                            scaleX = s
                            scaleY = s
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(if (ultraCompact) HigSpacing.x1 else HigSpacing.x2),
            ) {
                RecapPosterStamp(
                    periodText = cleanPeriod,
                    sideLabel = "SIDE B · KEEPSAKE",
                    accentColor = scheme.tertiary,
                    dividerColor = colors.separator,
                )

                // Cohesive framed gig-poster keepsake
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(posterCardShape)
                        .background(cardBg, posterCardShape)
                        .border(width = 1.dp, color = cardBorderColor, shape = posterCardShape),
                ) {
                    // Subtle printed vinyl arcs clipped inside the keepsake corner
                    Canvas(modifier = Modifier.matchParentSize()) {
                        if (size.minDimension <= 0f) return@Canvas
                        val origin = Offset(size.width * 0.96f, size.height * 0.06f)
                        val maxR = size.minDimension * 0.62f
                        val grooveAlpha = if (colors.isDark) 0.14f else 0.12f
                        for (i in 1..6) {
                            drawCircle(
                                color = scheme.primary.copy(alpha = grooveAlpha * (1f - i * 0.1f)),
                                radius = maxR * (0.28f + i * 0.12f),
                                center = origin,
                                style = Stroke(width = if (i == 3) 2.5.dp.toPx() else 1.dp.toPx()),
                            )
                        }
                        drawArc(
                            color = scheme.tertiary.copy(alpha = if (colors.isDark) 0.24f else 0.18f),
                            startAngle = 100f,
                            sweepAngle = 72f,
                            useCenter = false,
                            topLeft = Offset(origin.x - maxR * 0.72f, origin.y - maxR * 0.72f),
                            size = Size(maxR * 1.44f, maxR * 1.44f),
                            style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(cardPad),
                        verticalArrangement = Arrangement.spacedBy(if (ultraCompact) HigSpacing.x1 + HigSpacing.half else HigSpacing.x2),
                    ) {
                        // Top keepsake header: artwork sleeve + editorial persona
                        if (stackTopSection) {
                            Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                                RecapSleeveWithVinyl(
                                    track = featured?.artworkTrack,
                                    fallbackTitle = featured?.title.orEmpty(),
                                    fallbackArtist = featured?.artist.orEmpty(),
                                    contentDescription = if (featured != null) {
                                        "Artwork for ${featured.title} by ${featured.artist}"
                                    } else {
                                        "Keepsake vinyl emblem"
                                    },
                                    sleeveSize = sleeveSize,
                                    primary = scheme.primary,
                                    tertiary = scheme.tertiary,
                                    isDark = colors.isDark,
                                )
                                PersonaHeadlineBlock(
                                    persona = summary.listenerPersona,
                                    subtitle = if (hasPlays) summary.peakHourLabel.takeIf { it != "Anytime" } else null,
                                    ultraCompact = ultraCompact,
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (ultraCompact) HigSpacing.x2 else HigSpacing.x3),
                            ) {
                                RecapSleeveWithVinyl(
                                    track = featured?.artworkTrack,
                                    fallbackTitle = featured?.title.orEmpty(),
                                    fallbackArtist = featured?.artist.orEmpty(),
                                    contentDescription = if (featured != null) {
                                        "Artwork for ${featured.title} by ${featured.artist}"
                                    } else {
                                        "Keepsake vinyl emblem"
                                    },
                                    sleeveSize = sleeveSize,
                                    primary = scheme.primary,
                                    tertiary = scheme.tertiary,
                                    isDark = colors.isDark,
                                )
                                PersonaHeadlineBlock(
                                    persona = summary.listenerPersona,
                                    subtitle = if (hasPlays) summary.peakHourLabel.takeIf { it != "Anytime" } else null,
                                    ultraCompact = ultraCompact,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(hairline)
                                .background(colors.separator.copy(alpha = 0.55f)),
                        )

                        // Gig-poster lineup rows (whitespace + hairlines, zero card-soup)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {},
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = when {
                                    featured?.isRecordedTop == true -> "TOP SONG"
                                    featured != null -> "ON DECK"
                                    else -> "TOP SONG"
                                },
                                style = MonoSmStyle.copy(letterSpacing = 1.4.sp),
                                color = scheme.primary,
                            )
                            Text(
                                text = featured?.title ?: "Waiting for your first spin",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (ultraCompact) 17.sp else 20.sp,
                                lineHeight = if (ultraCompact) 21.sp else 24.sp,
                                letterSpacing = (-0.5).sp,
                                color = scheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (featured != null && featured.artist.isNotBlank()) {
                                Text(
                                    text = featured.artist,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = if (ultraCompact) 13.sp else 14.sp,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(hairline)
                                .background(colors.separator.copy(alpha = 0.45f)),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {},
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = HigSpacing.x1),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "TOP ARTIST",
                                    style = MonoSmStyle.copy(letterSpacing = 1.4.sp),
                                    color = scheme.tertiary,
                                )
                                Text(
                                    text = topArtist?.artist?.takeIf { it.isNotBlank() } ?: "Builds as you listen",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = if (ultraCompact) 16.sp else 18.sp,
                                    lineHeight = if (ultraCompact) 20.sp else 22.sp,
                                    letterSpacing = (-0.35).sp,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (topArtist != null && topArtist.plays > 0) {
                                Text(
                                    text = "${formatGroupedCount(topArtist.plays)} ${pluralLabel(topArtist.plays, "play", "plays")}",
                                    style = MonoSmStyle,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(hairline)
                                .background(colors.separator.copy(alpha = 0.45f)),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {},
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (summary.totalMinutes == 1) "MINUTE" else "MINUTES",
                                    style = MonoSmStyle.copy(letterSpacing = 1.4.sp),
                                    color = scheme.primary,
                                )
                                if (hasPlays && summary.totalMinutes >= 60) {
                                    Text(
                                        text = summary.formattedDuration,
                                        style = MonoSmStyle,
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = when {
                                    summary.totalMinutes > 0 -> formatGroupedCount(summary.totalMinutes)
                                    hasPlays -> summary.formattedDuration.ifBlank { "<1m" }
                                    else -> "0"
                                },
                                fontFamily = SuseFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (ultraCompact) 32.sp else if (compactHeight) 38.sp else 46.sp,
                                lineHeight = if (ultraCompact) 34.sp else if (compactHeight) 40.sp else 48.sp,
                                letterSpacing = (-1.6).sp,
                                color = scheme.onSurface,
                                maxLines = 1,
                            )
                        }

                        // Perforated ticket sign-off
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                        ) {
                            drawLine(
                                color = colors.separator.copy(alpha = 0.55f),
                                start = Offset(0f, size.height / 2f),
                                end = Offset(size.width, size.height / 2f),
                                strokeWidth = hairline.toPx().coerceAtLeast(1f),
                                pathEffect = PathEffect.dashPathEffect(
                                    floatArrayOf(6.dp.toPx(), 4.dp.toPx()),
                                ),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "DAZZ IT! · $cleanPeriod",
                                style = MonoSmStyle.copy(letterSpacing = 0.9.sp),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = HigSpacing.x1),
                            )
                            if (hasPlays) {
                                Text(
                                    text = buildString {
                                        append("${formatGroupedCount(summary.totalPlays)} ${pluralLabel(summary.totalPlays, "play", "plays")}")
                                        if (summary.activeDaysCount > 0) {
                                            append(" · ${formatGroupedCount(summary.activeDaysCount)}d")
                                        }
                                    },
                                    style = MonoSmStyle,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Single filled primary CTA paired with hairline secondary action
            Box(
                modifier = Modifier
                    .widthIn(max = adaptive.contentMaxWidth)
                    .fillMaxWidth()
                    .padding(top = if (ultraCompact) HigSpacing.x1 + HigSpacing.half else HigSpacing.x2)
                    .graphicsLayer {
                        if (animate) {
                            val settled = ((entrance - 0.16f) / 0.84f).coerceIn(0f, 1.03f)
                            alpha = settled.coerceIn(0f, 1f)
                            translationY = (1f - settled) * 16f
                        }
                    },
            ) {
                if (stackButtons) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                    ) {
                        RecapActionButton(
                            text = "Share card",
                            leadingIcon = Icons.Outlined.Share,
                            filled = true,
                            onClick = onShareCard,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        RecapActionButton(
                            text = "Replay",
                            leadingIcon = Icons.Outlined.Refresh,
                            filled = false,
                            onClick = onReplay,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1 + HigSpacing.half),
                    ) {
                        RecapActionButton(
                            text = "Share card",
                            leadingIcon = Icons.Outlined.Share,
                            filled = true,
                            onClick = onShareCard,
                            modifier = Modifier.weight(1f),
                        )
                        RecapActionButton(
                            text = "Replay",
                            leadingIcon = Icons.Outlined.Refresh,
                            filled = false,
                            onClick = onReplay,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonaHeadlineBlock(
    persona: String,
    subtitle: String?,
    ultraCompact: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = "LISTENER PERSONA",
            style = MonoSmStyle.copy(letterSpacing = 1.4.sp),
            color = scheme.tertiary,
            maxLines = 1,
        )
        Text(
            text = persona.ifBlank { "Studio Explorer" },
            fontFamily = SuseFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = if (ultraCompact) 22.sp else 27.sp,
            lineHeight = if (ultraCompact) 25.sp else 30.sp,
            letterSpacing = (-0.9).sp,
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = "Peak · $subtitle",
                style = MonoSmStyle,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RecapPosterStamp(
    periodText: String,
    sideLabel: String,
    accentColor: Color,
    dividerColor: Color,
) {
    val hairline = higHairline()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(accentColor),
        )
        Text(
            text = periodText,
            style = MonoSmStyle.copy(letterSpacing = 1.2.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(hairline)
                .background(dividerColor.copy(alpha = 0.55f)),
        )
        Text(
            text = sideLabel,
            style = MonoSmStyle.copy(letterSpacing = 1.2.sp),
            color = accentColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun RecapActionButton(
    text: String,
    leadingIcon: ImageVector,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    val bg = if (filled) {
        scheme.primary
    } else {
        scheme.surfaceContainerHigh.copy(alpha = if (colors.isDark) 0.9f else 0.95f)
    }
    val fg = if (filled) {
        contrastingInk(scheme.primary)
    } else {
        scheme.onSurface
    }
    val borderMod = if (filled) {
        Modifier
    } else {
        Modifier.border(
            width = higHairline(),
            color = colors.separator.copy(alpha = 0.7f),
            shape = CircleShape,
        )
    }

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = HigSpacing.x6)
            .heightIn(min = HigSpacing.x6)
            .higPressable(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
                role = Role.Button,
            )
            .clip(CircleShape)
            .background(bg, CircleShape)
            .then(borderMod)
            .padding(horizontal = HigSpacing.x2, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = text,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            lineHeight = 19.sp,
            letterSpacing = (-0.2).sp,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Square poster sleeve with a grooved vinyl disc peeking out from the right edge.
 * Uses cached embedded artwork or remote coverUrl with an intentional geometric fallback.
 */
@Composable
private fun RecapSleeveWithVinyl(
    track: LibraryTrack?,
    fallbackTitle: String,
    fallbackArtist: String,
    contentDescription: String,
    sleeveSize: Dp,
    primary: Color,
    tertiary: Color,
    isDark: Boolean,
) {
    val discPeek = sleeveSize * 0.28f
    val sleeveShape = remember { ContinuousRoundedShape(HigRadius.group) }
    val hairline = higHairline()
    Box(
        modifier = Modifier
            .size(width = sleeveSize + discPeek, height = sleeveSize),
        contentAlignment = Alignment.CenterStart,
    ) {
        // Peeking grooved vinyl record
        Canvas(
            modifier = Modifier
                .size(sleeveSize * 0.9f)
                .align(Alignment.CenterEnd),
        ) {
            if (size.minDimension <= 0f) return@Canvas
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f
            val discColor = if (isDark) Color(0xFF17171B) else Color(0xFF1E1F24)
            drawCircle(color = discColor, radius = r, center = c)
            for (ring in 1..4) {
                val frac = 0.48f + ring * 0.115f
                drawCircle(
                    color = if (ring == 3) primary.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.14f),
                    radius = r * frac,
                    center = c,
                    style = Stroke(width = if (ring == 3) 1.5.dp.toPx() else 0.8.dp.toPx()),
                )
            }
            // Sheen arc
            drawArc(
                color = Color.White.copy(alpha = 0.18f),
                startAngle = -55f,
                sweepAngle = 52f,
                useCenter = false,
                topLeft = Offset(c.x - r * 0.82f, c.y - r * 0.82f),
                size = Size(r * 1.64f, r * 1.64f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
            )
            // Center label in tertiary accent + spindle hole
            drawCircle(color = tertiary, radius = r * 0.34f, center = c)
            drawCircle(color = discColor, radius = r * 0.08f, center = c)
        }

        // Front artwork sleeve with intentional geometric groove fallback
        Box(
            modifier = Modifier
                .size(sleeveSize)
                .clip(sleeveShape)
                .border(
                    width = hairline,
                    color = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.12f),
                    shape = sleeveShape,
                ),
        ) {
            RecapPosterArtworkFallback(
                title = fallbackTitle,
                artist = fallbackArtist,
                primary = primary,
                tertiary = tertiary,
                isDark = isDark,
                modifier = Modifier.fillMaxSize(),
            )
            if (track != null && !track.streamUnavailable) {
                RecapResolvedArtworkOverlay(
                    track = track,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun RecapResolvedArtworkOverlay(
    track: LibraryTrack,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val deepPerf = LocalDeepPerformanceMode.current
    val perfProfile = remember(context) { LowEndChipsetProfile.detect(context) }
    val maxDimPx = if (perfProfile.isWeakChipset || deepPerf) {
        minOf(256, if (perfProfile.recommendedArtworkMaxPx > 0) perfProfile.recommendedArtworkMaxPx else 256)
    } else {
        512
    }
    val uriKey = track.uri?.toString()
    val artRevision by EmbeddedArtCache.revision.collectAsState()
    val artState = remember(uriKey, maxDimPx, artRevision) {
        mutableStateOf(track.uri?.let { EmbeddedArtCache.getBestCached(it, maxDimPx) })
    }
    LaunchedEffect(uriKey, maxDimPx, artRevision) {
        val uri = track.uri
        if (uri != null && EmbeddedArtCache.getCached(uri, maxDimPx) == null && !EmbeddedArtCache.isKnownMiss(uri)) {
            EmbeddedArtCache.load(context, uri, maxDimPx)?.let { loaded ->
                artState.value = loaded
            }
        }
    }
    remember(context) { AudioUiEnhancementPrefs.ensureLoaded(context) }
    val enhancementState by AudioUiEnhancementPrefs.state.collectAsState()
    val scale = if (enhancementState.fitArtworkNoCrop) ContentScale.Fit else ContentScale.Crop
    val bitmap = artState.value

    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = scale,
            modifier = modifier,
        )
    } else if (track.coverUrl.isNotBlank()) {
        val upgradedUrl = remember(track.coverUrl) { upgradeYouTubeArtworkUrl(track.coverUrl) }
        AsyncImage(
            model = upgradedUrl,
            contentDescription = contentDescription,
            contentScale = scale,
            modifier = modifier,
        )
    }
}

@Composable
private fun RecapPosterArtworkFallback(
    title: String,
    artist: String,
    primary: Color,
    tertiary: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val initials = remember(title, artist) { posterInitials(title, artist) }
    val bgTop = if (isDark) scheme.surfaceContainerHigh else scheme.surfaceContainer
    val bgBottom = if (isDark) scheme.surfaceContainerLowest else scheme.surfaceContainerHigh

    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(
                    bgTop,
                    primary.copy(alpha = if (isDark) 0.30f else 0.22f),
                    bgBottom,
                ),
            ),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.minDimension <= 0f) return@Canvas
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f
            val strokeBase = if (isDark) Color.White else Color.Black
            for (i in 1..4) {
                drawCircle(
                    color = strokeBase.copy(alpha = 0.08f + (i % 2) * 0.04f),
                    radius = r * (0.34f + i * 0.16f),
                    center = c,
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
            drawArc(
                color = tertiary.copy(alpha = if (isDark) 0.65f else 0.50f),
                startAngle = 200f,
                sweepAngle = 95f,
                useCenter = false,
                topLeft = Offset(c.x - r * 0.72f, c.y - r * 0.72f),
                size = Size(r * 1.44f, r * 1.44f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        if (initials.isNotEmpty()) {
            Text(
                text = initials,
                fontFamily = SuseFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                letterSpacing = (-0.8).sp,
                color = scheme.onSurface,
                maxLines = 1,
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Album,
                contentDescription = null,
                tint = primary,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

/**
 * Pure vector orbiting vinyl groove poster backdrop in theme primary & tertiary.
 * No continuous loop: settles cleanly on entrance via spring and snaps in reduced/perf modes.
 */
@Composable
private fun RecapOrbitBackdrop(
    isFinale: Boolean,
    isDark: Boolean,
    primary: Color,
    tertiary: Color,
    surface: Color,
    entrance: Float,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier.graphicsLayer {
            if (animate) {
                alpha = 0.35f + 0.65f * entrance.coerceIn(0f, 1f)
                val s = 0.94f + 0.06f * entrance.coerceIn(0f, 1.03f)
                scaleX = s
                scaleY = s
                rotationZ = (if (isFinale) -5f else 5f) * (1f - entrance)
            }
        },
    ) {
        val w = size.width
        val h = size.height
        val minDim = size.minDimension
        if (minDim <= 0f) return@Canvas
        val primaryOrigin = if (isFinale) Offset(w * 0.94f, h * 0.88f) else Offset(w * 0.96f, h * 0.14f)
        val tertiaryOrigin = if (isFinale) Offset(w * 0.06f, h * 0.16f) else Offset(w * 0.04f, h * 0.84f)
        val primaryBaseAlpha = if (isDark) 0.22f else 0.16f
        val tertiaryBaseAlpha = if (isDark) 0.20f else 0.15f

        // Soft tonal washes anchoring each orbital pole
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primary.copy(alpha = primaryBaseAlpha * 0.95f), Color.Transparent),
                center = primaryOrigin,
                radius = minDim * 0.95f,
            ),
            center = primaryOrigin,
            radius = minDim * 0.95f,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tertiary.copy(alpha = tertiaryBaseAlpha * 0.85f), Color.Transparent),
                center = tertiaryOrigin,
                radius = minDim * 0.82f,
            ),
            center = tertiaryOrigin,
            radius = minDim * 0.82f,
        )

        // Primary concentric vinyl grooves
        val primaryRadii = floatArrayOf(0.28f, 0.37f, 0.46f, 0.56f, 0.67f, 0.79f)
        primaryRadii.forEachIndexed { idx, frac ->
            val r = minDim * frac
            val isAccentBand = idx == 2 || idx == 5
            drawCircle(
                color = primary.copy(
                    alpha = if (isAccentBand) primaryBaseAlpha * 1.45f else primaryBaseAlpha * 0.72f,
                ),
                radius = r,
                center = primaryOrigin,
                style = Stroke(
                    width = if (idx == 2) 3.dp.toPx() else if (idx == 5) 1.5.dp.toPx() else 1.dp.toPx(),
                ),
            )
        }

        // Bold sweeping orbital crescent in primary
        val sweepR = minDim * 0.61f
        drawArc(
            color = primary.copy(alpha = if (isDark) 0.36f else 0.26f),
            startAngle = if (isFinale) 170f else 92f,
            sweepAngle = 86f,
            useCenter = false,
            topLeft = Offset(primaryOrigin.x - sweepR, primaryOrigin.y - sweepR),
            size = Size(sweepR * 2f, sweepR * 2f),
            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round),
        )

        // Orbiting satellite dots along the primary groove
        val dotAnglesDeg = if (isFinale) floatArrayOf(196f, 232f) else floatArrayOf(118f, 152f)
        dotAnglesDeg.forEachIndexed { idx, deg ->
            val rad = deg * (PI / 180.0)
            val orbitR = minDim * if (idx == 0) 0.46f else 0.67f
            val dotPos = Offset(
                x = primaryOrigin.x + (cos(rad) * orbitR).toFloat(),
                y = primaryOrigin.y + (sin(rad) * orbitR).toFloat(),
            )
            drawCircle(
                color = if (idx == 0) tertiary.copy(alpha = 0.75f) else primary.copy(alpha = 0.75f),
                radius = if (idx == 0) 5.dp.toPx() else 3.5.dp.toPx(),
                center = dotPos,
            )
            drawCircle(
                color = surface.copy(alpha = 0.9f),
                radius = 1.6.dp.toPx(),
                center = dotPos,
            )
        }

        // Counter-orbiting tertiary vinyl arcs
        val tertiaryRadii = floatArrayOf(0.24f, 0.34f, 0.45f, 0.58f)
        tertiaryRadii.forEachIndexed { idx, frac ->
            val r = minDim * frac
            drawCircle(
                color = tertiary.copy(
                    alpha = if (idx == 1) tertiaryBaseAlpha * 1.4f else tertiaryBaseAlpha * 0.7f,
                ),
                radius = r,
                center = tertiaryOrigin,
                style = Stroke(width = if (idx == 1) 2.2.dp.toPx() else 1.dp.toPx()),
            )
        }

        // Bold sweeping orbital crescent in tertiary
        val tSweepR = minDim * 0.51f
        drawArc(
            color = tertiary.copy(alpha = if (isDark) 0.34f else 0.24f),
            startAngle = if (isFinale) -12f else -96f,
            sweepAngle = 74f,
            useCenter = false,
            topLeft = Offset(tertiaryOrigin.x - tSweepR, tertiaryOrigin.y - tSweepR),
            size = Size(tSweepR * 2f, tSweepR * 2f),
            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}
