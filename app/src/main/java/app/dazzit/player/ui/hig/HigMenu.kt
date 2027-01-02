package app.dazzit.player.ui.hig

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import app.dazzit.player.dap.dapFocusBoundary
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/**
 * Pure position provider aligning the popover to the anchor start, placing it below
 * with [gapPx], flipping above when it doesn't fit below, and clamping within [marginPx].
 */
internal class HigMenuPositionProvider(
    private val marginPx: Int,
    private val gapPx: Int,
    private val onFlipped: (Boolean) -> Unit = {},
    private val onPivot: (Float) -> Unit = {},
    private val alignEnd: Boolean = false,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
        val endOnRight = layoutDirection == LayoutDirection.Ltr
        val anchorRightEdge = (alignEnd && endOnRight) || (!alignEnd && !endOnRight)
        val left = if (anchorRightEdge) anchorBounds.right - popupContentSize.width else anchorBounds.left
        val x = left.coerceIn(marginPx, maxX)

        val belowY = anchorBounds.bottom + gapPx
        val aboveY = anchorBounds.top - gapPx - popupContentSize.height
        val fitsBelow = belowY + popupContentSize.height <= windowSize.height - marginPx
        val fitsAbove = aboveY >= marginPx

        val flipped = !fitsBelow && fitsAbove
        onFlipped(flipped)
        val pivotX = if (anchorRightEdge) anchorBounds.right else anchorBounds.left
        onPivot(((pivotX - x).toFloat() / popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f))

        val rawY = if (flipped) aboveY else belowY
        val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
        val y = rawY.coerceIn(marginPx, maxY)
        return IntOffset(x, y)
    }
}

/**
 * macOS/iOS-style contextual popover menu. Place inside a [Box] with its anchor,
 * like Material3 `DropdownMenu`. Keeps the [Popup] composed until its exit spring finishes.
 */
@Composable
fun HigPopoverMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false,
    minWidth: Dp = 200.dp,
    maxWidth: Dp = 280.dp,
    maxHeightFraction: Float = 0.72f,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (expanded && blockedByLock(onDismissRequest)) return
    val transitionState = remember { MutableTransitionState(false) }
    transitionState.targetState = expanded

    if (!expanded && transitionState.isIdle && !transitionState.currentState) return

    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val windowSize = LocalWindowInfo.current.containerSize
    val containerWidthPx = windowSize.width
    val containerHeightPx = windowSize.height
    val (clampedMinWidth, clampedMaxWidth, menuMaxHeight) = remember(
        containerWidthPx,
        containerHeightPx,
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        density,
        minWidth,
        maxWidth,
        maxHeightFraction,
    ) {
        val availableWidth = if (containerWidthPx > 0) {
            with(density) { containerWidthPx.toDp() }
        } else {
            configuration.screenWidthDp.dp
        }
        val availableHeight = if (containerHeightPx > 0) {
            with(density) { containerHeightPx.toDp() }
        } else {
            configuration.screenHeightDp.dp
        }
        val safeMaxW = (availableWidth - HigSpacing.x1 * 2).coerceAtLeast(HigSpacing.minTouch * 2)
        val maxW = minOf(maxWidth, safeMaxW)
        val minW = minOf(minWidth, maxW)
        val maxH = ((availableHeight - HigSpacing.x1 * 2) * maxHeightFraction.coerceIn(0.25f, 1f))
            .coerceAtLeast(HigSpacing.minTouch * 2)
        Triple(minW, maxW, maxH)
    }
    val marginPx = with(density) { HigSpacing.x1.roundToPx() }
    val gapPx = with(density) { 6.dp.roundToPx() }
    // Start at the correct edge even before the popup window reports its first bounds.
    val direction = LocalLayoutDirection.current
    val initialAnchorRight = (alignEnd && direction == LayoutDirection.Ltr) ||
        (!alignEnd && direction == LayoutDirection.Rtl)
    var pivot by remember(alignEnd, direction) {
        mutableStateOf(if (initialAnchorRight) 1f else 0f)
    }
    var flipped by remember { mutableStateOf(false) }

    val positionProvider = remember(marginPx, gapPx, alignEnd, direction) {
        HigMenuPositionProvider(
            marginPx = marginPx,
            gapPx = gapPx,
            onFlipped = { flipped = it },
            onPivot = { pivot = it },
            alignEnd = alignEnd,
        )
    }

    val fadeOnly = !LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val transition = updateTransition(transitionState, label = "higPopoverMenu")
    val scale by transition.animateFloat(
        transitionSpec = { if (targetState) higSmoothSpring() else higSnappySpring() },
        label = "higPopoverMenuScale",
    ) { shown -> if (shown) 1f else 0.95f }
    val menuAlpha by transition.animateFloat(
        transitionSpec = {
            if (fadeOnly) tween(durationMillis = if (targetState) 120 else 100) else higSnappySpring()
        },
        label = "higPopoverMenuAlpha",
    ) { shown -> if (shown) 1f else 0f }

    val shape = remember { ContinuousRoundedShape(HigRadius.menu) }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = expanded),
    ) {
        val menuScroll = rememberScrollState()
        val keys = app.dazzit.player.dap.BindDapWindow(onDismissRequest, popup = true)
        PopupGlass(
            shape = shape,
            menu = true,
            modifier = modifier.then(keys)
                .dapFocusBoundary()
                .graphicsLayer {
                    scaleX = scale.coerceAtMost(1f)
                    scaleY = scaleX
                    this.alpha = menuAlpha.coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(pivot, if (flipped) 1f else 0f)
                }
                .widthIn(min = clampedMinWidth, max = clampedMaxWidth),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = menuMaxHeight)
                    .dapScroll(menuScroll)
                    .verticalScroll(menuScroll),
                content = content,
            )
        }
    }
}

