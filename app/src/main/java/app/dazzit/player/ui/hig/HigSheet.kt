package app.dazzit.player.ui.hig

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import app.dazzit.player.dap.dapControlsEnabled
import app.dazzit.player.dap.dapFocusBoundary
import app.dazzit.player.dap.usingDapKeys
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
    if (blockedByLock(onDismissRequest)) return
    val colors = rememberHigColors()
    val policy = rememberHigSurfacePolicy()
    val sheetContainerColor = remember(colors.isDark, policy) {
        resolveHigSurfaceColor(HigMaterial.Regular, colors.isDark, policy)
    }
    val customSurface = popupCustomSurfaceActive()
    val glassBackdrop = popupGlassActive()
    val scrimColor = when {
        glassBackdrop -> Color.Black.copy(alpha = if (colors.isDark) 0.26f else 0.22f)
        policy.solidSurface -> Color.Black.copy(alpha = 0.42f)
        else -> Color.Black.copy(alpha = 0.34f)
    }
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet, topOnly = true) }

    val scope = rememberCoroutineScope()
    val motionState = if (liquidSurfaceActive() && policy.animateMotion && !policy.skipBlur) {
        remember { LiquidGlassMotionState() }
    } else null
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = if (customSurface) androidx.compose.ui.graphics.RectangleShape else shape,
        containerColor = if (customSurface) Color.Transparent else sheetContainerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = scrimColor,
        dragHandle = if (customSurface) null else ({ HigGrabber() }),
        // The glass runs down behind the navigation bar. Its content is padded instead.
        contentWindowInsets = { if (customSurface) WindowInsets(0) else BottomSheetDefaults.windowInsets },
        content = {
            SheetSystemBars(colors.isDark)
            app.dazzit.player.dap.BindDapWindow(onDismissRequest)
            // Material's Back only half-closes a tall sheet, which the wheel would open again.
            // Back handlers inside [content] still come first.
            BackHandler(enabled = usingDapKeys() || dapControlsEnabled(), onBack = onDismissRequest)
            if (usingDapKeys()) {
                LaunchedEffect(sheetState, sheetState.currentValue) {
                    if (sheetState.currentValue == SheetValue.PartiallyExpanded) sheetState.expand()
                }
            }
            if (customSurface) {
                val motionModifier = if (motionState != null) {
                    Modifier.observeLiquidGlassMotion(motionState, applyTranslation = false)
                } else Modifier
                PopupGlass(
                    modifier = Modifier.fillMaxWidth().then(motionModifier).dapFocusBoundary(),
                    shape = shape,
                    lightVelocity = motionState?.lightVelocity ?: { Offset.Zero },
                ) {
                    Column(Modifier.fillMaxWidth().windowInsetsPadding(BottomSheetDefaults.windowInsets)) {
                        val expand = sheetState.currentValue == SheetValue.PartiallyExpanded
                        // Reverse closes the sheet, so the wheel can start on its content.
                        val wheel = usingDapKeys()
                        HigGrabber(
                            Modifier.align(Alignment.CenterHorizontally).focusProperties {
                                if (wheel) canFocus = false
                            }.clickable(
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
                        CompositionLocalProvider(LocalPopupHost provides LocalView.current) { content() }
                    }
                }
            } else {
                CompositionLocalProvider(LocalPopupHost provides LocalView.current) {
                    Column(Modifier.fillMaxWidth().dapFocusBoundary(), content = content)
                }
            }
        },
    )
}

/**
 * Material colors a sheet's system bars from the phone's own light or dark setting. They have to
 * follow the app's theme, or a light phone puts a white navigation bar over a dark sheet.
 */
@Composable
private fun SheetSystemBars(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = view.hostWindow() ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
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
 * Shared spring-materialized dialog shell that honors reduced motion, deep performance mode, and opaque surface finishes.
 */
@Composable
fun HigOverlayDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = remember { ContinuousRoundedShape(HigRadius.sheet) },
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = true),
    content: @Composable (progress: Float) -> Unit,
) {
    if (blockedByLock(onDismissRequest)) return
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

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        app.dazzit.player.dap.BindDapWindow(onDismissRequest)
        BackHandler(
            enabled = properties.dismissOnBackPress && (usingDapKeys() || dapControlsEnabled()),
            onBack = onDismissRequest,
        )
        // PopupGlass already clips to [shape]; skip duplicate squircle clipping on the animated outer layer.
        PopupGlass(
            shape = shape,
            modifier = modifier
                .fillMaxWidth()
                .dapFocusBoundary()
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
@OptIn(ExperimentalLayoutApi::class)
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
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
