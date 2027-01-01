package app.dazzit.player.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SentimentNeutral
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigColors
import app.dazzit.player.ui.hig.HigProgressBar
import app.dazzit.player.ui.hig.HigProgressTone
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.SourceCodeProFontFamily
import coil.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val IZ_SKIP_SENTINEL = "SKIPPED"
private val IzDestructiveRed = Color(0xFFFF453A)
private val IzGold = Color(0xFFFFD166)
private val IzElectricCyan = Color(0xFF38BDF8)
private val IzPrismaticPink = Color(0xFFF472B6)
private val IzViolet = Color(0xFFA78BFA)

internal data class IzDailyBest(
    val date: String,
    val score: Int,
    val correct: Int,
    val rounds: Int,
    val bestStreak: Int,
    val grade: String,
    val history: List<Int>,
)

private fun izContrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

private fun izWorstCardBg(colors: HigColors): Color =
    if (colors.isDark) colors.secondaryGroupedBackground else colors.groupedBackground

internal fun izReadableColor(
    foreground: Color,
    background: Color,
    minRatio: Float = 4.5f,
): Color {
    val resolvedFg = if (foreground.alpha < 1f) foreground.compositeOver(background) else foreground
    if (izContrastRatio(resolvedFg, background) >= minRatio) return resolvedFg
    val target = if (background.luminance() > 0.45f) Color(0xFF0A0D12) else Color.White
    for (step in 1..20) {
        val candidate = lerp(resolvedFg, target, step / 20f)
        if (izContrastRatio(candidate, background) >= minRatio) return candidate
    }
    return target
}

private fun izSecondaryInk(colors: HigColors, background: Color): Color =
    izReadableColor(colors.secondaryLabel, background, 5.5f)

internal fun izTertiaryInk(colors: HigColors, background: Color): Color =
    izReadableColor(colors.tertiaryLabel, background, 4.5f)

internal fun izAccentOnColor(accent: Color): Color {
    val darkInk = Color(0xFF0A0D12)
    val lightInk = Color.White
    return if (izContrastRatio(accent, darkInk) >= izContrastRatio(accent, lightInk)) darkInk else lightInk
}

internal fun izGradeColor(grade: String, colors: HigColors): Color {
    val bg = izWorstCardBg(colors)
    val base = when (grade) {
        "S+", "S" -> if (colors.isDark) IzGold else Color(0xFFB36B00)
        "A+", "A" -> colors.systemGreen
        "B" -> colors.accent
        "C" -> if (colors.isDark) Color(0xFFB8A1FF) else Color(0xFF6D28D9)
        "D" -> colors.systemRed
        else -> colors.secondaryLabel
    }
    return izReadableColor(base, bg)
}

internal fun izCelebrationColor(tier: IzCelebrationTier, accent: Color, colors: HigColors): Color =
    when (tier) {
        IzCelebrationTier.MYTHIC -> IzGold
        IzCelebrationTier.INSANE -> IzElectricCyan
        IzCelebrationTier.FAST -> colors.systemGreen
        IzCelebrationTier.MID -> accent
        IzCelebrationTier.CLUTCH -> Color(0xFFFBBF24)
    }

internal fun izRecapPalette(tier: IzRecapTier, colors: HigColors): Pair<Color, ImageVector> =
    when (tier) {
        IzRecapTier.GODLIKE -> IzGold to Icons.Outlined.AutoAwesome
        IzRecapTier.SUB_SECOND_SAVANT -> IzElectricCyan to Icons.Outlined.Bolt
        IzRecapTier.PERFECT_SNIPER -> IzPrismaticPink to Icons.Outlined.Star
        IzRecapTier.BUZZER_SWEEP -> Color(0xFFFBBF24) to Icons.Outlined.Timer
        IzRecapTier.PERFECT -> colors.systemGreen to Icons.Outlined.EmojiEvents
        IzRecapTier.GREAT -> colors.accent to Icons.Outlined.Check
        IzRecapTier.CLUTCH_PARTIAL -> IzViolet to Icons.Outlined.Shield
        IzRecapTier.ZERO -> colors.secondaryLabel to Icons.Outlined.SentimentNeutral
    }

internal fun izBuildSpoilerFreeShare(
    modeLabel: String,
    session: IzSession,
    grade: String,
    stepLabels: List<String>,
    stepCount: Int,
    unscoredTag: String? = null,
): String = buildString {
    append("Iz Dazz It? · ")
    append(modeLabel)
    if (!unscoredTag.isNullOrBlank()) {
        append(" [")
        append(unscoredTag)
        append(']')
    }
    append('\n')
    append("Score ")
    append(session.score)
    append(" · ")
    append(session.correct)
    append('/')
    append(session.rounds)
    append(" · Grade ")
    append(grade)
    append(" · Streak ")
    append(session.bestStreak)
    session.history.forEachIndexed { idx, step ->
        append('\n')
        append(idx + 1)
        append(". ")
        if (step in 1..stepCount) {
            repeat(step) { append('■') }
            repeat(stepCount - step) { append('□') }
            val label = stepLabels.getOrNull(step - 1)
            if (label != null) {
                append(" (")
                append(label)
                append(')')
            }
        } else {
            repeat(stepCount) { append('×') }
            append(" (Miss)")
        }
    }
}

private enum class IzActionTone {
    Filled,
    Tinted,
    Gray,
}

