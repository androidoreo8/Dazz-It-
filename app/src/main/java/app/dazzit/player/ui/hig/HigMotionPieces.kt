package app.dazzit.player.ui.hig

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion

internal fun iconMorphScale(selected: Boolean, selectedScale: Float, pressed: Boolean): Float = when {
    pressed -> 0.94f
    selected -> selectedScale
    else -> 1f
}

/** Keep the icon and its hit target in place. A quick reversal retargets the live scale. */
internal fun Modifier.higIconMorph(
    selected: Boolean,
    selectedScale: Float = 1.05f,
    interactionSource: InteractionSource? = null,
): Modifier = composed {
    if (!LocalDazzitMotion.current.enabled || LocalDeepPerformanceMode.current) {
        return@composed if (selected) graphicsLayer(scaleX = selectedScale, scaleY = selectedScale) else this
    }
    val pressed = interactionSource?.collectIsPressedAsState()?.value == true
    val scale = animateFloatAsState(
        targetValue = iconMorphScale(selected, selectedScale, pressed),
        animationSpec = higSnappySpring(visibilityThreshold = 0.001f),
        label = "iconMorph",
    )
    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}
