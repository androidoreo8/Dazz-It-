package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.LocalDazzitMotion

/**
 * Shared deep Performance Mode flag. When true, wave animations freeze statically,
 * morphing pills snap instantly, ambient blur/pulse effects halt, and non-essential
 * background polling pauses to keep low-end devices responsive.
 */
val LocalDeepPerformanceMode = compositionLocalOf { false }

/**
 * Shared status holder for Seamless Quality Upgrade / Pidazz It! pill shown directly
 * below the fidelity badge across every Player UI.
 */
enum class QualityUpgradePhase {
    IDLE,
    PIDAZZING,
    UPGRADED,
    CACHED_FOR_NEXT_PLAY,
    UNAVAILABLE,
}

data class QualityUpgradeUiStatus(
    val phase: QualityUpgradePhase = QualityUpgradePhase.IDLE,
    val label: String = "",
    val detail: String = "",
)

val LocalQualityUpgradeStatus = compositionLocalOf { QualityUpgradeUiStatus() }

/**
 * Shared callback for manually triggering `Pidazz It!` (Seamless Quality Upgrade search
 * across local files & priority-ranked addons) from any player swipebar.
 */
val LocalPidazzItTrigger = compositionLocalOf<() -> Unit> { {} }

/**
 * Animated pill container that smoothly morphs width, tint, and label crossfade with
 * damped spring physics whenever its text shortens or lengthens.
 * Snaps instantaneously when [LocalDeepPerformanceMode] is active.
 */
@Composable
fun MorphingPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    borderColor: Color = contentColor.copy(alpha = 0.22f),
    leadingContent: (@Composable () -> Unit)? = null,
    testTag: String? = null,
) {
    val pillMotion = LocalDazzitMotion.current
    val animate = pillMotion.enabled && !LocalDeepPerformanceMode.current
    val animatedContainer by if (!animate) {
        androidx.compose.runtime.rememberUpdatedState(containerColor)
    } else {
        animateColorAsState(
            targetValue = containerColor,
            animationSpec = pillMotion.microSpringSpec(),
            label = "morph_pill_bg",
        )
    }
    val animatedContent by if (!animate) {
        androidx.compose.runtime.rememberUpdatedState(contentColor)
    } else {
        animateColorAsState(
            targetValue = contentColor,
            animationSpec = pillMotion.microSpringSpec(),
            label = "morph_pill_fg",
        )
    }
    val sizeModifier = if (animate) {
        Modifier.animateContentSize(animationSpec = pillMotion.smoothSpringSpec())
    } else Modifier

    CompactStatusPill(
        color = animatedContainer,
        borderColor = borderColor,
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .then(sizeModifier),
    ) {
        leadingContent?.invoke()
        if (!animate) {
            Text(label, color = animatedContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            AnimatedContent(
                targetState = label,
                transitionSpec = {
                    fadeIn(animationSpec = pillMotion.microSpringSpec()) togetherWith
                        fadeOut(animationSpec = pillMotion.microSpringSpec())
                },
                label = "morph_pill_text",
            ) { text ->
                Text(text, color = animatedContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Compact morphing pill rendered directly below the top-left fidelity badge across
 * every Player UI whenever a Seamless Quality Upgrade / Pidazz It! job is active or
 * recently completed.
 */
@Composable
fun PidazzingStatusPill(
    status: QualityUpgradeUiStatus = LocalQualityUpgradeStatus.current,
    modifier: Modifier = Modifier,
) {
    if (status.phase == QualityUpgradePhase.IDLE || status.label.isBlank()) return
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val (bg, fg) = when (status.phase) {
        QualityUpgradePhase.PIDAZZING ->
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.90f) to
                MaterialTheme.colorScheme.onPrimaryContainer
        QualityUpgradePhase.UPGRADED ->
            Color(0xFF134E4A).copy(alpha = 0.90f) to Color(0xFF99F6E4)
        QualityUpgradePhase.CACHED_FOR_NEXT_PLAY ->
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.90f) to
                MaterialTheme.colorScheme.onSecondaryContainer
        QualityUpgradePhase.UNAVAILABLE ->
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f) to
                MaterialTheme.colorScheme.onSurfaceVariant
        QualityUpgradePhase.IDLE -> Color.Transparent to Color.Transparent
    }

    MorphingPill(
        label = status.label,
        containerColor = bg,
        contentColor = fg,
        modifier = modifier,
        testTag = "pidazzing_status_pill",
        leadingContent = {
            when (status.phase) {
                QualityUpgradePhase.PIDAZZING -> {
                    if (!animate) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Upgrading quality",
                            tint = fg,
                            modifier = Modifier.size(CompactPillIconSize),
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(CompactPillIconSize),
                            strokeWidth = 1.6.dp,
                            color = fg,
                        )
                    }
                }
                QualityUpgradePhase.UPGRADED -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Quality upgraded",
                        tint = fg,
                        modifier = Modifier.size(CompactPillIconSize),
                    )
                }
                QualityUpgradePhase.CACHED_FOR_NEXT_PLAY,
                QualityUpgradePhase.UNAVAILABLE -> {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = status.label,
                        tint = fg,
                        modifier = Modifier.size(CompactPillIconSize),
                    )
                }
                QualityUpgradePhase.IDLE -> Unit
            }
        },
    )
}
