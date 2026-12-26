package app.dazzit.player.ui.hig

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.launch

/**
 * Apple HIG bottom sheet wrapper using continuous top corners, Regular material tint,
 * and a 36×5dp capsule grabber.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HigSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = rememberHigColors()
    val deepPerf = app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
    val finish = LocalSurfaceFinish.current
    val glassEnabled = LocalLiquidGlassEnabled.current
    val glassTransparency = LocalGlassTransparency.current.coerceIn(0.2f, 1.0f)
    val solidSurface = deepPerf || !glassEnabled ||
        finish == app.dazzit.player.data.SurfaceFinish.TONAL ||
        finish == app.dazzit.player.data.SurfaceFinish.MATTE
    val sheetContainerColor = remember(colors.isDark, solidSurface, glassTransparency) {
        if (solidSurface) {
            HigMaterial.Regular.tintColor(colors.isDark, 1f).copy(alpha = 1f)
        } else {
            HigMaterial.Regular.tintColor(colors.isDark, glassTransparency).let { c ->
                c.copy(alpha = c.alpha.coerceAtLeast(0.55f))
            }
        }
    }
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet, topOnly = true) }

    val childDepth = remember { LayerDepth() }
    val exposure = remember(sheetState) { mutableFloatStateOf(0f) }
    TrackOverlay { exposure.floatValue }
    val window = LocalView.current
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier.focusBehind(6f, 0.014f, childDepth::amount).onGloballyPositioned { coords ->
            val height = window.rootView.height.toFloat()
            exposure.floatValue = sheetExposure(height, coords.size.height.toFloat(), coords.positionInWindow().y)
        },
        sheetState = sheetState,
        shape = shape,
        containerColor = sheetContainerColor,
        scrimColor = Color.Black.copy(alpha = 0.34f),
        dragHandle = { HigGrabber() },
        content = {
            androidx.compose.runtime.CompositionLocalProvider(LocalLayerDepth provides childDepth) {
                content()
            }
        },
    )
}

@Composable
fun HigGrabber(modifier: Modifier = Modifier) {
    val colors = rememberHigColors()
    Box(
        modifier = modifier
            .padding(top = 6.dp, bottom = HigSpacing.x1)
            .size(width = 36.dp, height = 5.dp)
            .background(color = colors.tertiaryLabel, shape = CircleShape),
    )
}

/**
 * Apple HIG dialog surface using continuous squircle corners, Thick frosted material,
 * spring scale/opacity materialization, and dark audiophile legibility.
 */
@Composable
fun HigAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = true),
) {
    val motion = LocalDazzitMotion.current
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet) }
    val scale = remember { Animatable(if (motion.enabled) 0.92f else 1f) }
    val alpha = remember { Animatable(if (motion.enabled) 0f else 1f) }
    val enterSpring = higSnappySpring<Float>()

    LaunchedEffect(Unit) {
        if (motion.enabled) {
            launch { scale.animateTo(1f, enterSpring) }
            launch { alpha.animateTo(1f, enterSpring) }
        } else {
            scale.snapTo(1f)
            alpha.snapTo(1f)
        }
    }

    TrackOverlay { alpha.value }
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    this.alpha = alpha.value
                    shadowElevation = 24.dp.toPx()
                    this.shape = shape
                    clip = false
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .higMaterial(material = HigMaterial.Thick, shape = shape)
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (title != null) {
                    title()
                }
                if (text != null) {
                    text()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

/**
 * Convenience overload matching simple text confirmation dialogs cleanly.
 */
@Composable
fun HigSimpleAlertDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    dismissLabel: String? = null,
    destructive: Boolean = false,
) {
    val colors = rememberHigColors()
    HigAlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = title, style = HigType.headline, color = colors.label)
        },
        text = {
            Text(text = message, style = HigType.subheadline, color = colors.secondaryLabel)
        },
        dismissButton = dismissLabel?.let { label ->
            {
                HigButton(
                    text = label,
                    onClick = onDismissRequest,
                    style = HigButtonStyle.Gray,
                    size = HigButtonSize.Medium,
                )
            }
        },
        confirmButton = {
            HigButton(
                text = confirmLabel,
                onClick = onConfirm,
                style = HigButtonStyle.Filled,
                size = HigButtonSize.Medium,
                destructive = destructive,
            )
        },
    )
}
