package app.dazzit.player.ui.hig

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

/**
 * Pure alpha calculation for large-to-inline title crossfade:
 * returns (largeTitleAlpha, inlineTitleAlpha).
 */
internal fun higTitleAlphas(collapseFraction: Float): Pair<Float, Float> {
    val f = collapseFraction.coerceIn(0f, 1f)
    return (1f - f) to f
}

/**
 * Collapsing iOS-style navigation bar: large left-aligned title fades down into a
 * centered inline headline with a Thin material backdrop and hairline bottom divider.
 */
@Composable
fun HigLargeTitleBar(
    title: String,
    collapseFraction: Float,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    hazeState: HazeState? = null,
) {
    val colors = rememberHigColors()
    val f = collapseFraction.coerceIn(0f, 1f)
    val (largeAlpha, inlineAlpha) = higTitleAlphas(f)
    val activeHaze = hazeState ?: LocalHigHazeState.current
    val deepPerf = LocalDeepPerformanceMode.current

    val containerModifier = if (f > 0.05f) {
        if (activeHaze != null && !deepPerf) {
            Modifier.hazeEffect(
                state = activeHaze,
                style = HigMaterial.Thin.toHazeStyle(colors.isDark),
            )
        } else {
            val baseTint = HigMaterial.Thin.tintColor(colors.isDark)
            Modifier.background(
                color = baseTint.copy(alpha = baseTint.alpha * f),
                shape = RectangleShape,
            )
        }
    } else {
        Modifier
    }

    Column(modifier = modifier.fillMaxWidth().then(containerModifier)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(HigSpacing.minTouch)
                .padding(horizontal = HigSpacing.x1),
        ) {
            if (leading != null) {
                Box(modifier = Modifier.align(Alignment.CenterStart)) {
                    leading()
                }
            }
            Text(
                text = title,
                style = HigType.headline,
                color = colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer { alpha = inlineAlpha },
            )
            if (trailing != null) {
                Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                    trailing()
                }
            }
        }
        if (largeAlpha > 0.01f) {
            Text(
                text = title,
                style = HigType.largeTitle,
                color = colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = HigSpacing.x2)
                    .padding(bottom = HigSpacing.x1 * largeAlpha)
                    .graphicsLayer {
                        alpha = largeAlpha
                        val scale = 0.92f + 0.08f * largeAlpha
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
        HorizontalDivider(
            thickness = higHairline(),
            color = colors.separator.copy(alpha = colors.separator.alpha * f),
        )
    }
}

/**
 * Authentic iOS 32dp segmented control with sliding spring thumb.
 */
@Composable
fun HigSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val colors = rememberHigColors()
    val safeIndex = selectedIndex.coerceIn(0, options.lastIndex)
    val trackShape = remember { ContinuousRoundedShape(9.dp) }
    val thumbShape = remember { ContinuousRoundedShape(7.dp) }
    val thumbColor = if (colors.isDark) Color(0xFF636366) else Color.White

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(trackShape)
            .background(color = colors.fill, shape = trackShape)
            .padding(2.dp),
    ) {
        val segmentWidth = maxWidth / options.size
        val thumbOffsetX by animateDpAsState(
            targetValue = segmentWidth * safeIndex,
            animationSpec = higSmoothSpring(),
            label = "higSegmentedThumbX",
        )

        Box(
            modifier = Modifier
                .offset(x = thumbOffsetX)
                .width(segmentWidth)
                .fillMaxHeight()
                .shadow(elevation = 1.dp, shape = thumbShape, clip = false)
                .background(color = thumbColor, shape = thumbShape),
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            options.forEachIndexed { index, label ->
                val isSelected = index == safeIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(thumbShape)
                        .semantics { selected = isSelected }
                        .clickable(
                            role = Role.Tab,
                            onClick = { onSelect(index) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = HigType.subheadline.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = colors.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
