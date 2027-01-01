package app.dazzit.player.ui.components

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.LocalDazzitMotion
import java.util.WeakHashMap
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * Where a swipe on the full screen button turns the screen. Up lays the phone
 * on its left side, down on its right. Either one stands it up again.
 */
internal fun rotateTarget(landscape: Boolean, up: Boolean): Int = when {
    landscape -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    up -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    else -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
}

/** [modifier] goes on the button, [turn] (degrees) on its icon. */
internal class RotateSwipe(val modifier: Modifier, val turn: () -> Float)

@Composable
internal fun rememberRotateSwipe(): RotateSwipe {
    val activity = LocalActivity.current ?: return remember { RotateSwipe(Modifier) { 0f } }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val haptics = LocalHapticFeedback.current
    val motion by rememberUpdatedState(LocalDazzitMotion.current)
    val scope = rememberCoroutineScope()
    val turn = remember { Animatable(0f) }
    return remember(activity, landscape, haptics, scope) {
        fun rotate(up: Boolean) {
            activity.requestedOrientation = rotateTarget(landscape, up)
        }
        RotateSwipe(
            Modifier.pointerInput(activity, landscape) {
                val travel = 28.dp.toPx()
                var total = 0f
                var done = false
                fun settle() {
                    scope.launch { if (motion.enabled) turn.animateTo(0f, motion.smoothSpringSpec()) else turn.snapTo(0f) }
                }
                detectVerticalDragGestures(
                    onDragStart = { total = 0f; done = false },
                    onDragEnd = ::settle,
                    onDragCancel = ::settle,
                ) { change, dy ->
                    change.consume()
                    total += dy
                    if (motion.enabled) scope.launch { turn.snapTo((total / travel).coerceIn(-1f, 1f) * 45f) }
                    if (!done && abs(total) >= travel) {
                        done = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        rotate(up = total < 0f)
                    }
                }
            }.semantics {
                customActions = listOf(CustomAccessibilityAction("Rotate screen") { rotate(up = true); true })
            },
        ) { turn.value }
    }
}

private val playersOpen = WeakHashMap<Activity, Int>()

/** Gives rotation back to the phone once the player has closed. Turning the screen itself does not count. */
@Composable
internal fun ReleaseRotationWithPlayer() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        playersOpen[activity] = (playersOpen[activity] ?: 0) + 1
        onDispose {
            playersOpen[activity] = (playersOpen[activity] ?: 1) - 1
            if (!activity.isChangingConfigurations && !activity.isFinishing) {
                // The dragged player and the settled one swap places, so look again after the swap.
                activity.window.decorView.post {
                    if ((playersOpen[activity] ?: 0) <= 0 && !activity.isChangingConfigurations &&
                        activity.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    ) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }
    }
}