@Composable
fun HigMenuItem(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    checked: Boolean? = null,
    destructive: Boolean = false,
    showDivider: Boolean = true,
    subtitle: String? = null,
    trailingText: String? = null,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
    maxLines: Int = 2,
) {
    val colors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    val tint = if (destructive) colors.systemRed else colors.label

    Column(modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = HigSpacing.minTouch)
                .higPressable(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                    enabled = enabled,
                    role = Role.Button,
                    pressedScale = 0.985f,
                )
                .padding(horizontal = 18.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            if (checked != null) {
                Box(
                    modifier = Modifier.width(20.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    HigCheckmark(
                        visible = checked,
                        color = if (destructive) colors.systemRed else colors.accent,
                        size = 14.dp,
                    )
                }
            }
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp).glassIconShadow(),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = if (liquidSurfaceActive()) HigType.body.copy(shadow = GlassTextShadow) else HigType.body,
                    color = tint,
                    maxLines = maxLines.coerceAtLeast(1),
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = HigType.caption1,
                        color = colors.secondaryLabel,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!trailingText.isNullOrBlank()) {
                Text(
                    text = trailingText,
                    style = HigType.footnote,
                    color = colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp).glassIconShadow(),
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                thickness = higHairline(),
                color = colors.separator,
            )
        }
    }
}

/** Reusable back header for inline drill-down sub-menus inside [HigPopoverMenu]. */
@Composable
fun HigMenuSubHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = HigSpacing.minTouch)
                .higPressable(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onBack()
                    },
                    role = Role.Button,
                    pressedScale = 0.985f,
                )
                .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                tint = colors.label,
                modifier = Modifier.size(18.dp).glassIconShadow(),
            )
            Text(
                text = title,
                style = if (liquidSurfaceActive()) HigType.headline.copy(shadow = GlassTextShadow) else HigType.headline,
                color = colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(
            thickness = higHairline(),
            color = colors.separator,
        )
    }
}

/** Lightweight info/tooltip popover content block for [HigPopoverMenu]. */
@Composable
fun HigInfoPopoverContent(
    title: String,
    body: String,
    actionLabel: String = "Got it",
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = rememberHigColors()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = HigSpacing.x2, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Text(
            text = title,
            style = if (liquidSurfaceActive()) HigType.headline.copy(shadow = GlassTextShadow) else HigType.headline,
            color = colors.label,
        )
        Text(
            text = body,
            style = HigType.subheadline,
            color = colors.secondaryLabel,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = HigSpacing.half),
            horizontalArrangement = Arrangement.End,
        ) {
            HigButton(
                text = actionLabel,
                onClick = onDismiss,
                style = HigButtonStyle.Tinted,
                size = HigButtonSize.Small,
            )
        }
    }
}

@Composable
fun HigMenuSectionDivider(modifier: Modifier = Modifier) {
    val colors = rememberHigColors()
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(HigSpacing.x1)
            .background(colors.fill),
    )
}
