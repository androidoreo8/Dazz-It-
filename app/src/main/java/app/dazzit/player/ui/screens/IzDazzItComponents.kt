package app.dazzit.player.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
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

internal const val IZ_SKIP_SENTINEL = "SKIPPED"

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

private fun izReadableColor(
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

private fun izTertiaryInk(colors: HigColors, background: Color): Color =
    izReadableColor(colors.tertiaryLabel, background, 4.5f)

internal fun izAccentOnColor(accent: Color): Color {
    val darkInk = Color(0xFF0A0D12)
    val lightInk = Color.White
    return if (izContrastRatio(accent, darkInk) >= izContrastRatio(accent, lightInk)) darkInk else lightInk
}

internal fun izGradeColor(grade: String, colors: HigColors): Color {
    val bg = izWorstCardBg(colors)
    val base = when (grade) {
        "S+", "S" -> if (colors.isDark) Color(0xFFFFD166) else Color(0xFFB36B00)
        "A+", "A" -> colors.systemGreen
        "B" -> colors.accent
        "C" -> if (colors.isDark) Color(0xFFB8A1FF) else Color(0xFF6D28D9)
        "D" -> colors.systemRed
        else -> colors.secondaryLabel
    }
    return izReadableColor(base, bg)
}

internal fun izBuildSpoilerFreeShare(
    modeLabel: String,
    session: IzSession,
    grade: String,
    stepLabels: List<String>,
    stepCount: Int,
): String = buildString {
    append("Iz Dazz It? · ")
    append(modeLabel)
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
                pressedScale = 0.96f,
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
                vertical = if (isTiny) HigSpacing.x1 else 10.dp,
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
    isTiny: Boolean,
    colors: HigColors,
    onPlayDaily: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = ContinuousRoundedShape(HigRadius.sheet)
    val accentTint = colors.accent.copy(alpha = if (colors.isDark) 0.14f else 0.08f)
    val cardBg = accentTint.compositeOver(colors.secondaryGroupedBackground)
    val accentInk = izReadableColor(colors.accent, cardBg)
    val secondaryInk = izSecondaryInk(colors, cardBg)
    val iconBg = colors.accent.copy(alpha = 0.18f).compositeOver(cardBg)
    val iconInk = izReadableColor(colors.accent, iconBg)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.secondaryGroupedBackground, shape)
            .background(accentTint, shape)
            .border(higHairline(), colors.accent.copy(alpha = 0.45f), shape)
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
                    .background(colors.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.LibraryMusic,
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
                            append("DAILY CHALLENGE")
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
                        "$availableCount offline song${if (availableCount == 1) "" else "s"} · same order all day"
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

        if (dailyBest != null) {
            val bestBoxTint = colors.tertiaryGroupedBackground.copy(alpha = if (colors.isDark) 0.72f else 0.9f)
            val bestBoxBg = bestBoxTint.compositeOver(cardBg)
            val bestModifier = Modifier
                .fillMaxWidth()
                .clip(ContinuousRoundedShape(HigRadius.control))
                .background(bestBoxTint)
                .padding(horizontal = 10.dp, vertical = 8.dp)
            if (isTiny) {
                Column(
                    modifier = bestModifier,
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.half + 2.dp),
                ) {
                    Column {
                        Text(
                            text = "Best today",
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
                            maxLines = 2,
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
            } else {
                Row(
                    modifier = bestModifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Best today",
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
        }

        IzActionButton(
            text = if (dailyBest != null) "Replay Today" else "Play Daily",
            leadingIcon = if (dailyBest != null) Icons.Outlined.Refresh else Icons.Outlined.PlayArrow,
            onClick = onPlayDaily,
            accent = colors.accent,
            enabled = availableCount > 0,
            isTiny = isTiny,
            isFilled = true,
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
                    .heightIn(min = if (isTiny) 54.dp else 62.dp)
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
    isTiny: Boolean,
    colors: HigColors,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val slotShape = ContinuousRoundedShape(HigRadius.control)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { translationX = shakeOffsetX },
        verticalArrangement = Arrangement.spacedBy(if (isTiny) HigSpacing.half + 1.dp else 6.dp),
    ) {
        stepLabels.forEachIndexed { slot, label ->
            val entry = guessHistory.getOrNull(slot)
            val isActiveSlot = slot == guessHistory.size && !revealed
            val isCorrectSlot = revealed && won && slot == winningSlotIndex
            val isSkipped = entry == IZ_SKIP_SENTINEL
            val isWrong = entry != null && !isSkipped && !isCorrectSlot

            val targetBorder = when {
                isCorrectSlot -> colors.systemGreen
                isActiveSlot -> accent
                isWrong -> colors.systemRed.copy(alpha = 0.60f)
                else -> colors.separator.copy(alpha = 0.35f)
            }
            val targetFill = when {
                isCorrectSlot -> colors.systemGreen.copy(alpha = 0.14f)
                isActiveSlot -> accent.copy(alpha = if (colors.isDark) 0.10f else 0.08f)
                isWrong -> colors.systemRed.copy(alpha = 0.08f)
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

            val rowDescription = when {
                isCorrectSlot -> "Attempt ${slot + 1} at $label: correct, ${correctTitle.orEmpty()}"
                isSkipped -> "Attempt ${slot + 1} at $label: skipped"
                isWrong -> "Attempt ${slot + 1} at $label: incorrect guess $entry"
                isActiveSlot -> "Attempt ${slot + 1} of ${stepLabels.size}: listening to $label"
                else -> "Attempt ${slot + 1} locked, $label"
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (isTiny) 36.dp else 44.dp)
                    .clip(slotShape)
                    .background(fillColor, slotShape)
                    .border(higHairline(), borderColor, slotShape)
                    .padding(horizontal = if (isTiny) 10.dp else 12.dp, vertical = 4.dp)
                    .semantics(mergeDescendants = true) { contentDescription = rowDescription },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                when {
                    isCorrectSlot -> Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = greenInk,
                        modifier = Modifier.size(16.dp),
                    )
                    isWrong -> Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = redInk,
                        modifier = Modifier.size(16.dp),
                    )
                    isSkipped -> Icon(
                        imageVector = Icons.Outlined.SkipNext,
                        contentDescription = null,
                        tint = tertiaryInk,
                        modifier = Modifier.size(16.dp),
                    )
                    else -> Text(
                        text = "${slot + 1}",
                        style = HigType.caption2.copy(
                            fontWeight = if (isActiveSlot) FontWeight.Bold else FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (isActiveSlot) accentInk else tertiaryInk,
                        modifier = Modifier.sizeIn(minWidth = 16.dp, minHeight = 16.dp),
                        textAlign = TextAlign.Center,
                    )
                }

                Text(
                    text = when {
                        isCorrectSlot -> correctTitle.orEmpty()
                        isSkipped -> "Skipped"
                        isWrong -> entry.orEmpty()
                        isActiveSlot -> "Guess #${slot + 1}"
                        else -> ""
                    },
                    style = (if (isTiny) HigType.footnote else HigType.subheadline).copy(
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
    }
}

@Composable
internal fun IzProgressiveTimeline(
    stepsMs: List<Long>,
    stepLabels: List<String>,
    shortLabels: List<String>,
    stepIndex: Int,
    revealed: Boolean,
    won: Boolean,
    activePlaybackMs: Long,
    activeClipProgress: Float,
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
    val labels = if (isTiny) shortLabels else stepLabels
    val statusText = when {
        isBuffering -> "Buffering…"
        isPlayingSnippet -> "Playing clip"
        revealed -> "Full 10s unlocked"
        else -> "Unlocked ${stepLabels.getOrElse(stepIndex) { "" }}"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(cardBg, containerShape)
            .border(higHairline(), colors.separator.copy(alpha = 0.45f), containerShape)
            .padding(horizontal = if (isTiny) 10.dp else 12.dp, vertical = if (isTiny) 8.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTiny) 6.dp else 8.dp),
    ) {
        // Equal widths keep short clip labels readable.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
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
                    isActiveSeg -> accent.copy(alpha = 0.24f)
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
                        .clip(ContinuousRoundedShape(6.dp))
                        .higPressable(
                            onClick = { onPlaySegment(idx) },
                            enabled = isUnlocked && !isBuffering,
                            role = Role.Button,
                            pressedScale = 0.96f,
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
                            .height(if (isTiny) 10.dp else 12.dp)
                            .clip(ContinuousRoundedShape(4.dp))
                            .background(segBaseColor),
                    ) {
                        if (segFill > 0f && isUnlocked) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(segFill)
                                    .height(if (isTiny) 10.dp else 12.dp)
                                    .clip(ContinuousRoundedShape(4.dp))
                                    .background(segFillColor),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = labels[idx],
                        style = HigType.caption2.copy(
                            fontSize = 10.sp,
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

        // Control row: Start/Preview toggle | Play/Stop Orb with live arc | Unlocked duration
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
                        text = if (isBuffering) "Buffering…" else "30s clip",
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
                modifier = Modifier.size(orbSize + 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isPlayingSnippet && animate) {
                    val pulse = rememberInfiniteTransition(label = "izOrbPulse")
                    val pScale by pulse.animateFloat(
                        initialValue = 1f,
                        targetValue = 1.32f,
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
                        .clip(CircleShape)
                        .background(accent)
                        .higPressable(
                            onClick = onPlayStop,
                            role = Role.Button,
                            pressedScale = 0.92f,
                        )
                        .semantics {
                            contentDescription = when {
                                isBuffering -> "Buffering, tap to cancel"
                                isPlayingSnippet -> "Stop snippet"
                                revealed -> "Play revealed 10 second clip"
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
                    text = if (revealed) stepLabels.last() else stepLabels.getOrElse(stepIndex) { "" },
                    style = HigType.subheadline.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = accentInk,
                    maxLines = 1,
                )
                Text(
                    text = if (isTiny && !isBuffering && !isPlayingSnippet && !revealed) "Unlocked" else statusText,
                    style = HigType.caption2,
                    color = secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
            val tint = if (solved) colors.systemGreen else colors.systemRed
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
                            "Round ${idx + 1} solved on step $step"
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
    isDaily: Boolean,
    dailyBest: IzDailyBest?,
    isNewDailyBest: Boolean,
    stepCount: Int,
    sharePreview: String,
    colors: HigColors,
    isTiny: Boolean,
    onShare: () -> Unit,
    onReplay: () -> Unit,
    onBackToModes: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = ContinuousRoundedShape(HigRadius.sheet)
    val cardBg = colors.secondaryGroupedBackground
    val accentInk = izReadableColor(colors.accent, cardBg)
    val secondaryInk = izSecondaryInk(colors, cardBg)
    val tertiaryInk = izTertiaryInk(colors, cardBg)
    val greenPillBg = colors.systemGreen.copy(alpha = 0.16f).compositeOver(cardBg)
    val greenPillInk = izReadableColor(colors.systemGreen, greenPillBg)
    val statLabelSpacing = if (isTiny) 0.2.sp else 0.8.sp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg, shape)
            .border(higHairline(), colors.separator.copy(alpha = 0.45f), shape)
            .padding(if (isTiny) HigSpacing.x1 + 4.dp else HigSpacing.x2 + 4.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTiny) HigSpacing.x1 + 2.dp else HigSpacing.x2),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (isDaily) "DAILY COMPLETE" else "SESSION COMPLETE",
                style = HigType.caption2.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.0.sp),
                color = accentInk,
            )
            Text(
                text = buildString {
                    append(modeLabel)
                    if (!dateLabel.isNullOrBlank()) {
                        append(" · ")
                        append(dateLabel)
                    }
                },
                style = HigType.footnote,
                color = secondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (isNewDailyBest && isDaily) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.systemGreen.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "New best today",
                    style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                    color = greenPillInk,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "SCORE",
                    style = HigType.caption2.copy(letterSpacing = statLabelSpacing),
                    color = tertiaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${session.score}",
                    style = (if (isTiny) HigType.title2 else HigType.title1).copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "GRADE",
                    style = HigType.caption2.copy(letterSpacing = statLabelSpacing),
                    color = tertiaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = grade,
                    style = (if (isTiny) HigType.title2 else HigType.title1).copy(fontWeight = FontWeight.Bold),
                    color = izGradeColor(grade, colors),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "ACCURACY",
                    style = HigType.caption2.copy(letterSpacing = statLabelSpacing),
                    color = tertiaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${session.correct}/${session.rounds}",
                    style = (if (isTiny) HigType.title2 else HigType.title1).copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (session.history.isNotEmpty()) {
            IzRoundHistoryDots(
                history = session.history,
                stepCount = stepCount,
                colors = colors,
                compact = false,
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

        // Spoiler-free share preview box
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
                    lineHeight = 16.sp,
                ),
                color = colors.label,
            )
        }

        // Single primary CTA + Tinted Share + Gray Modes
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            IzActionButton(
                text = if (isDaily) "Replay Today" else "Play Again",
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