@Composable
internal fun IzActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
    isTiny: Boolean = false,
    isFilled: Boolean = true,
    isTinted: Boolean = false,
) {
    val colors = rememberHigColors()
    val tone = when {
        isFilled -> IzActionTone.Filled
        isTinted -> IzActionTone.Tinted
        else -> IzActionTone.Gray
    }
    val container = when (tone) {
        IzActionTone.Filled -> accent
        IzActionTone.Tinted -> accent.copy(alpha = 0.16f)
        IzActionTone.Gray -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    }
    val fg = when (tone) {
        IzActionTone.Filled -> izAccentOnColor(accent)
        IzActionTone.Tinted -> izReadableColor(accent, container.compositeOver(izWorstCardBg(colors)))
        IzActionTone.Gray -> MaterialTheme.colorScheme.onSurface
    }
    val shape = ContinuousRoundedShape(HigRadius.control)
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .heightIn(min = HigSpacing.minTouch)
            .clip(shape)
            .background(container, shape)
            .higPressable(
                onClick = onClick,
                enabled = enabled,
                role = Role.Button,
                pressedScale = 0.95f,
            )
            .padding(horizontal = if (isTiny) HigSpacing.x1 + 2.dp else HigSpacing.x2, vertical = HigSpacing.x1),
        horizontalArrangement = Arrangement.spacedBy(HigSpacing.half + 2.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(if (isTiny) 16.dp else 18.dp),
            )
        }
        Text(
            text = text,
            style = (if (isTiny) HigType.footnote else HigType.subheadline).copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Matches [app.dazzit.player.ui.hig.HigArmAndConfirmButton]:
 * - Idle: compact icon circle (`Close` in Lobby, `ArrowBack` in active game/recap).
 * - Armed (5,000 ms): Apple red `#FF453A` pill with horizontal shake (`-5f..5f`, `72ms` reverse)
 *   showing `"Forfeit?"` during a scored Daily run or `"Tap to exit"` otherwise.
 */
@Composable
internal fun IzConfirmExitButton(
    armed: Boolean,
    isActiveGame: Boolean,
    armedLabel: String,
    colors: HigColors,
    animate: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor by animateColorAsState(
        targetValue = if (armed) IzDestructiveRed else colors.fill,
        animationSpec = if (animate) higSmoothSpring() else snap(),
        label = "izExitBg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (armed) Color.White else colors.label,
        animationSpec = if (animate) higSmoothSpring() else snap(),
        label = "izExitFg",
    )
    val shakeTransition = rememberInfiniteTransition(label = "izExitShake")
    val shakeOffsetPx by if (armed && animate) {
        shakeTransition.animateFloat(
            initialValue = -5f,
            targetValue = 5f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 72, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "izExitShakeX",
        )
    } else {
        remember { mutableStateOf(0f) }
    }
    val popScale = remember { Animatable(1f) }
    val snappy = higSnappySpring<Float>()
    LaunchedEffect(armed, animate) {
        if (armed && animate) {
            popScale.snapTo(0.92f)
            popScale.animateTo(1f, snappy)
        } else {
            popScale.snapTo(1f)
        }
    }

    Row(
        modifier = modifier
            .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
            .graphicsLayer {
                translationX = if (armed) shakeOffsetPx else 0f
                scaleX = popScale.value
                scaleY = popScale.value
            }
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .border(
                width = higHairline(),
                color = if (armed) IzDestructiveRed.copy(alpha = 0.85f) else colors.separator.copy(alpha = 0.3f),
                shape = CircleShape,
            )
            .higPressable(
                onClick = onClick,
                role = Role.Button,
                pressedScale = 0.94f,
            )
            .padding(horizontal = if (armed) 14.dp else 10.dp, vertical = 8.dp)
            .semantics {
                contentDescription = when {
                    armed -> "$armedLabel Tap again to confirm exit."
                    isActiveGame -> "Back to modes"
                    else -> "Close Iz Dazz It?"
                }
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = when {
                armed -> Icons.Outlined.WarningAmber
                isActiveGame -> Icons.AutoMirrored.Outlined.ArrowBack
                else -> Icons.Outlined.Close
            },
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(if (armed) 18.dp else 20.dp),
        )
        if (armed) {
            Text(
                text = armedLabel,
                style = HigType.caption1.copy(fontWeight = FontWeight.Bold),
                color = fgColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun IzHudStrip(
    session: IzSession,
    currentGrade: String,
    bestLabel: String,
    bestValue: String,
    bestValueColor: Color,
    isTiny: Boolean,
    colors: HigColors,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = ContinuousRoundedShape(HigRadius.group)
    val cardBg = colors.secondaryGroupedBackground
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg, shape)
            .border(higHairline(), colors.separator.copy(alpha = 0.45f), shape)
            .padding(
                horizontal = if (isTiny) HigSpacing.x1 else HigSpacing.x2,
                vertical = if (isTiny) HigSpacing.half + 2.dp else 10.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IzHudMetric(
            label = "SCORE",
            value = "${session.score}",
            sub = null,
            valueColor = colors.label,
            isTiny = isTiny,
            colors = colors,
            animate = animate,
            modifier = Modifier.weight(1f),
        )
        IzHudMetric(
            label = "STREAK",
            value = "${session.streak}",
            sub = if (session.bestStreak > 0) "Best ${session.bestStreak}" else null,
            valueColor = if (session.streak > 0) izReadableColor(colors.accent, cardBg) else colors.label,
            isTiny = isTiny,
            colors = colors,
            animate = animate,
            modifier = Modifier.weight(1f),
        )
        IzHudMetric(
            label = "GRADE",
            value = currentGrade,
            sub = if (session.rounds > 0) "${session.correct}/${session.rounds}" else null,
            valueColor = izGradeColor(currentGrade, colors),
            isTiny = isTiny,
            colors = colors,
            animate = animate,
            modifier = Modifier.weight(1f),
        )
        IzHudMetric(
            label = bestLabel,
            value = bestValue,
            sub = null,
            valueColor = izReadableColor(bestValueColor, cardBg),
            isTiny = isTiny,
            colors = colors,
            animate = animate,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun IzHudMetric(
    label: String,
    value: String,
    sub: String?,
    valueColor: Color,
    isTiny: Boolean,
    colors: HigColors,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val cardBg = colors.secondaryGroupedBackground
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = buildString {
                append(label.lowercase())
                append(' ')
                append(value)
                if (!sub.isNullOrBlank()) {
                    append(", ")
                    append(sub)
                }
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = HigType.caption2.copy(
                fontSize = if (isTiny) 10.sp else HigType.caption2.fontSize,
                letterSpacing = if (isTiny) 0.2.sp else 0.8.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = izTertiaryInk(colors, cardBg),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val snappyFade = if (animate) app.dazzit.player.ui.hig.higSnappySpring<Float>() else snap()
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                if (animate) {
                    (slideInVertically { -it / 2 } + fadeIn(snappyFade)) togetherWith
                        (slideOutVertically { it / 2 } + fadeOut(snappyFade))
                } else {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                }
            },
            label = "hud_$label",
        ) { current ->
            Text(
                text = current,
                style = (if (isTiny) HigType.headline else HigType.title3).copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!sub.isNullOrBlank()) {
            Text(
                text = sub,
                style = HigType.caption2.copy(fontFeatureSettings = "tnum"),
                color = izSecondaryInk(colors, cardBg),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun IzDailyHeroCard(
    formattedDate: String,
    availableCount: Int,
    stepCount: Int,
    dailyBest: IzDailyBest?,
    dailyAttemptState: IzDailyAttemptState,
    dailyNotice: String?,
    isTiny: Boolean,
    colors: HigColors,
    onPlayDaily: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = ContinuousRoundedShape(HigRadius.sheet)
    val isForfeited = dailyAttemptState == IzDailyAttemptState.FORFEITED
    val isCompleted = dailyAttemptState == IzDailyAttemptState.COMPLETED
    val isPractice = isForfeited || isCompleted
    val heroAccent = if (isForfeited) IzDestructiveRed else colors.accent
    val accentTint = heroAccent.copy(alpha = if (colors.isDark) 0.14f else 0.08f)
    val cardBg = accentTint.compositeOver(colors.secondaryGroupedBackground)
    val accentInk = izReadableColor(heroAccent, cardBg)
    val secondaryInk = izSecondaryInk(colors, cardBg)
    val iconBg = heroAccent.copy(alpha = 0.18f).compositeOver(cardBg)
    val iconInk = izReadableColor(heroAccent, iconBg)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.secondaryGroupedBackground, shape)
            .background(accentTint, shape)
            .border(higHairline(), heroAccent.copy(alpha = 0.45f), shape)
            .padding(if (isTiny) HigSpacing.x1 + 4.dp else HigSpacing.x2),
        verticalArrangement = Arrangement.spacedBy(if (isTiny) HigSpacing.x1 else 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1 + 4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(if (isTiny) 40.dp else 46.dp)
                    .clip(ContinuousRoundedShape(HigRadius.control))
                    .background(heroAccent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isForfeited) Icons.Outlined.WarningAmber else Icons.Outlined.LibraryMusic,
                    contentDescription = null,
                    tint = iconInk,
                    modifier = Modifier.size(if (isTiny) 20.dp else 24.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = if (isTiny) 0.4.sp else 0.9.sp,
                                color = accentInk,
                            ),
                        ) {
                            append(if (isForfeited) "DAILY FORFEITED" else "DAILY CHALLENGE")
                        }
                        append("  ")
                        withStyle(SpanStyle(color = secondaryInk)) {
                            append(formattedDate)
                        }
                    },
                    style = HigType.caption2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Today's Local 5",
                    style = (if (isTiny) HigType.headline else HigType.title3).copy(fontWeight = FontWeight.Bold),
                    color = colors.label,
                    maxLines = if (isTiny) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (availableCount > 0) {
                        "$availableCount offline song${if (availableCount == 1) "" else "s"} · 9 tiers (0.01s–30s)"
                    } else {
                        "Scan local music to unlock today's challenge"
                    },
                    style = if (isTiny) HigType.caption1 else HigType.footnote,
                    color = secondaryInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!dailyNotice.isNullOrBlank()) {
            val noticeTint = if (isForfeited) IzDestructiveRed.copy(alpha = 0.14f) else colors.tertiaryGroupedBackground
            val noticeBg = noticeTint.compositeOver(cardBg)
            val noticeInk = if (isForfeited) izReadableColor(IzDestructiveRed, noticeBg) else izSecondaryInk(colors, noticeBg)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ContinuousRoundedShape(HigRadius.control))
                    .background(noticeTint)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (isForfeited) Icons.Outlined.WarningAmber else Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = noticeInk,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = dailyNotice,
                    style = HigType.caption1.copy(fontWeight = FontWeight.Medium),
                    color = noticeInk,
                )
            }
        }

        if (dailyBest != null) {
            val bestBoxTint = colors.tertiaryGroupedBackground.copy(alpha = if (colors.isDark) 0.72f else 0.9f)
            val bestBoxBg = bestBoxTint.compositeOver(cardBg)
            val bestModifier = Modifier
                .fillMaxWidth()
                .clip(ContinuousRoundedShape(HigRadius.control))
                .background(bestBoxTint)
                .padding(horizontal = 10.dp, vertical = 8.dp)
            Column(
                modifier = bestModifier,
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half + 2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Scored today",
                        style = HigType.caption2.copy(fontWeight = FontWeight.Medium),
                        color = izTertiaryInk(colors, bestBoxBg),
                    )
                    Text(
                        text = "${dailyBest.score} pts · ${dailyBest.correct}/${dailyBest.rounds} · ${dailyBest.grade}",
                        style = HigType.footnote.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IzRoundHistoryDots(
                    history = dailyBest.history,
                    stepCount = stepCount,
                    colors = colors,
                    compact = true,
                )
            }
        }

        IzActionButton(
            text = if (isPractice) "Play Practice (Unscored)" else "Play Daily",
            leadingIcon = if (isPractice) Icons.Outlined.Refresh else Icons.Outlined.PlayArrow,
            onClick = onPlayDaily,
            accent = if (isForfeited) colors.accent else heroAccent,
            enabled = availableCount > 0,
            isTiny = isTiny,
            isFilled = !isPractice,
            isTinted = isPractice,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun IzModeListSection(
    modes: List<IzDazzItMode>,
    isTiny: Boolean,
    colors: HigColors,
    onSelectMode: (IzDazzItMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = ContinuousRoundedShape(HigRadius.group)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.secondaryGroupedBackground, shape)
            .border(higHairline(), colors.separator.copy(alpha = 0.45f), shape),
    ) {
        modes.forEachIndexed { idx, mode ->
            val iconTintAlpha = 0.16f
            val iconBg = mode.accent.copy(alpha = iconTintAlpha).compositeOver(colors.secondaryGroupedBackground)
            val badgeTintAlpha = if (colors.isDark) 0.16f else 0.12f
            val badgeBg = mode.accent.copy(alpha = badgeTintAlpha).compositeOver(colors.secondaryGroupedBackground)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (isTiny) 54.dp else 60.dp)
                    .higPressable(
                        onClick = { onSelectMode(mode) },
                        role = Role.Button,
                        pressedScale = 0.985f,
                    )
                    .padding(
                        horizontal = if (isTiny) HigSpacing.x1 + 4.dp else HigSpacing.x2,
                        vertical = if (isTiny) HigSpacing.x1 else 12.dp,
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = "${mode.title}. ${mode.subtitle}. ${mode.badge}."
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isTiny) 10.dp else 12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isTiny) 36.dp else 42.dp)
                        .clip(ContinuousRoundedShape(HigRadius.control))
                        .background(mode.accent.copy(alpha = iconTintAlpha)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = mode.icon,
                        contentDescription = null,
                        tint = izReadableColor(mode.accent, iconBg),
                        modifier = Modifier.size(if (isTiny) 18.dp else 21.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = mode.title,
                        style = (if (isTiny) HigType.subheadline else HigType.headline).copy(fontWeight = FontWeight.SemiBold),
                        color = colors.label,
                        maxLines = if (isTiny) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = mode.subtitle,
                        style = if (isTiny) HigType.caption1 else HigType.footnote,
                        color = izSecondaryInk(colors, colors.secondaryGroupedBackground),
                        maxLines = if (isTiny) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(mode.accent.copy(alpha = badgeTintAlpha))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = mode.badge,
                        style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                        color = izReadableColor(mode.accent, badgeBg),
                        maxLines = 1,
                    )
                }
            }
            if (idx < modes.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = if (isTiny) 58.dp else 70.dp),
                    thickness = higHairline(),
                    color = colors.separator.copy(alpha = 0.40f),
                )
            }
        }
    }
}

