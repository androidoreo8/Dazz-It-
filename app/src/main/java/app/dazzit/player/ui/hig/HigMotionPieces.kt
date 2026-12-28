package app.dazzit.player.ui.hig

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.delay

/*
 * Small shared motion pieces. All of them move only in graphicsLayer, run once per change,
 * and stand still when motion is off or in Deep Performance Mode.
 */

@Composable
private fun higMotionOn(): Boolean = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current

/** One place of a counting number. [place] counts from the right, so units stay units. */
internal data class HigDigit(val place: Int, val char: Char)

internal fun higDigits(value: Int): List<HigDigit> {
    val text = value.toString()
    return text.mapIndexed { index, char -> HigDigit(text.length - 1 - index, char) }
}

/** Remembers which way a number last moved: up rolls upwards, down rolls downwards. */
internal class HigRollDirection(private var value: Int) {
    private var rising = true

    fun rising(next: Int): Boolean {
        if (next != value) {
            rising = next > value
            value = next
        }
        return rising
    }
}

/** A count whose changed digits roll into place. Reads as one piece of text. */
@Composable
fun HigRollingNumber(
    value: Int,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    prefix: String = "",
    suffix: String = "",
) {
    val direction = remember { HigRollDirection(value) }
    val rising = direction.rising(value)
    val figures = style.copy(fontFeatureSettings = "tnum")
    val label = "$prefix$value$suffix"
    Row(
        modifier = modifier.clearAndSetSemantics { text = AnnotatedString(label) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (prefix.isNotEmpty()) Text(prefix, style = figures, color = color, maxLines = 1)
        higDigits(value).forEach { digit ->
            key(digit.place) { RollingDigit(digit.char, rising, figures, color) }
        }
        if (suffix.isNotEmpty()) Text(suffix, style = figures, color = color, maxLines = 1)
    }
}

@Composable
private fun RollingDigit(char: Char, rising: Boolean, style: TextStyle, color: Color) {
    var shown by remember { mutableStateOf(char) }
    var leaving by remember { mutableStateOf<Char?>(null) }
    val progress = remember { Animatable(1f) }
    val spec = higSnappySpring<Float>(visibilityThreshold = 0.001f)
    LaunchedEffect(char) {
        if (char == shown) return@LaunchedEffect
        leaving = shown
        shown = char
        progress.snapTo(0f)
        progress.animateTo(1f, spec)
        leaving = null
    }
    val sign = if (rising) 1f else -1f
    Box {
        leaving?.let { old ->
            Text(
                old.toString(),
                style = style,
                color = color,
                modifier = Modifier.graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    translationY = -sign * size.height * p * 0.8f
                    alpha = 1f - p
                },
            )
        }
        Text(
            shown.toString(),
            style = style,
            color = color,
            modifier = Modifier.graphicsLayer {
                val p = progress.value.coerceIn(0f, 1f)
                translationY = sign * size.height * (1f - p) * 0.8f
                alpha = p
            },
        )
    }
}

/** Fades and lifts content in whenever [key] changes. The first show is still. */
fun Modifier.higSwapIn(key: Any?): Modifier = composed {
    val progress = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(key) }
    val animate = higMotionOn()
    val spec = higSnappySpring<Float>(visibilityThreshold = 0.001f)
    LaunchedEffect(key) {
        if (key == seen) return@LaunchedEffect
        seen = key
        if (animate) progress.snapTo(0f)
        progress.animateTo(1f, spec)
    }
    graphicsLayer {
        val p = progress.value.coerceIn(0f, 1f)
        alpha = p
        translationY = (1f - p) * 6.dp.toPx()
    }
}

private const val SettleRows = 8

/** Lets the first few rows of a list rise into place, once. Scrolling back shows them still. */
fun Modifier.higSettleIn(index: Int = 0): Modifier = composed {
    var settled by rememberSaveable { mutableStateOf(false) }
    val animate = higMotionOn()
    val progress = remember { Animatable(if (settled || !animate || index >= SettleRows) 1f else 0f) }
    val spec = higSmoothSpring<Float>(visibilityThreshold = 0.001f)
    LaunchedEffect(Unit) {
        settled = true
        if (progress.value < 1f) {
            delay(index * 28L)
            progress.animateTo(1f, spec)
        }
    }
    graphicsLayer {
        val p = progress.value.coerceIn(0f, 1f)
        alpha = p
        translationY = (1f - p) * 14.dp.toPx()
    }
}

/** A short side-to-side shake each time [trigger] goes up, for input that was turned down. */
fun Modifier.higShake(trigger: Int): Modifier = composed {
    val offset = remember { Animatable(0f) }
    val animate = higMotionOn()
    LaunchedEffect(trigger) {
        if (trigger <= 0 || !animate) {
            offset.snapTo(0f)
        } else {
            offset.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.28f, stiffness = 1_400f),
                initialVelocity = 320f,
            )
        }
    }
    graphicsLayer { translationX = offset.value.dp.toPx() }
}

/** Swaps one small picture for another: the old one shrinks away as the new one grows in. */
@Composable
fun <T> HigMorph(state: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    var shown by remember { mutableStateOf(state) }
    var leaving by remember { mutableStateOf<List<T>>(emptyList()) }
    val progress = remember { Animatable(1f) }
    val spec = higToggleSpring<Float>(visibilityThreshold = 0.001f)
    LaunchedEffect(state) {
        if (state == shown) return@LaunchedEffect
        leaving = listOf(shown)
        shown = state
        progress.snapTo(0f)
        progress.animateTo(1f, spec)
        leaving = emptyList()
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        leaving.forEach { old ->
            Box(
                Modifier.graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    scaleX = 1f - 0.4f * p
                    scaleY = scaleX
                    alpha = 1f - p
                },
            ) { content(old) }
        }
        Box(
            Modifier.graphicsLayer {
                val p = progress.value
                scaleX = 0.6f + 0.4f * p
                scaleY = scaleX
                alpha = p.coerceIn(0f, 1f)
            },
        ) { content(shown) }
    }
}

/** Soft placeholder rows while a list loads. They breathe a few times, then rest. */
@Composable
fun HigSkeletonRows(modifier: Modifier = Modifier, rows: Int = 5) {
    val colors = rememberHigColors()
    val animate = higMotionOn()
    val glow = remember { Animatable(1f) }
    LaunchedEffect(animate) {
        if (!animate) {
            glow.snapTo(1f)
            return@LaunchedEffect
        }
        repeat(5) {
            glow.animateTo(0.45f, tween(650))
            glow.animateTo(1f, tween(650))
        }
    }
    val shape = remember { ContinuousRoundedShape(HigRadius.control) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "Loading"
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            }
            .graphicsLayer { alpha = glow.value.coerceIn(0f, 1f) }
            .padding(horizontal = HigSpacing.x2),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
    ) {
        repeat(rows) { row ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(HigSpacing.x6).background(colors.fill, shape))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                    Box(Modifier.fillMaxWidth(if (row % 2 == 0) 0.7f else 0.55f).height(12.dp).background(colors.fill, shape))
                    Box(Modifier.fillMaxWidth(0.35f).height(10.dp).background(colors.fill, shape))
                }
            }
        }
    }
}
