package app.dazzit.player.ui.hig

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.delay

private val AppleDestructiveRed = Color(0xFFFF453A)

/**
 * Apple-style two-tap destructive / reset confirmation button.
 * - First tap: turns system red (`#FF453A`), shows [armedLabel], and shakes gently for 5 seconds.
 * - Second tap within 5s: fires [onConfirm] and disarms immediately.
 * - Auto-resets to idle after [armDurationMs] (5,000 ms default).
 * Shared across both `Daxx` and `Obby`.
 */
@Composable
fun HigArmAndConfirmButton(
    idleLabel: String,
    armedLabel: String = "Tap again",
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    armDurationMs: Long = 5_000L,
    idleContainerColor: Color = rememberHigColors().fill,
    idleContentColor: Color = rememberHigColors().label,
) {
    val haptic = LocalHapticFeedback.current
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    var armed by remember { mutableStateOf(false) }

    LaunchedEffect(armed) {
        if (armed) {
            delay(armDurationMs)
            armed = false
        }
    }

    val containerColor by animateColorAsState(
        targetValue = if (armed) AppleDestructiveRed else idleContainerColor,
        animationSpec = if (animate) higSmoothSpring() else snap(),
        label = "armConfirmBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (armed) Color.White else idleContentColor,
        animationSpec = if (animate) higSmoothSpring() else snap(),
        label = "armConfirmFg",
    )

    val shakeTransition = rememberInfiniteTransition(label = "armConfirmShake")
    val shakeOffsetPx by if (armed && animate) {
        shakeTransition.animateFloat(
            initialValue = -5f,
            targetValue = 5f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 72, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "armShakeX",
        )
    } else {
        remember { mutableStateOf(0f) }
    }

    val pressScale = remember { Animatable(1f) }
    val snappySpring = higSnappySpring<Float>()
    LaunchedEffect(armed, animate) {
        if (armed && animate) {
            pressScale.snapTo(0.95f)
            pressScale.animateTo(1f, snappySpring)
        } else {
            pressScale.snapTo(1f)
        }
    }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .graphicsLayer {
                translationX = if (armed) shakeOffsetPx else 0f
                scaleX = pressScale.value
                scaleY = pressScale.value
            }
            .clip(CircleShape)
            .background(containerColor, CircleShape)
            .border(
                width = higHairline(),
                color = if (armed) AppleDestructiveRed.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.14f),
                shape = CircleShape,
            )
            .higPressable(
                onClick = {
                    if (!armed) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        armed = true
                    } else {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        armed = false
                        onConfirm()
                    }
                },
                role = Role.Button,
                pressedScale = 0.96f,
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (armed) armedLabel else idleLabel,
            style = HigType.subheadline.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1,
        )
    }
}

/**
 * Poweramp-style track removal prompt:
 * - Far-left: **Delete File** (deletes from storage — guarded by 5s red shake double-tap!)
 * - Right: **Remove Entry** (removes from playlist/library only, keeps file on disk) + **Noddit** (cancel)
 */
@Composable
fun HigTrackDeleteDialog(
    trackTitle: String,
    entryActionLabel: String = "Remove Entry",
    onDeleteFile: () -> Unit,
    onRemoveEntry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = rememberHigColors()
    HigAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = "Remove track?", style = HigType.headline, color = colors.label)
        },
        text = {
            Text(
                text = "\"$trackTitle\" — remove only from this list, or permanently delete the file from storage.",
                style = HigType.subheadline,
                color = colors.secondaryLabel,
            )
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HigArmAndConfirmButton(
                    idleLabel = "Delete File",
                    armedLabel = "Confirm Delete",
                    onConfirm = {
                        onDeleteFile()
                        onDismiss()
                    },
                    modifier = Modifier.height(44.dp),
                    idleContainerColor = AppleDestructiveRed.copy(alpha = 0.16f),
                    idleContentColor = AppleDestructiveRed,
                )
                HigButton(
                    text = entryActionLabel,
                    onClick = {
                        onRemoveEntry()
                        onDismiss()
                    },
                    style = HigButtonStyle.Filled,
                    size = HigButtonSize.Small,
                    modifier = Modifier.weight(1f).height(44.dp),
                )
            }
        },
        dismissButton = {
            HigButton(
                text = "Noddit",
                onClick = onDismiss,
                style = HigButtonStyle.Gray,
                size = HigButtonSize.Small,
            )
        },
    )
}
