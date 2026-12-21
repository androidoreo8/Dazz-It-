package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
 * Landscape & wide-screen left-shift container that anchors a Player UI stage cleanly to
 * the left ~50% of the display (auto-fit safe, zero clipping), leaving portrait layouts
 * untouched. Cassette Walkman deliberately opts out.
 */
@Composable
fun LandscapeLeftShiftContainer(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier) {
        val isWideLandscape = enabled && maxWidth > maxHeight && maxWidth >= 600.dp
        if (isWideLandscape) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxWidth(0.52f)
                    .align(Alignment.CenterStart),
                content = content,
            )
        } else {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.align(Alignment.Center),
                content = content,
            )
        }
    }
}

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
    val perfMode = LocalDeepPerformanceMode.current
    val animatedContainer by if (perfMode) {
        androidx.compose.runtime.rememberUpdatedState(containerColor)
    } else {
        animateColorAsState(
            targetValue = containerColor,
            animationSpec = tween(durationMillis = 220),
            label = "morph_pill_bg",
        )
    }
    val animatedContent by if (perfMode) {
        androidx.compose.runtime.rememberUpdatedState(contentColor)
    } else {
        animateColorAsState(
            targetValue = contentColor,
            animationSpec = tween(durationMillis = 220),
            label = "morph_pill_fg",
        )
    }
    val sizeModifier = if (perfMode) {
        Modifier
    } else {
        Modifier.animateContentSize(
            animationSpec = spring(
                dampingRatio = 0.78f,
                stiffness = Spring.StiffnessMediumLow,
            ),
        )
    }

    Surface(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .then(sizeModifier),
        shape = RoundedCornerShape(999.dp),
        color = animatedContainer,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            leadingContent?.invoke()
            if (perfMode) {
                Text(
                    text = label,
                    color = animatedContent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    letterSpacing = 0.2.sp,
                )
            } else {
                AnimatedContent(
                    targetState = label,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(160)) togetherWith
                            fadeOut(animationSpec = tween(120))
                    },
                    label = "morph_pill_text",
                ) { text ->
                    Text(
                        text = text,
                        color = animatedContent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        letterSpacing = 0.2.sp,
                    )
                }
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
    val perfMode = LocalDeepPerformanceMode.current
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
                    if (perfMode) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Upgrading quality",
                            tint = fg,
                            modifier = Modifier.size(11.dp),
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(10.dp),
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
                        modifier = Modifier.size(11.dp),
                    )
                }
                QualityUpgradePhase.CACHED_FOR_NEXT_PLAY,
                QualityUpgradePhase.UNAVAILABLE -> {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = status.label,
                        tint = fg,
                        modifier = Modifier.size(11.dp),
                    )
                }
                QualityUpgradePhase.IDLE -> Unit
            }
        },
    )
}
