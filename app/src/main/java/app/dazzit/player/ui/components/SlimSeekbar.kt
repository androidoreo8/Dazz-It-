package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.HigSpacing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.ui.theme.LocalDazzitMotion

internal val SeekbarStyle.isSlim: Boolean
    get() = this == SeekbarStyle.DAZZLE || this == SeekbarStyle.GROOVE || this == SeekbarStyle.PULSE

/** Three quiet bars. Each answers the finger in its own way: by swelling, by colour, or by its handle. */
@Composable
internal fun SlimSeekbar(
    style: SeekbarStyle,
    progress: () -> Float,
    held: Boolean,
    ink: Color,
    accent: Color,
    gesture: Modifier,
    bufferedFraction: Float = 0f,
) {
    val motion = LocalDazzitMotion.current
    val grip by animateFloatAsState(if (held) 1f else 0f, motion.microSpringSpec(), label = "slimSeekGrip")
    Box(
        Modifier
            .fillMaxWidth()
            .then(gesture)
            .height(HigSpacing.minTouch)
            .testTag("styled_seekbar_${style.name.lowercase()}"),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val shown = progress().coerceIn(0f, 1f)
            val buffered = bufferedFraction.coerceIn(shown, 1f)
            drawSlimSeekbar(style, shown, buffered, ink, accent, grip)
        }
    }
}

/** A level that swells while you drag it. It moves with your finger and never jumps to where you touched. */
@Composable
internal fun SwellLevelBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    ink: Color,
    label: String,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val current by rememberUpdatedState(value.coerceIn(0f, 1f))
    val change by rememberUpdatedState(onValueChange)
    var held by remember { mutableStateOf(false) }
    val grip by animateFloatAsState(if (held) 1f else 0f, motion.microSpringSpec(), label = "swellGrip")
    Canvas(
        modifier
            .fillMaxWidth()
            .height(HigSpacing.minTouch)
            .semantics {
                contentDescription = label
                setProgress { change(it.coerceIn(0f, 1f)); true }
            }
            .progressSemantics(current)
            .pointerInput(Unit) {
                var level = 0f
                detectHorizontalDragGestures(
                    onDragStart = { held = true; level = current },
                    onDragEnd = { held = false },
                    onDragCancel = { held = false },
                ) { event, amount ->
                    event.consume()
                    level = (level + amount / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    change(level)
                }
            },
    ) {
        val inset = 6.dp.toPx() * (1f - grip)
        bar(inset, (7f + 6f * grip).dp.toPx(), current, current, ink.copy(alpha = 0.22f + 0.06f * grip), ink.copy(alpha = 0.78f + 0.22f * grip), ink)
    }
}

/** The three quiet bars. [grip] is how firmly the bar is held; widgets always draw it at rest. */
internal fun DrawScope.drawSlimSeekbar(
    style: SeekbarStyle,
    shown: Float,
    buffered: Float,
    ink: Color,
    accent: Color,
    grip: Float,
) {
    when (style) {
        SeekbarStyle.DAZZLE -> {
            val inset = 6.dp.toPx() * (1f - grip)
            bar(inset, (7f + 6f * grip).dp.toPx(), shown, buffered, ink.copy(alpha = 0.22f + 0.06f * grip), ink.copy(alpha = 0.78f + 0.22f * grip), ink)
        }
        SeekbarStyle.GROOVE -> {
            val inset = 6.dp.toPx()
            val fill = androidx.compose.ui.graphics.lerp(ink, accent, grip.coerceIn(0f, 1f))
            bar(inset, 4.dp.toPx(), shown, buffered, ink.copy(alpha = 0.26f), fill, ink)
            handle(inset, shown, (6f + 2f * grip).dp.toPx(), ink)
        }
        SeekbarStyle.PULSE -> {
            val inset = 6.dp.toPx()
            bar(inset, (2.5f + 1.5f * grip).dp.toPx(), shown, buffered, ink.copy(alpha = 0.22f), accent, ink)
            handle(inset, shown, (6f + 4f * grip).dp.toPx(), accent)
        }
        else -> Unit
    }
}

private fun DrawScope.bar(
    inset: Float,
    thickness: Float,
    shown: Float,
    buffered: Float,
    track: Color,
    fill: Color,
    ink: Color,
) {
    val width = (size.width - inset * 2f).coerceAtLeast(1f)
    val top = (size.height - thickness) / 2f
    val shape = Path().apply {
        addRoundRect(RoundRect(inset, top, inset + width, top + thickness, CornerRadius(thickness / 2f)))
    }
    // The ends stay round and the playhead stays straight, so a short song start never looks like a dot.
    clipPath(shape) {
        drawRect(track, Offset(inset, top), Size(width, thickness))
        if (buffered > shown) drawRect(ink.copy(alpha = 0.18f), Offset(inset, top), Size(width * buffered, thickness))
        drawRect(fill, Offset(inset, top), Size(width * shown, thickness))
    }
}

private fun DrawScope.handle(inset: Float, shown: Float, radius: Float, color: Color) {
    drawCircle(color, radius, Offset(inset + (size.width - inset * 2f) * shown, size.height / 2f))
}
