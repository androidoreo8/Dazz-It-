package app.dazzit.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import kotlin.math.roundToInt

/** Five equal cells. The gap between two shapes holds the whole-star value. */
internal class StarStrip(val middle: Float, val pitch: Float, val width: Float) {
    fun center(index: Int) = middle + (index - 2) * pitch

    fun valueAt(x: Float): Float {
        val index = ((x - middle) / pitch + 2f).roundToInt().coerceIn(0, 4)
        return index + ((x - center(index)) / width + 0.5f).coerceIn(0f, 1f)
    }
}

internal fun starFill(value: Float, index: Int) = (value - index).coerceIn(0f, 1f)

// The left and right tips touch the unit square so the clip matches the visible width.
private val star by lazy {
    Path().apply {
        moveTo(0.5f, 0f)
        lineTo(0.65f, 0.32f)
        lineTo(1f, 0.38f)
        lineTo(0.75f, 0.64f)
        lineTo(0.81f, 1f)
        lineTo(0.5f, 0.83f)
        lineTo(0.19f, 1f)
        lineTo(0.25f, 0.64f)
        lineTo(0f, 0.38f)
        lineTo(0.35f, 0.32f)
        close()
    }
}

internal fun DrawScope.ratingStar(
    at: Offset, width: Float, fraction: Float, ink: Color, rim: Color, alpha: Float = 1f,
) {
    if (width <= 0f || alpha <= 0f) return
    withTransform({
        translate(at.x - width / 2, at.y - width / 2)
        scale(width, width, Offset.Zero)
    }) {
        drawPath(star, rim, alpha = alpha * 0.16f)
        if (fraction > 0f) clipRect(0f, 0f, fraction, 1f) {
            drawPath(star, ink, alpha = alpha)
        }
        drawPath(star, if (fraction == 1f) ink else rim, alpha = alpha,
            style = Stroke(width = 0.035f, join = StrokeJoin.Round))
    }
}

internal fun Modifier.ratingSlider(value: Float, commit: (Float) -> Unit, label: String = "Rate song") = semantics {
    val rating = StarRatingsStore.nearestQuarter(value) ?: 0f
    contentDescription = label
    stateDescription = rating.toString().removeSuffix(".0") + " of 5"
    progressBarRangeInfo = ProgressBarRangeInfo(rating, 0f..5f, steps = 19)
    setProgress { requested ->
        val target = StarRatingsStore.nearestQuarter(requested) ?: return@setProgress false
        if (target == rating) return@setProgress false
        commit(target)
        true
    }
}

@Composable
fun StarRatingRow(
    rating: Float,
    onRatingChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Rate song",
) {
    val colors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    val sound = LocalInterfaceSound.current
    val current = StarRatingsStore.nearestQuarter(rating) ?: 0f
    var drag by remember { mutableStateOf<Float?>(null) }
    val commit by rememberUpdatedState<(Float) -> Unit> { target ->
        onRatingChange(target)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        sound(InterfaceSound.SELECT)
    }
    Row(
        modifier.width(HigSpacing.minTouch * 5).ratingSlider(drag ?: current, commit, label)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        drag?.let { StarRatingsStore.nearestQuarter(it)?.let(commit) }
                        drag = null
                    },
                    onDragCancel = { drag = null },
                ) { change, _ ->
                    val pitch = size.width / 5f
                    drag = StarStrip(size.width / 2f, pitch, minOf(pitch, 24.dp.toPx())).valueAt(change.position.x)
                }
            },
    ) {
        repeat(5) { index ->
            val stars = index + 1
            Canvas(
                Modifier.weight(1f).height(HigSpacing.minTouch)
                    .semantics {
                        contentDescription = if (stars == 1) "Rate 1 star" else "Rate $stars stars"
                        selected = stars.toFloat() == current
                    }
                    .higPressable(role = Role.Button, onClick = {
                        commit(StarRatingsStore.afterTap(current, stars))
                    }),
            ) {
                ratingStar(center, minOf(size.width, 24.dp.toPx()), starFill(drag ?: current, index),
                    colors.accent, colors.secondaryLabel)
            }
        }
    }
}
