package app.dazzit.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Track the raw gesture independently of its snapped output, with a wider release threshold. */
internal class SliderDetent(
    private val center: Float,
    private val capture: Float,
    private val tick: () -> Unit,
) {
    private var latched = false

    fun snap(raw: Float): Float {
        val near = abs(raw - center) <= capture * if (latched) 1.5f else 1f
        if (near && !latched) tick()
        latched = near
        return if (near) center else raw
    }

    fun release() {
        latched = false
    }
}

@Composable
internal fun rememberSliderDetent(center: Float, capture: Float): SliderDetent {
    val haptic = LocalHapticFeedback.current
    return remember(center, capture, haptic) {
        SliderDetent(center, capture) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
}

/** Keep the precise current digits visible, coalescing fast changes into one settling motion. */
@Composable
internal fun NumericReadout(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled || LocalDeepPerformanceMode.current) {
        Text(text = text, style = style, color = color, modifier = modifier)
        return
    }
    val offset = remember { Animatable(0f) }
    val previous = remember { mutableStateOf(text) }
    val scope = rememberCoroutineScope()
    SideEffect {
        if (previous.value != text) {
            previous.value = text
            if (!offset.isRunning) scope.launch {
                offset.snapTo(1f)
                offset.animateTo(0f, motion.springSpec(0.92f, 650f))
            }
        }
    }
    Text(
        text = text,
        style = style,
        color = color,
        modifier = modifier.graphicsLayer {
            translationY = 2.dp.toPx() * offset.value
            alpha = 1f - 0.14f * offset.value.coerceIn(0f, 1f)
        },
    )
}
