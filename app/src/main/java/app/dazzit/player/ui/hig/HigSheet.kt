package app.dazzit.player.ui.hig

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

@Composable
internal fun PopupGlass(
    modifier: Modifier,
    shape: Shape,
    motionState: LiquidGlassMotionState? = null,
    content: @Composable () -> Unit,
) {
    if (liquidSurfaceActive()) {
        val host = LocalLayerDepth.current
        if (host != null && !rememberHigSurfacePolicy().skipBlur) {
            DisposableEffect(host) {
                val token = Any()
                host.addReader(token)
                onDispose { host.removeReader(token) }
            }
        }
        NavigationGlass(
            modifier = modifier,
            shape = shape,
            style = LiquidGlassStyle.Overlay,
            hazeState = host?.backdrop,
            lightVelocity = motionState?.lightVelocity ?: { androidx.compose.ui.geometry.Offset.Zero },
        ) { content() }
    } else {
        Box(modifier.higMaterial(HigMaterial.Thick, shape)) { content() }
    }
}

/**
 * Apple HIG bottom sheet wrapper using continuous top corners, Regular material tint,
 * a 36×5dp capsule grabber, and unified interruptible backdrop depth tracking.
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
    val policy = rememberHigSurfacePolicy()
    val sheetContainerColor = remember(colors.isDark, policy) {
        resolveHigSurfaceColor(HigMaterial.Regular, colors.isDark, policy)
    }
    val scrimColor = if (policy.solidSurface) {
        Color.Black.copy(alpha = 0.42f)
    } else {
        Color.Black.copy(alpha = 0.34f)
    }
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet, topOnly = true) }

    val liquid = liquidSurfaceActive()
    val scope = rememberCoroutineScope()
    val childDepth = remember { LayerDepth() }
    val motionState = if (liquid && policy.animateMotion && !policy.skipBlur) {
        remember { LiquidGlassMotionState() }
    } else null
    // PopupGlass registers its own backdrop. Do not start a window blur before it mounts.
    if (!liquid) TrackOverlay()
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier.focusBehind(5f, childDepth::amount).popupSource(childDepth),
        sheetState = sheetState,
        shape = shape,
        containerColor = if (liquid) Color.Transparent else sheetContainerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = scrimColor,
        dragHandle = if (liquid) null else ({ HigGrabber() }),
        content = {
            if (liquid) {
                val motionModifier = if (motionState != null) {
                    Modifier.observeLiquidGlassMotion(motionState, applyTranslation = false)
                } else Modifier
                PopupGlass(Modifier.fillMaxWidth().then(motionModifier), shape, motionState = motionState) {
                    Column(Modifier.fillMaxWidth()) {
                        val expand = sheetState.currentValue == SheetValue.PartiallyExpanded
                        HigGrabber(
                            Modifier.align(Alignment.CenterHorizontally).clickable(
                                onClickLabel = if (expand) "Expand sheet" else "Dismiss sheet",
                            ) {
                                scope.launch {
                                    if (expand) sheetState.expand() else {
                                        sheetState.hide()
                                        if (!sheetState.isVisible) onDismissRequest()
                                    }
                                }
                            },
                        )
                        CompositionLocalProvider(LocalLayerDepth provides childDepth) { content() }
                    }
                }
            } else {
                CompositionLocalProvider(LocalLayerDepth provides childDepth) { content() }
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
 * Shared spring-materialized dialog shell that tracks backdrop depth via [LocalLayerDepth]
 * and honors reduced motion, deep performance mode, and opaque surface finishes.
 */
@Composable
fun HigOverlayDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = remember { ContinuousRoundedShape(HigRadius.sheet) },
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = true),
    content: @Composable (progress: Float) -> Unit,
) {
    val policy = rememberHigSurfacePolicy()
    val liquid = liquidSurfaceActive()
    val scale = remember { Animatable(if (policy.animateMotion) 0.94f else 1f) }
    val alpha = remember { Animatable(if (policy.animateMotion) 0f else 1f) }
    val enterScaleSpring = if (liquid) {
        liquidGlassSpring<Float>(visibilityThreshold = 0.005f)
    } else {
        higSnappySpring<Float>(visibilityThreshold = 0.005f)
    }
    val enterAlphaSpring = higSnappySpring<Float>(visibilityThreshold = 0.01f)

    LaunchedEffect(policy.animateMotion, enterScaleSpring, enterAlphaSpring) {
        if (policy.animateMotion) {
            launch { scale.animateTo(1f, enterScaleSpring) }
            launch { alpha.animateTo(1f, enterAlphaSpring) }
        } else {
            scale.snapTo(1f)
            alpha.snapTo(1f)
        }
    }

    if (!liquid) TrackOverlay()
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        // PopupGlass already clips to [shape]; skip duplicate squircle clipping on the animated outer layer.
        PopupGlass(
            shape = shape,
            modifier = modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    this.alpha = alpha.value.coerceIn(0f, 1f)
                },
        ) {
            content(1f)
        }
    }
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
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet) }
    HigOverlayDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = shape,
        properties = properties,
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
