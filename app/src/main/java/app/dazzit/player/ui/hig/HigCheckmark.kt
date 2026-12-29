package app.dazzit.player.ui.hig

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.sound.toggleSound

/**
 * Normalized stroke control points for the SF-style checkmark.
 */
internal val HigCheckmarkPoints: List<Pair<Float, Float>> = listOf(
    0.16f to 0.54f,
    0.40f to 0.76f,
    0.84f to 0.26f,
)

/**
 * Crisp SF-style animated checkmark drawn with [PathMeasure.getSegment].
 */
@Composable
fun HigCheckmark(
    visible: Boolean,
    modifier: Modifier = Modifier,
    color: Color = rememberHigColors().accent,
    size: Dp = 14.dp,
) {
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = higSnappySpring(),
        label = "higCheckmarkProgress",
    )

    val fullPath = remember { Path() }
    val segmentPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }

    Canvas(modifier = modifier.size(size)) {
        if (progress <= 0f) return@Canvas
        val w = this.size.width
        val h = this.size.height

        fullPath.reset()
        val p0 = HigCheckmarkPoints[0]
        val p1 = HigCheckmarkPoints[1]
        val p2 = HigCheckmarkPoints[2]
        fullPath.moveTo(p0.first * w, p0.second * h)
        fullPath.lineTo(p1.first * w, p1.second * h)
        fullPath.lineTo(p2.first * w, p2.second * h)

        segmentPath.reset()
        pathMeasure.setPath(fullPath, false)
        pathMeasure.getSegment(0f, pathMeasure.length * progress, segmentPath, true)

        drawPath(
            path = segmentPath,
            color = color,
            style = Stroke(
                width = w * 0.15f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

/**
 * Circular HIG-styled checkbox that replaces stock Material [androidx.compose.material3.Checkbox].
 * Uses an animated fill, subtle border, haptic tick on toggle, and [HigCheckmark] draw-in.
 */
@Composable
fun HigCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 22.dp,
) {
    val colors = rememberHigColors()
    val haptics = LocalHapticFeedback.current
    val sound = LocalInterfaceSound.current
    val fillColor by animateColorAsState(
        targetValue = if (checked) colors.accent else Color.Transparent,
        animationSpec = higSnappySpring(),
        label = "higCheckboxFill",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            checked -> colors.accent
            enabled -> colors.tertiaryLabel
            else -> colors.separator
        },
        animationSpec = higSnappySpring(),
        label = "higCheckboxBorder",
    )
    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .size(44.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                interactionSource = interaction,
                indication = null,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(it)
                sound(toggleSound(it))
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(fillColor)
                .border(width = 1.6.dp, color = borderColor, shape = CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            HigCheckmark(
                visible = checked,
                color = app.dazzit.player.ui.theme.contrastingInk(colors.accent),
                size = size * 0.62f,
            )
        }
    }
}