@Composable
internal fun IzGuessHistory(
    stepLabels: List<String>,
    guessHistory: List<String>,
    revealed: Boolean,
    correctTitle: String?,
    won: Boolean,
    winningSlotIndex: Int,
    accent: Color,
    shakeOffsetX: Float,
    wrongFlashAlpha: Float,
    isTiny: Boolean,
    compactGrid: Boolean,
    colors: HigColors,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val slotShape = ContinuousRoundedShape(HigRadius.control)
    val outerModifier = modifier
        .fillMaxWidth()
        .graphicsLayer { translationX = shakeOffsetX }
        .then(
            if (wrongFlashAlpha > 0.01f) {
                Modifier.border(1.5.dp, IzDestructiveRed.copy(alpha = wrongFlashAlpha), slotShape)
            } else {
                Modifier
            },
        )

    if (compactGrid) {
        // Two-column compact grid for Landscape so all 9 tiers fit comfortably without cutting off.
        val rows = stepLabels.indices.chunked(2)
        Column(
            modifier = outerModifier,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            rows.forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    pair.forEach { slot ->
                        IzGuessSlotRow(
                            slot = slot,
                            totalSlots = stepLabels.size,
                            label = stepLabels[slot],
                            entry = guessHistory.getOrNull(slot),
                            isActiveSlot = slot == guessHistory.size && !revealed,
                            isCorrectSlot = revealed && won && slot == winningSlotIndex,
                            correctTitle = correctTitle,
                            accent = accent,
                            isTiny = true,
                            colors = colors,
                            animate = animate,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    } else {
        Column(
            modifier = outerModifier,
            verticalArrangement = Arrangement.spacedBy(if (isTiny) 4.dp else 5.dp),
        ) {
            stepLabels.forEachIndexed { slot, label ->
                IzGuessSlotRow(
                    slot = slot,
                    totalSlots = stepLabels.size,
                    label = label,
                    entry = guessHistory.getOrNull(slot),
                    isActiveSlot = slot == guessHistory.size && !revealed,
                    isCorrectSlot = revealed && won && slot == winningSlotIndex,
                    correctTitle = correctTitle,
                    accent = accent,
                    isTiny = isTiny,
                    colors = colors,
                    animate = animate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun IzGuessSlotRow(
    slot: Int,
    totalSlots: Int,
    label: String,
    entry: String?,
    isActiveSlot: Boolean,
    isCorrectSlot: Boolean,
    correctTitle: String?,
    accent: Color,
    isTiny: Boolean,
    colors: HigColors,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val slotShape = ContinuousRoundedShape(HigRadius.control)
    val isSkipped = entry == IZ_SKIP_SENTINEL
    val isWrong = entry != null && !isSkipped && !isCorrectSlot

    val targetBorder = when {
        isCorrectSlot -> colors.systemGreen
        isActiveSlot -> accent
        isWrong -> colors.systemRed.copy(alpha = 0.60f)
        else -> colors.separator.copy(alpha = 0.35f)
    }
    val targetFill = when {
        isCorrectSlot -> colors.systemGreen.copy(alpha = 0.16f)
        isActiveSlot -> accent.copy(alpha = if (colors.isDark) 0.11f else 0.08f)
        isWrong -> colors.systemRed.copy(alpha = 0.09f)
        entry != null -> colors.tertiaryGroupedBackground.copy(alpha = 0.7f)
        else -> colors.secondaryGroupedBackground.copy(alpha = 0.55f)
    }
    val colorSpec = if (animate) higSnappySpring<Color>() else snap()
    val borderColor by animateColorAsState(targetValue = targetBorder, animationSpec = colorSpec, label = "izSlotBorder_$slot")
    val fillColor by animateColorAsState(targetValue = targetFill, animationSpec = colorSpec, label = "izSlotFill_$slot")
    val resolvedRowBg = targetFill.compositeOver(colors.secondaryGroupedBackground)
    val greenInk = izReadableColor(colors.systemGreen, resolvedRowBg)
    val redInk = izReadableColor(colors.systemRed, resolvedRowBg)
    val accentInk = izReadableColor(accent, resolvedRowBg)
    val secondaryInk = izSecondaryInk(colors, resolvedRowBg)
    val tertiaryInk = izTertiaryInk(colors, resolvedRowBg)

    val winPop = remember { Animatable(1f) }
    LaunchedEffect(isCorrectSlot, animate) {
        if (isCorrectSlot && animate) {
            winPop.snapTo(0.95f)
            winPop.animateTo(1f, spring(dampingRatio = 0.58f, stiffness = 420f))
        } else {
            winPop.snapTo(1f)
        }
    }

    val rowDescription = when {
        isCorrectSlot -> "Attempt ${slot + 1} at $label: correct, ${correctTitle.orEmpty()}"
        isSkipped -> "Attempt ${slot + 1} at $label: skipped"
        isWrong -> "Attempt ${slot + 1} at $label: incorrect guess $entry"
        isActiveSlot -> "Attempt ${slot + 1} of $totalSlots: listening to $label"
        else -> "Attempt ${slot + 1} locked, $label"
    }

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = winPop.value
                scaleY = winPop.value
            }
            .heightIn(min = if (isTiny) 32.dp else 38.dp)
            .clip(slotShape)
            .background(fillColor, slotShape)
            .border(higHairline(), borderColor, slotShape)
            .padding(horizontal = if (isTiny) 8.dp else 12.dp, vertical = 3.dp)
            .semantics(mergeDescendants = true) { contentDescription = rowDescription },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isTiny) 6.dp else HigSpacing.x1),
    ) {
        when {
            isCorrectSlot -> Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = greenInk,
                modifier = Modifier.size(if (isTiny) 14.dp else 16.dp),
            )
            isWrong -> Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = null,
                tint = redInk,
                modifier = Modifier.size(if (isTiny) 14.dp else 16.dp),
            )
            isSkipped -> Icon(
                imageVector = Icons.Outlined.SkipNext,
                contentDescription = null,
                tint = tertiaryInk,
                modifier = Modifier.size(if (isTiny) 14.dp else 16.dp),
            )
            else -> Text(
                text = "${slot + 1}",
                style = HigType.caption2.copy(
                    fontWeight = if (isActiveSlot) FontWeight.Bold else FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = if (isActiveSlot) accentInk else tertiaryInk,
                modifier = Modifier.sizeIn(minWidth = 14.dp, minHeight = 14.dp),
                textAlign = TextAlign.Center,
            )
        }

        Text(
            text = when {
                isCorrectSlot -> correctTitle.orEmpty()
                isSkipped -> "Skipped"
                isWrong -> entry.orEmpty()
                isActiveSlot -> if (isTiny) "Try #${slot + 1}" else "Guess #${slot + 1}"
                else -> ""
            },
            style = (if (isTiny) HigType.caption1 else HigType.subheadline).copy(
                fontWeight = if (isCorrectSlot || isActiveSlot) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = when {
                isCorrectSlot -> greenInk
                isWrong -> colors.label
                isSkipped -> tertiaryInk
                isActiveSlot -> secondaryInk
                else -> tertiaryInk
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Text(
            text = label,
            style = HigType.caption2.copy(
                fontSize = if (isTiny) 10.sp else HigType.caption2.fontSize,
                fontWeight = if (isActiveSlot || isCorrectSlot) FontWeight.SemiBold else FontWeight.Normal,
                fontFeatureSettings = "tnum",
            ),
            color = when {
                isCorrectSlot -> greenInk
                isActiveSlot -> accentInk
                else -> tertiaryInk
            },
            maxLines = 1,
        )
    }
}

@Composable
internal fun IzProgressiveTimeline(
    stepsMs: List<Long>,
    stepLabels: List<String>,
    shortLabels: List<String>,
    stepIndex: Int,
    skipPulseToken: Int,
    revealed: Boolean,
    won: Boolean,
    activePlaybackMs: Long,
    activeClipProgress: Float,
    isPreparing: Boolean,
    isAudioReady: Boolean,
    isBuffering: Boolean,
    isPlayingSnippet: Boolean,
    showStartToggle: Boolean,
    previewClipMode: Boolean,
    accent: Color,
    isTiny: Boolean,
    colors: HigColors,
    animate: Boolean,
    onToggleStartMode: () -> Unit,
    onPlayStop: () -> Unit,
    onPlaySegment: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerShape = ContinuousRoundedShape(HigRadius.menu)
    val cardBg = colors.secondaryGroupedBackground
    val accentInk = izReadableColor(accent, cardBg)
    val greenInk = izReadableColor(colors.systemGreen, cardBg)
    val secondaryInk = izSecondaryInk(colors, cardBg)
    val tertiaryInk = izTertiaryInk(colors, cardBg)
    val compactLabels = isTiny || LocalDensity.current.fontScale > 1.15f
    val labels = if (compactLabels || stepsMs.size > 6) shortLabels else stepLabels
    val fullLabel = stepLabels.lastOrNull().orEmpty()
    val statusText = when {
        isBuffering -> "Buffering…"
        isPlayingSnippet -> "Playing clip"
        isPreparing -> "Preparing…"
        revealed -> "Full $fullLabel unlocked"
        isAudioReady -> "Ready · ${stepLabels.getOrElse(stepIndex) { "" }}"
        else -> "Unlocked ${stepLabels.getOrElse(stepIndex) { "" }}"
    }

    val skipPulse = remember { Animatable(0f) }
    LaunchedEffect(skipPulseToken, animate) {
        if (skipPulseToken > 0 && animate) {
            skipPulse.snapTo(1f)
            skipPulse.animateTo(0f, tween(340, easing = FastOutSlowInEasing))
        } else {
            skipPulse.snapTo(0f)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = 1f + 0.015f * skipPulse.value
                scaleX = s
                scaleY = s
            }
            .clip(containerShape)
            .background(cardBg, containerShape)
            .border(
                width = if (skipPulse.value > 0.05f) 1.2.dp else higHairline(),
                color = lerp(colors.separator.copy(alpha = 0.45f), accent.copy(alpha = 0.85f), skipPulse.value),
                shape = containerShape,
            )
            .padding(horizontal = if (isTiny) 8.dp else 12.dp, vertical = if (isTiny) 8.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTiny) 6.dp else 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            stepsMs.forEachIndexed { idx, stepEndMs ->
                val prevEndMs = if (idx == 0) 0L else stepsMs[idx - 1]
                val isUnlocked = idx <= stepIndex || revealed
                val isWinningSeg = revealed && won && idx == stepIndex
                val isActiveSeg = idx == stepIndex && !revealed
                val segFill = when {
                    isWinningSeg -> 1f
                    revealed -> if (idx <= stepIndex) 1f else 0.35f
                    activePlaybackMs >= stepEndMs -> 1f
                    activePlaybackMs > prevEndMs -> {
                        ((activePlaybackMs - prevEndMs).toFloat() / (stepEndMs - prevEndMs).coerceAtLeast(1L))
                            .coerceIn(0f, 1f)
                    }
                    else -> 0f
                }
                val segBaseColor = when {
                    isWinningSeg -> colors.systemGreen.copy(alpha = 0.25f)
                    isActiveSeg -> accent.copy(alpha = 0.24f + 0.22f * skipPulse.value)
                    isUnlocked -> accent.copy(alpha = 0.14f)
                    else -> colors.fill.copy(alpha = 0.45f)
                }
                val segBaseOpaque = segBaseColor.compositeOver(cardBg)
                val rawSegFillColor = when {
                    isWinningSeg -> colors.systemGreen
                    revealed -> accent.copy(alpha = 0.55f)
                    else -> accent
                }
                val segFillColor = izReadableColor(rawSegFillColor, segBaseOpaque, minRatio = 3.0f)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = HigSpacing.minTouch)
                        .clip(ContinuousRoundedShape(5.dp))
                        .higPressable(
                            onClick = { onPlaySegment(idx) },
                            enabled = isUnlocked && !isBuffering,
                            role = Role.Button,
                            pressedScale = 0.94f,
                        )
                        .semantics(mergeDescendants = true) {
                            contentDescription = if (isUnlocked) {
                                "Play ${stepLabels[idx]} segment"
                            } else {
                                "${stepLabels[idx]} segment locked"
                            }
                        },
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isTiny) 9.dp else 11.dp)
                            .clip(ContinuousRoundedShape(3.dp))
                            .background(segBaseColor),
                    ) {
                        if (segFill > 0f && isUnlocked) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(segFill)
                                    .height(if (isTiny) 9.dp else 11.dp)
                                    .clip(ContinuousRoundedShape(3.dp))
                                    .background(segFillColor),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (compactLabels) labels[idx].removeSuffix("s") else labels[idx],
                        style = HigType.caption2.copy(
                            fontSize = when {
                                compactLabels -> 8.sp
                                stepsMs.size > 6 -> 9.sp
                                else -> 10.sp
                            },
                            letterSpacing = (-0.2).sp,
                            fontWeight = if (isActiveSeg || isWinningSeg) FontWeight.Bold else FontWeight.Normal,
                            fontFeatureSettings = "tnum",
                        ),
                        color = when {
                            isWinningSeg -> greenInk
                            isActiveSeg -> accentInk
                            isUnlocked -> secondaryInk
                            else -> tertiaryInk
                        },
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = HigSpacing.minTouch),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (showStartToggle) {
                    val toggleBg = if (previewClipMode) {
                        accent.copy(alpha = 0.18f).compositeOver(cardBg)
                    } else {
                        colors.tertiaryGroupedBackground
                    }
                    val toggleFg = if (previewClipMode) {
                        izReadableColor(accent, toggleBg)
                    } else {
                        izSecondaryInk(colors, toggleBg)
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = HigSpacing.minTouch)
                            .higPressable(
                                onClick = onToggleStartMode,
                                role = Role.Button,
                                pressedScale = 0.94f,
                            )
                            .semantics {
                                contentDescription = if (previewClipMode) {
                                    "Starting at 30 percent hook. Tap to switch to song start."
                                } else {
                                    "Starting at song intro. Tap to switch to 30 percent hook."
                                }
                            },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .clip(CircleShape)
                                .background(
                                    if (previewClipMode) accent.copy(alpha = 0.18f)
                                    else colors.tertiaryGroupedBackground,
                                )
                                .border(
                                    width = higHairline(),
                                    color = if (previewClipMode) accent.copy(alpha = 0.60f) else colors.separator.copy(alpha = 0.45f),
                                    shape = CircleShape,
                                )
                                .padding(horizontal = if (isTiny) 8.dp else 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (previewClipMode) {
                                    if (isTiny) "Hook" else "Hook 30%"
                                } else {
                                    if (isTiny) "0:00" else "From 0:00"
                                },
                                style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                                color = toggleFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Text(
                        text = if (isBuffering) "Buffering…" else if (isPreparing) "Caching…" else "30s clip",
                        style = HigType.caption1,
                        color = secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val orbSize = if (isTiny) 50.dp else 56.dp
            val onAccent = izAccentOnColor(accent)
            Box(
                modifier = Modifier.size(orbSize + 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isPlayingSnippet && animate) {
                    val pulse = rememberInfiniteTransition(label = "izOrbPulse")
                    val pScale by pulse.animateFloat(
                        initialValue = 1f,
                        targetValue = 1.34f,
                        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
                        label = "izPulseScale",
                    )
                    val pAlpha by pulse.animateFloat(
                        initialValue = 0.34f,
                        targetValue = 0f,
                        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
                        label = "izPulseAlpha",
                    )
                    Box(
                        modifier = Modifier
                            .size(orbSize)
                            .graphicsLayer {
                                scaleX = pScale
                                scaleY = pScale
                                alpha = pAlpha
                            }
                            .clip(CircleShape)
                            .background(accent),
                    )
                }

                if (isPlayingSnippet) {
                    Canvas(modifier = Modifier.size(orbSize + 8.dp)) {
                        val stroke = 2.5.dp.toPx()
                        val inset = stroke / 2f
                        drawArc(
                            color = accent.copy(alpha = 0.25f),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = Size(size.width - stroke, size.height - stroke),
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = accent,
                            startAngle = -90f,
                            sweepAngle = 360f * activeClipProgress.coerceIn(0f, 1f),
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = Size(size.width - stroke, size.height - stroke),
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(orbSize)
                        .graphicsLayer {
                            val boost = 1f + 0.08f * skipPulse.value
                            scaleX = boost
                            scaleY = boost
                        }
                        .clip(CircleShape)
                        .background(accent)
                        .higPressable(
                            onClick = onPlayStop,
                            role = Role.Button,
                            pressedScale = 0.91f,
                        )
                        .semantics {
                            contentDescription = when {
                                isBuffering -> "Buffering, tap to cancel"
                                isPlayingSnippet -> "Stop snippet"
                                revealed -> "Play revealed $fullLabel clip"
                                else -> "Play ${stepLabels.getOrElse(stepIndex) { "" }} snippet"
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            color = onAccent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp),
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlayingSnippet) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = onAccent,
                            modifier = Modifier.size(if (isTiny) 26.dp else 30.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    text = if (revealed) fullLabel else stepLabels.getOrElse(stepIndex) { "" },
                    style = HigType.subheadline.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = accentInk,
                    maxLines = 1,
                )
                Text(
                    text = statusText,
                    style = HigType.caption2,
                    color = secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Tier-scaled dopamine burst overlay on correct guess (`Canvas` + `graphicsLayer`).
 * Honors `LocalDazzitMotion` and `LocalDeepPerformanceMode`.
 */
@Composable
internal fun IzWinBurstOverlay(
    triggerToken: Int,
    tier: IzCelebrationTier,
    points: Int,
    accent: Color,
    colors: HigColors,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val progress = remember { Animatable(1f) }
    LaunchedEffect(triggerToken, animate) {
        if (triggerToken > 0 && animate) {
            progress.snapTo(0f)
            val dur = when (tier) {
                IzCelebrationTier.MYTHIC -> 1_150
                IzCelebrationTier.INSANE -> 900
                IzCelebrationTier.FAST -> 720
                IzCelebrationTier.MID -> 580
                IzCelebrationTier.CLUTCH -> 640
            }
            progress.animateTo(1f, tween(dur, easing = FastOutSlowInEasing))
        } else {
            progress.snapTo(1f)
        }
    }

    val p = progress.value
    if (p >= 0.999f || !animate || triggerToken <= 0) return

    val primary = izCelebrationColor(tier, accent, colors)
    val particleCount = when (tier) {
        IzCelebrationTier.MYTHIC -> 28
        IzCelebrationTier.INSANE -> 20
        IzCelebrationTier.FAST -> 14
        IzCelebrationTier.MID -> 8
        IzCelebrationTier.CLUTCH -> 10
    }
    val badgeText = when (tier) {
        IzCelebrationTier.MYTHIC -> "MYTHIC +$points"
        IzCelebrationTier.INSANE -> "INSANE +$points"
        IzCelebrationTier.FAST -> "FAST +$points"
        IzCelebrationTier.MID -> "+$points pts"
        IzCelebrationTier.CLUTCH -> "CLUTCH +$points"
    }
    val fade = (1f - ((p - 0.35f) / 0.65f).coerceIn(0f, 1f))

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.42f)
            val maxR = size.minDimension * 0.48f

            // Primary shockwave
            drawCircle(
                color = primary.copy(alpha = (1f - p) * 0.55f),
                radius = maxR * (0.12f + p * 0.92f),
                center = center,
                style = Stroke(width = (8f * (1f - p) + 2f).dp.toPx()),
            )

            // Secondary prismatic wave for Mythic / Insane
            if (tier == IzCelebrationTier.MYTHIC || tier == IzCelebrationTier.INSANE) {
                val p2 = ((p - 0.14f) / 0.86f).coerceIn(0f, 1f)
                val secColor = if (tier == IzCelebrationTier.MYTHIC) IzPrismaticPink else IzGold
                drawCircle(
                    color = secColor.copy(alpha = (1f - p2) * 0.48f),
                    radius = maxR * (0.08f + p2 * 0.85f),
                    center = center,
                    style = Stroke(width = (5f * (1f - p2) + 1.5f).dp.toPx()),
                )
            }

            // Radial particles
            for (i in 0 until particleCount) {
                val angle = (2.0 * PI * i / particleCount) + p * 0.25
                val distScale = 0.20f + (0.78f * p) * (if (i % 2 == 0) 1f else 0.72f)
                val px = center.x + cos(angle).toFloat() * maxR * distScale
                val py = center.y + sin(angle).toFloat() * maxR * distScale
                val dotColor = when {
                    tier == IzCelebrationTier.MYTHIC && i % 3 == 0 -> IzPrismaticPink
                    tier == IzCelebrationTier.MYTHIC && i % 3 == 1 -> IzElectricCyan
                    tier == IzCelebrationTier.INSANE && i % 2 == 0 -> IzGold
                    else -> primary
                }
                val r = (if (i % 2 == 0) 5.dp else 3.dp).toPx() * (1f - p * 0.55f)
                drawCircle(
                    color = dotColor.copy(alpha = (1f - p) * 0.9f),
                    radius = r,
                    center = Offset(px, py),
                )
            }
        }

        // Floating tier + points badge
        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationY = -72.dp.toPx() * p
                    val sc = 0.82f + (0.28f * (1f - (1f - p) * (1f - p)))
                    scaleX = sc
                    scaleY = sc
                    alpha = fade
                }
                .clip(CircleShape)
                .background(primary)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = badgeText,
                style = HigType.subheadline.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = izAccentOnColor(primary),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IzRevealFeedbackCard(
    title: String,
    artist: String,
    album: String,
    artworkUrl: String?,
    localUri: Uri?,
    won: Boolean,
    stepLabel: String,
    pointsDelta: Int?,
    currentStreak: Int,
    roundIndex: Int,
    totalRounds: Int,
    colors: HigColors,
    isTiny: Boolean,
    modifier: Modifier = Modifier,
) {
    val cardBg = colors.secondaryGroupedBackground
    val outcomeColor = if (won) colors.systemGreen else colors.systemRed
    val outcomePillBg = outcomeColor.copy(alpha = 0.16f).compositeOver(cardBg)
    val outcomeInk = izReadableColor(outcomeColor, outcomePillBg)
    val secondaryInk = izSecondaryInk(colors, cardBg)
    val tertiaryInk = izTertiaryInk(colors, cardBg)
    val shape = ContinuousRoundedShape(HigRadius.menu)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg, shape)
            .border(higHairline(), outcomeColor.copy(alpha = 0.55f), shape)
            .padding(if (isTiny) 10.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(if (isTiny) 48.dp else 58.dp)
                        .clip(ContinuousRoundedShape(HigRadius.control)),
                )
            } else {
                StitchTrackArtwork(
                    uri = localUri,
                    contentDescription = null,
                    maxDimPx = 180,
                    modifier = Modifier
                        .size(if (isTiny) 48.dp else 58.dp)
                        .clip(ContinuousRoundedShape(HigRadius.control)),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = (if (isTiny) HigType.subheadline else HigType.headline).copy(fontWeight = FontWeight.SemiBold),
                    color = colors.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = artist,
                    style = if (isTiny) HigType.caption1 else HigType.footnote,
                    color = secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (album.isNotBlank() && !isTiny) {
                    Text(
                        text = album,
                        style = HigType.caption1,
                        color = tertiaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(outcomeColor.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = if (won) "Got it in $stepLabel" else "Missed",
                    style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                    color = outcomeInk,
                    maxLines = 1,
                )
            }
            if (pointsDelta != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.tertiaryGroupedBackground)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (pointsDelta > 0) "+$pointsDelta pts" else "0 pts",
                        style = HigType.caption2.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.label,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = if (won && currentStreak > 0) "Streak $currentStreak" else "Streak reset",
                style = HigType.caption2,
                color = secondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (totalRounds > 0) {
            HigProgressBar(
                progress = ((roundIndex + 1).toFloat() / totalRounds.toFloat()).coerceIn(0f, 1f),
                height = 4.dp,
                tone = if (won) HigProgressTone.Success else HigProgressTone.Accent,
            )
        }
    }
}

@Composable
internal fun IzRoundHistoryDots(
    history: List<Int>,
    stepCount: Int,
    colors: HigColors,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        history.forEachIndexed { idx, step ->
            val solved = step in 1..stepCount
            val tint = when {
                !solved -> colors.systemRed
                step == 1 -> IzGold
                step == 2 -> IzElectricCyan
                else -> colors.systemGreen
            }
            val dotAlpha = if (solved) 0.18f else 0.14f
            val dotBg = tint.copy(alpha = dotAlpha).compositeOver(colors.secondaryGroupedBackground)
            val dotInk = izReadableColor(tint, dotBg)
            val boxSize = if (compact) 20.dp else 32.dp
            val dotShape = ContinuousRoundedShape(if (compact) 6.dp else 9.dp)
            Box(
                modifier = Modifier
                    .size(boxSize)
                    .clip(dotShape)
                    .background(tint.copy(alpha = dotAlpha))
                    .border(higHairline(), tint.copy(alpha = 0.55f), dotShape)
                    .semantics {
                        contentDescription = if (solved) {
                            "Round ${idx + 1} solved on tier $step"
                        } else {
                            "Round ${idx + 1} missed"
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (solved) "$step" else "×",
                    style = (if (compact) HigType.caption2 else HigType.subheadline).copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = dotInk,
                )
            }
        }
    }
}

@Composable
internal fun IzRecapCard(
    modeLabel: String,
    dateLabel: String?,
    session: IzSession,
    grade: String,
    descriptor: IzRecapDescriptor,
    isDaily: Boolean,
    dailyIsScoredRun: Boolean,
    dailyAttemptState: IzDailyAttemptState,
    dailyBest: IzDailyBest?,
    isNewDailyBest: Boolean,
    stepCount: Int,
    sharePreview: String,
    recapRevealToken: Int,
    colors: HigColors,
    isTiny: Boolean,
    isLandscape: Boolean,
    animate: Boolean,
    onShare: () -> Unit,
    onReplay: () -> Unit,
    onBackToModes: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = ContinuousRoundedShape(HigRadius.sheet)
    val cardBg = colors.secondaryGroupedBackground
    val (tierColor, tierIcon) = izRecapPalette(descriptor.tier, colors)
    val tierInk = izReadableColor(tierColor, cardBg)
    val secondaryInk = izSecondaryInk(colors, cardBg)
    val tertiaryInk = izTertiaryInk(colors, cardBg)
    val statLabelSpacing = if (isTiny) 0.2.sp else 0.8.sp

    // Animated score counter roll
    val scoreAnim = remember { Animatable(if (animate) 0f else session.score.toFloat()) }
    LaunchedEffect(session.score, recapRevealToken, animate) {
        if (animate && session.score > 0) {
            scoreAnim.snapTo(0f)
            scoreAnim.animateTo(
                targetValue = session.score.toFloat(),
                animationSpec = tween(durationMillis = 760, easing = FastOutSlowInEasing),
            )
        } else {
            scoreAnim.snapTo(session.score.toFloat())
        }
    }

    // Celebratory / sympathetic recap motion
    val burstProgress = remember { Animatable(1f) }
    val zeroWobble = remember { Animatable(0f) }
    LaunchedEffect(recapRevealToken, descriptor.tier, animate) {
        if (!animate) {
            burstProgress.snapTo(1f)
            zeroWobble.snapTo(0f)
            return@LaunchedEffect
        }
        if (descriptor.tier == IzRecapTier.ZERO) {
            zeroWobble.snapTo(0f)
            for (offset in listOf(-8f, 8f, -5f, 5f, -2f, 0f)) {
                zeroWobble.animateTo(offset, tween(80, easing = LinearEasing))
            }
        } else {
            burstProgress.snapTo(0f)
            burstProgress.animateTo(1f, tween(1_150, easing = FastOutSlowInEasing))
        }
    }

    val statusBadge: Pair<String, Color>? = when {
        isDaily && !dailyIsScoredRun && dailyAttemptState == IzDailyAttemptState.FORFEITED ->
            "Score Forfeited" to IzDestructiveRed
        isDaily && !dailyIsScoredRun ->
            "Unscored Practice" to colors.secondaryLabel
        isDaily && isNewDailyBest ->
            "New best today" to colors.systemGreen
        else -> null
    }

    val summaryPane: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = zeroWobble.value },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (isTiny) HigSpacing.x1 else 12.dp),
        ) {
            Box(
                modifier = Modifier.size(if (isTiny) 56.dp else 68.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (animate && descriptor.tier != IzRecapTier.ZERO && burstProgress.value < 0.99f) {
                    val bp = burstProgress.value
                    Canvas(modifier = Modifier.size(110.dp)) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(
                            color = tierColor.copy(alpha = (1f - bp) * 0.50f),
                            radius = size.minDimension * (0.20f + bp * 0.45f),
                            center = c,
                            style = Stroke(width = (5f * (1f - bp) + 1.5f).dp.toPx()),
                        )
                        val count = when (descriptor.tier) {
                            IzRecapTier.GODLIKE, IzRecapTier.SUB_SECOND_SAVANT -> 16
                            IzRecapTier.PERFECT_SNIPER, IzRecapTier.PERFECT -> 12
                            else -> 8
                        }
                        for (i in 0 until count) {
                            val ang = 2.0 * PI * i / count
                            val r = size.minDimension * (0.22f + bp * 0.36f)
                            drawCircle(
                                color = tierColor.copy(alpha = (1f - bp) * 0.9f),
                                radius = 3.dp.toPx() * (1f - bp * 0.5f),
                                center = Offset(
                                    c.x + cos(ang).toFloat() * r,
                                    c.y + sin(ang).toFloat() * r,
                                ),
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(if (isTiny) 50.dp else 60.dp)
                        .clip(CircleShape)
                        .background(tierColor.copy(alpha = 0.18f))
                        .border(higHairline(), tierColor.copy(alpha = 0.65f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = tierIcon,
                        contentDescription = null,
                        tint = tierInk,
                        modifier = Modifier.size(if (isTiny) 24.dp else 30.dp),
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = descriptor.title,
                    style = (if (isTiny) HigType.headline else HigType.title3).copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp,
                    ),
                    color = tierInk,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = buildString {
                        append(modeLabel)
                        if (!dateLabel.isNullOrBlank()) {
                            append(" · ")
                            append(dateLabel)
                        }
                    },
                    style = HigType.caption1,
                    color = secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = descriptor.subtitle,
                    style = HigType.footnote,
                    color = secondaryInk,
                    textAlign = TextAlign.Center,
                )
            }

            if (statusBadge != null || descriptor.callout != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (statusBadge != null) {
                        val (text, badgeColor) = statusBadge
                        val pillBg = badgeColor.copy(alpha = 0.16f).compositeOver(cardBg)
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(badgeColor.copy(alpha = 0.16f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = text,
                                style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                                color = izReadableColor(badgeColor, pillBg),
                            )
                        }
                    }
                    if (descriptor.callout != null) {
                        val pillBg = tierColor.copy(alpha = 0.16f).compositeOver(cardBg)
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(tierColor.copy(alpha = 0.16f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = descriptor.callout,
                                style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                                color = izReadableColor(tierColor, pillBg),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("SCORE", style = HigType.caption2.copy(letterSpacing = statLabelSpacing), color = tertiaryInk)
                    Text(
                        text = "${scoreAnim.value.roundToInt()}",
                        style = (if (isTiny) HigType.title2 else HigType.title1).copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.label,
                        maxLines = 1,
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("GRADE", style = HigType.caption2.copy(letterSpacing = statLabelSpacing), color = tertiaryInk)
                    Text(
                        text = grade,
                        style = (if (isTiny) HigType.title2 else HigType.title1).copy(fontWeight = FontWeight.Bold),
                        color = izGradeColor(grade, colors),
                        maxLines = 1,
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("ACCURACY", style = HigType.caption2.copy(letterSpacing = statLabelSpacing), color = tertiaryInk)
                    Text(
                        text = "${session.correct}/${session.rounds}",
                        style = (if (isTiny) HigType.title2 else HigType.title1).copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.label,
                        maxLines = 1,
                    )
                }
            }

            if (session.history.isNotEmpty()) {
                IzRoundHistoryDots(
                    history = session.history,
                    stepCount = stepCount,
                    colors = colors,
                    compact = isTiny,
                )
            }

            Text(
                text = buildString {
                    append("Best streak ")
                    append(session.bestStreak)
                    if (isDaily && dailyBest != null) {
                        append(" · Best today ")
                        append(dailyBest.score)
                        append(" pts (")
                        append(dailyBest.grade)
                        append(')')
                    }
                },
                style = HigType.footnote.copy(fontFeatureSettings = "tnum"),
                color = secondaryInk,
                textAlign = TextAlign.Center,
            )
        }
    }

    val shareAndActionsPane: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1 + 2.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ContinuousRoundedShape(HigRadius.control))
                    .background(colors.tertiaryGroupedBackground)
                    .border(higHairline(), colors.separator.copy(alpha = 0.35f), ContinuousRoundedShape(HigRadius.control))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "SPOILER-FREE SHARE",
                    style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
                    color = izTertiaryInk(colors, colors.tertiaryGroupedBackground),
                )
                Text(
                    text = sharePreview,
                    style = HigType.caption1.copy(
                        fontFamily = SourceCodeProFontFamily,
                        lineHeight = 15.sp,
                    ),
                    color = colors.label,
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                IzActionButton(
                    text = if (isDaily) "Play Practice (Unscored)" else "Play Again",
                    leadingIcon = Icons.Outlined.Refresh,
                    onClick = onReplay,
                    accent = colors.accent,
                    isTiny = isTiny,
                    isFilled = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    IzActionButton(
                        text = "Share",
                        leadingIcon = Icons.Outlined.Share,
                        onClick = onShare,
                        accent = colors.accent,
                        isTiny = isTiny,
                        isFilled = false,
                        isTinted = true,
                        modifier = Modifier.weight(1f),
                    )
                    IzActionButton(
                        text = "Modes",
                        onClick = onBackToModes,
                        accent = colors.accent,
                        isTiny = isTiny,
                        isFilled = false,
                        isTinted = false,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        lerp(cardBg, tierColor, if (colors.isDark) 0.08f else 0.05f),
                        cardBg,
                    ),
                ),
                shape,
            )
            .border(higHairline(), tierColor.copy(alpha = 0.40f), shape)
            .padding(if (isTiny) HigSpacing.x1 + 4.dp else HigSpacing.x2 + 4.dp),
    ) {
        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(0.52f)) { summaryPane() }
                Box(modifier = Modifier.weight(0.48f)) { shareAndActionsPane() }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(if (isTiny) HigSpacing.x1 + 2.dp else HigSpacing.x2),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                summaryPane()
                shareAndActionsPane()
            }
        }
    }
}
