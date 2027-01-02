package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Indication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import app.dazzit.player.ui.hig.HigSpacing
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import app.dazzit.player.ui.screens.DazzDraw
import app.dazzit.player.ui.screens.DrawSource
import androidx.compose.ui.layout.positionInParent
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.hig.higIconMorph
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.hig.liquidSurfaceActive
import androidx.compose.ui.unit.lerp
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.screens.LocalDazzDraw
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale

/** Battery percentage as a 0..1 fraction clipped at the battery reading. */
internal fun batteryFillFraction(percent: Int): Float =
    percent.coerceIn(0, 100) / 100f

/** Shared visibility policy for the optional nav battery light across both shells. */
internal fun shouldShowNavBattery(
    batteryBarEnabled: Boolean,
    hideStatusBar: Boolean,
    isScreenPinned: Boolean,
    statusBarHiddenByInsets: Boolean,
): Boolean = batteryBarEnabled &&
    (hideStatusBar || isScreenPinned || statusBarHiddenByInsets)

@Composable
internal fun rememberNavBatteryState(
    batteryBarEnabled: Boolean,
    hideStatusBar: Boolean,
): Pair<BatteryAndPinState, Boolean> {
    val batteryState = rememberBatteryAndPinState()
    val density = LocalDensity.current
    val statusBarHiddenByInsets = WindowInsets.statusBars.getTop(density) == 0
    val show = shouldShowNavBattery(
        batteryBarEnabled = batteryBarEnabled,
        hideStatusBar = hideStatusBar,
        isScreenPinned = batteryState.isScreenPinned,
        statusBarHiddenByInsets = statusBarHiddenByInsets,
    )
    return batteryState to show
}

/**
 * Subtle tier-colored battery light that fades rightward and stops exactly at [percent].
 * Rendered behind nav controls so glyphs stay legible.
 */
@Composable
internal fun NavBatteryFadeLight(
    percent: Int,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val batteryColor by animateColorAsState(
        targetValue = resolveBatteryTierColor(percent, isDark = isDarkSurface),
        animationSpec = motion.tweenSpec(300),
        label = "navBatteryTierColor",
    )
    val batteryFraction by animateFloatAsState(
        targetValue = batteryFillFraction(percent),
        animationSpec = motion.tweenSpec(320),
        label = "navBatteryFillFraction",
    )
    // NavigationGlass already clips the full bar. Reuse the gradients across unrelated redraws.
    Spacer(modifier.drawWithCache {
        val fillWidth = size.width * batteryFraction.coerceIn(0f, batteryFillFraction(percent))
        if (fillWidth <= 0f) return@drawWithCache onDrawBehind { }
        val washAlpha = if (isDarkSurface) 0.14f else 0.10f
        val edgeAlpha = if (isDarkSurface) 0.24f else 0.28f
        val stripHeight = 1.5.dp.toPx().coerceAtMost(size.height)
        val wash = Brush.horizontalGradient(
            0f to batteryColor.copy(alpha = washAlpha),
            0.58f to batteryColor.copy(alpha = washAlpha * 0.45f),
            1f to batteryColor.copy(alpha = 0f),
            endX = fillWidth,
        )
        val edge = Brush.horizontalGradient(
            0f to batteryColor.copy(alpha = edgeAlpha),
            1f to batteryColor.copy(alpha = 0f),
            endX = fillWidth,
        )
        onDrawBehind {
            clipRect(right = fillWidth) {
                drawRect(wash, size = Size(fillWidth, size.height))
                drawRect(edge, topLeft = Offset(0f, size.height - stripHeight), size = Size(fillWidth, stripHeight))
            }
        }
    })
}

/**
 * Shared 3-column icon-only Stitch Primary Navigation Bar: Home | Library | Settings.
 * On arriving at the selected tab, its icon morphs smoothly into the Player shortcut.
 * When scrolled and [collapsedMiniplayerVisible] is true, smoothly morphs the miniplayer into the
 * exact height of the nav bar, eliminates all other nav buttons, and disables the active button's
 * player trigger while preserving the battery indicator bar.
 */
fun resolveCollapsedLeftNavTab(
    activeTab: PrimaryNavTab,
    previousTab: PrimaryNavTab?,
): PrimaryNavTab =
    previousTab?.takeIf { it != activeTab }
        ?: if (activeTab == PrimaryNavTab.HOME) PrimaryNavTab.LIBRARY else PrimaryNavTab.HOME

@Composable
internal fun primaryNavShape() = if (liquidSurfaceActive()) CircleShape else RoundedCornerShape(14.dp)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun StitchPrimaryNavBar(
    activeTab: PrimaryNavTab,
    onSelectTab: (PrimaryNavTab) -> Unit,
    onOpenNowPlaying: () -> Unit = {},
    previousTab: PrimaryNavTab? = null,
    hideStatusBar: Boolean = false,
    batteryBarEnabled: Boolean = false,
    collapseFraction: Float = 0f,
    collapsedMiniplayerVisible: Boolean = false,
    miniplayerTrack: LibraryTrack? = null,
    isPlaying: Boolean = false,
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    onSeekTo: (Long) -> Unit = {},
    onSkipNext: () -> Unit = {},
    onSkipPrevious: () -> Unit = {},
    onShufflePlay: () -> Unit = {},
    onTogglePlayPause: () -> Unit = {},
    modifier: Modifier = Modifier,
    collapseProgress: State<Float>? = null,
) {
    if (LocalAppUiShell.current == AppUiShell.PIXEL) {
        PixelTaskbar(activeTab, onSelectTab, modifier, batteryBarEnabled, hideStatusBar)
        return
    }
    if (LocalAppUiShell.current == AppUiShell.OBBY) {
        ObbyFloatingIconNavBar(
            activeTab = activeTab,
            onSelectTab = onSelectTab,
            modifier = modifier,
            batteryBarEnabled = batteryBarEnabled,
            hideStatusBar = hideStatusBar,
        )
        return
    }
    val motion = LocalDazzitMotion.current
    val haptic = LocalHapticFeedback.current
    val adaptive = LocalDazzitAdaptive.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val (batteryState, showBatteryBar) = rememberNavBatteryState(batteryBarEnabled, hideStatusBar)
    val effectiveCollapse = if (collapsedMiniplayerVisible) {
        (collapseProgress?.value ?: collapseFraction).coerceIn(0f, 1f)
    } else 0f
    val disablePlayerTrigger = collapsedMiniplayerVisible && effectiveCollapse > 0.25f
    val collapsedLeftTab = remember(activeTab, previousTab) {
        resolveCollapsedLeftNavTab(activeTab, previousTab)
    }

    val draw = openDazzDraw()
    val navShape = primaryNavShape()
    val pillState = rememberNavPill(activeTab.ordinal)
    app.dazzit.player.ui.hig.NavigationGlass(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (adaptive.isShortWindow) 0.dp else if (adaptive.isTinyScreen) 2.dp else 4.dp),
        shape = navShape,
        coverTinted = true,
    ) {
        val pillTint = app.dazzit.player.ui.hig.LocalCoverTint.current?.pill
        if (showBatteryBar && effectiveCollapse <= 0.01f) {
            NavBatteryFadeLight(
                percent = batteryState.percent,
                modifier = Modifier
                    .matchParentSize()
                    .testTag("nav_battery_indicator"),
            )
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = adaptive.navBarMinHeight),
        ) {
            val totalWidth = maxWidth
            val tabCount = PrimaryNavTab.entries.size
            val tabFullWidth = totalWidth / tabCount.toFloat()
            val leftCollapsedWidth = adaptive.navBarMinHeight.coerceAtLeast(48.dp)
            val leftAnchorTabWidth = lerp(tabFullWidth, leftCollapsedWidth, effectiveCollapse)
            val collapsingOtherTabWidth = lerp(tabFullWidth, 0.dp, effectiveCollapse)
            val inlineMiniWidth = (totalWidth - leftCollapsedWidth).coerceAtLeast(0.dp)
            val handoff = app.dazzit.player.ui.dockHandoff(effectiveCollapse)

            val indicatorAlpha = (1f - effectiveCollapse * 2.5f).coerceIn(0f, 1f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .defaultMinSize(minHeight = adaptive.navBarMinHeight)
                    .height(IntrinsicSize.Min)
                    .navPill(pillState, navSelectionColor(indicatorAlpha), tint = pillTint) { row ->
                        primaryNavTrack(row.width / tabCount, adaptive.navBarMinHeight)
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryNavTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    val isCollapsedAnchor = tab == collapsedLeftTab
                    val slotWidth = if (!collapsedMiniplayerVisible) {
                        tabFullWidth
                    } else if (isCollapsedAnchor) {
                        leftAnchorTabWidth
                    } else {
                        collapsingOtherTabWidth
                    }
                    if (slotWidth > 1.dp) {
                        val morphProgress = animateFloatAsState(
                            targetValue = if (selected && !disablePlayerTrigger) 1f else 0f,
                            animationSpec = motion.springSpec(0.96f, 420f),
                            label = "navMorph_${tab.name}",
                        )
                        val targetTint = when {
                            disablePlayerTrigger && isCollapsedAnchor -> MaterialTheme.colorScheme.onSurface
                            selected -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val tint by animateColorAsState(
                            targetValue = targetTint,
                            animationSpec = motion.springSpec(0.90f, 520f),
                            label = "navTint_${tab.name}",
                        )
                        // Only the tabs yielding space to the compact player transform.
                        val collapseLayer = if (!isCollapsedAnchor && effectiveCollapse > 0f) {
                            Modifier.graphicsLayer {
                                alpha = (1f - effectiveCollapse * 2.1f).coerceIn(0f, 1f)
                                scaleX = (1f - effectiveCollapse * 0.25f).coerceIn(0.6f, 1f)
                                scaleY = scaleX
                            }
                        } else Modifier
                        val clickableEnabled = when {
                            disablePlayerTrigger -> isCollapsedAnchor
                            else -> true
                        }
                        val interactionSource = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .width(slotWidth)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(8.dp))
                                .then(collapseLayer)
                                .then(if (clickableEnabled) Modifier.applePressScale(0.97f) else Modifier)
                                .navTab(
                                    selected = selected,
                                    enabled = clickableEnabled,
                                    interactionSource = interactionSource,
                                    hold = draw.takeIf { selected || disablePlayerTrigger },
                                    onClick = {
                                        if (disablePlayerTrigger && isCollapsedAnchor) {
                                            onSelectTab(collapsedLeftTab)
                                        } else if (selected) {
                                            onOpenNowPlaying()
                                        } else {
                                            onSelectTab(tab)
                                        }
                                    },
                                )
                                .semantics {
                                    contentDescription = when {
                                        disablePlayerTrigger && isCollapsedAnchor -> "Back to ${tab.label}"
                                        selected && !disablePlayerTrigger -> "Open Player"
                                        else -> tab.label
                                    }
                                }
                                .padding(vertical = if (adaptive.isShortWindow) 2.dp else if (adaptive.isTinyScreen) 4.dp else 8.dp)
                                .testTag("nav_tab_${tab.name.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            StitchPrimaryNavIcon(
                                tab = tab,
                                tint = tint,
                                strokeWidthDp = if (selected || (disablePlayerTrigger && isCollapsedAnchor)) 1.85f else 1.6f,
                                morphToPlayer = morphProgress.value,
                                modifier = Modifier
                                    .higIconMorph(selected && !disablePlayerTrigger, 1.06f, interactionSource)
                                    .glassIconShadow(),
                            )
                        }
                    }
                }

            }
            // Measure at the final width throughout. Squeezing the player through
            // a growing sliver made its artwork and text jump between layouts.
            Box(Modifier.align(Alignment.CenterEnd)) {
                if (handoff > 0f && inlineMiniWidth > 8.dp) {
                    val canShareCollapsed = effectiveCollapse >= 0.5f &&
                        sharedCtx != null &&
                        sharedCtx.activeSourceTab == activeTab
                    val inlineMod = Modifier
                        .width(inlineMiniWidth)
                        .height(adaptive.navBarMinHeight)
                        .padding(start = 4.dp)
                        .graphicsLayer {
                            alpha = handoff
                            translationY = -size.height * 0.46f * (1f - handoff)
                            scaleX = 0.94f + 0.06f * handoff
                            scaleY = scaleX
                        }
                    if (canShareCollapsed) {
                        AnimatedVisibility(
                            visible = !sharedCtx.isExpanded,
                            enter = fadeIn(motion.smoothSpringSpec()),
                            exit = fadeOut(motion.smoothSpringSpec()),
                        ) {
                            StitchCompactNavMiniplayer(
                                track = miniplayerTrack,
                                isPlaying = isPlaying,
                                positionMs = positionMs,
                                durationMs = durationMs,
                                onOpenNowPlaying = onOpenNowPlaying,
                                onSeekTo = onSeekTo,
                                onSkipNext = onSkipNext,
                                onSkipPrevious = onSkipPrevious,
                                onShufflePlay = onShufflePlay,
                                onTogglePlayPause = onTogglePlayPause,
                                animatedVisibilityScope = this,
                                modifier = inlineMod,
                            )
                        }
                    } else {
                        StitchCompactNavMiniplayer(
                            track = miniplayerTrack,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            onOpenNowPlaying = onOpenNowPlaying,
                            onSeekTo = onSeekTo,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            onShufflePlay = onShufflePlay,
                            onTogglePlayPause = onTogglePlayPause,
                            animatedVisibilityScope = null,
                            modifier = inlineMod,
                        )
                    }
                }
            }
        }

    }
}

/**
 * Side Navigation Rail used on Expanded tablets (Redmi Pad Pro / Legion Y70) and wide landscape viewports.
 */
@Composable
fun StitchPrimaryNavRail(
    activeTab: PrimaryNavTab,
    onSelectTab: (PrimaryNavTab) -> Unit,
    onOpenNowPlaying: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val landscape = LocalDazzitAdaptive.current.isLandscape
    val draw = openDazzDraw()
    val pillState = rememberNavPill(activeTab.ordinal)
    // Measured from the first tab, so the pill fits the labels at any text size.
    var tabTop by remember { mutableFloatStateOf(0f) }
    var tabHeight by remember { mutableFloatStateOf(0f) }
    val tabGap = if (landscape) HigSpacing.half else 12.dp
    val railShape = if (landscape) CircleShape else RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
    Box(
        modifier = modifier
            .fillMaxHeight()
            .statusBarsPadding()
            .navigationBarsPadding()
            .then(if (landscape) Modifier.padding(HigSpacing.x1) else Modifier),
        contentAlignment = if (landscape) Alignment.BottomStart else Alignment.CenterStart,
    ) {
    NavigationGlass(
        modifier = if (landscape) Modifier.width(HigSpacing.x6 + HigSpacing.x1)
            else Modifier.width(76.dp).fillMaxHeight(),
        shape = railShape,
        hazeState = LocalRailBackdrop.current,
        contentAlignment = Alignment.Center,
        coverTinted = true,
    ) {
    val pillTint = app.dazzit.player.ui.hig.LocalCoverTint.current?.pill
    Column(
        modifier = Modifier.selectableGroup().padding(if (landscape) HigSpacing.half else HigSpacing.x1)
            .navPill(pillState, navSelectionColor(), corner = if (landscape) null else 14.dp, vertical = true, tint = pillTint) { bar ->
                NavTrack(tabHeight + tabGap.toPx(), bar.width, tabHeight, tabTop)
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(tabGap, Alignment.CenterVertically),
    ) {
        PrimaryNavTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val morphProgress = animateFloatAsState(
                targetValue = if (selected) 1f else 0f,
                animationSpec = motion.springSpec(0.96f, 420f),
                label = "navMorph_${tab.name}",
            )
            val tint by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = motion.springSpec(0.90f, 520f),
                label = "railTint_${tab.name}",
            )
            val interactionSource = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = if (landscape) HigSpacing.x6 else 56.dp)
                    .then(if (tab.ordinal != 0) Modifier else Modifier.onPlaced {
                        tabTop = it.positionInParent().y
                        tabHeight = it.size.height.toFloat()
                    })
                    .clip(if (landscape) CircleShape else RoundedCornerShape(14.dp))
                    .applePressScale(0.97f)
                    .navTab(
                        selected = selected,
                        interactionSource = interactionSource,
                        hold = draw.takeIf { selected },
                        onClick = { if (selected) onOpenNowPlaying() else onSelectTab(tab) },
                    )
                    .semantics {
                        contentDescription = if (selected) "Open Player" else tab.label
                    }
                    .padding(vertical = 8.dp, horizontal = 4.dp)
                    .testTag("nav_rail_${tab.name.lowercase()}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half, Alignment.CenterVertically),
            ) {
                StitchPrimaryNavIcon(
                    tab = tab,
                    tint = tint,
                    strokeWidthDp = if (selected) 1.85f else 1.6f,
                    morphToPlayer = morphProgress.value,
                    modifier = Modifier
                        .higIconMorph(selected, 1.08f, interactionSource)
                        .glassIconShadow(),
                )
                if (!landscape) Text(
                    text = if (selected && morphProgress.value > 0.55f) "Player" else tab.label,
                    style = MonoSmStyle.copy(shadow = GlassTextShadow),
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    }
    }
}

/** Holding the Player tab pulls a song from the library. */
@Composable
internal fun openDazzDraw(source: DrawSource = DrawSource.Tab): DrawTrigger? {
    val unlock = app.dazzit.player.ui.hig.LocalUnlockFirst.current
    if (unlock != null) return remember(unlock, source) { DrawTrigger(null, source, unlock) }
    val draw = LocalDazzDraw.current ?: return null
    return remember(draw, source) { DrawTrigger(draw, source) }
}

internal class DrawTrigger(
    private val draw: DazzDraw?,
    private val source: DrawSource,
    private val unlock: (() -> Unit)? = null,
) : () -> Unit {
    var center = Offset.Zero
        set(value) {
            field = value
            if (draw?.open == true && draw.source == source) draw.origin = value
        }

    override fun invoke() {
        if (unlock != null) unlock() else draw?.show(center, source)
    }
}

internal fun Modifier.drawOrigin(hold: DrawTrigger?): Modifier =
    if (hold == null) this else onGloballyPositioned { hold.center = it.boundsInWindow().center }

/** One tab of any navigation bar. [hold] also answers a long press of a wheel player's centre button. */
internal fun Modifier.navTab(
    selected: Boolean,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource?,
    indication: Indication? = null,
    hold: DrawTrigger?,
    onClick: () -> Unit,
): Modifier = drawOrigin(hold.takeIf { enabled }).semantics { this.selected = selected }.combinedClickable(
    interactionSource = interactionSource,
    indication = indication,
    enabled = enabled,
    role = Role.Tab,
    onLongClickLabel = "Dazz Draw".takeIf { hold != null },
    onLongClick = hold,
    onClick = onClick,
)

@Composable
fun StitchPrimaryNavIcon(
    tab: PrimaryNavTab,
    tint: Color,
    strokeWidthDp: Float = 1.6f,
    morphToPlayer: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val morph = morphToPlayer.coerceIn(0f, 1f)
    Canvas(modifier = modifier.size(28.dp)) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val stroke = Stroke(
            width = strokeWidthDp.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val baseAlpha = (1f - morph * 1.38f).coerceIn(0f, 1f)
        if (baseAlpha > 0.005f) {
            val baseColor = tint.copy(alpha = tint.alpha * baseAlpha)
            val baseScale = 1f - 0.20f * morph
            val baseRotate = -10f * morph
            withTransform({
                scale(baseScale, baseScale, pivot = Offset(size.width * 0.5f, size.height * 0.5f))
                rotate(baseRotate, pivot = Offset(size.width * 0.5f, size.height * 0.5f))
            }) {
                when (tab) {
                    PrimaryNavTab.HOME -> {
                        val roof = Path().apply {
                            moveTo(3f * sx, 10.5f * sy)
                            lineTo(12f * sx, 3f * sy)
                            lineTo(21f * sx, 10.5f * sy)
                        }
                        val body = Path().apply {
                            moveTo(5.5f * sx, 8.5f * sy)
                            lineTo(5.5f * sx, 20f * sy)
                            lineTo(18.5f * sx, 20f * sy)
                            lineTo(18.5f * sx, 8.5f * sy)
                        }
                        val door = Path().apply {
                            moveTo(10f * sx, 20f * sy)
                            lineTo(10f * sx, 14.5f * sy)
                            lineTo(14f * sx, 14.5f * sy)
                            lineTo(14f * sx, 20f * sy)
                        }
                        drawPath(roof, baseColor, style = stroke)
                        drawPath(body, baseColor, style = stroke)
                        drawPath(door, baseColor, style = stroke)
                    }

                    PrimaryNavTab.LIBRARY -> {
                        val stem = Path().apply {
                            moveTo(9f * sx, 18f * sy)
                            lineTo(9f * sx, 5f * sy)
                            lineTo(20f * sx, 3f * sy)
                            lineTo(20f * sx, 16f * sy)
                        }
                        drawPath(stem, baseColor, style = stroke)
                        drawCircle(
                            color = baseColor,
                            radius = 2.5f * sx,
                            center = Offset(6.5f * sx, 18f * sy),
                            style = stroke,
                        )
                        drawCircle(
                            color = baseColor,
                            radius = 2.5f * sx,
                            center = Offset(17.5f * sx, 16f * sy),
                            style = stroke,
                        )
                    }

                    PrimaryNavTab.SETTINGS -> {
                        val cx = 12f * sx
                        val cy = 12f * sy
                        drawCircle(
                            color = baseColor,
                            radius = 3.1f * sx,
                            center = Offset(cx, cy),
                            style = stroke,
                        )
                        val gear = Path()
                        val teeth = 8
                        val outerR = 8.8f * sx
                        val innerR = 6.3f * sx
                        val totalSteps = teeth * 4
                        for (step in 0..totalSteps) {
                            val angle = (step.toDouble() / totalSteps.toDouble()) * 2.0 * Math.PI - Math.PI / 2.0
                            val mod = step % 4
                            val r = if (mod == 0 || mod == 1) outerR else innerR
                            val px = cx + (r * kotlin.math.cos(angle)).toFloat()
                            val py = cy + (r * kotlin.math.sin(angle)).toFloat()
                            if (step == 0) gear.moveTo(px, py) else gear.lineTo(px, py)
                        }
                        gear.close()
                        drawPath(gear, baseColor, style = stroke)
                    }
                }
            }
        }

        val playerAlpha = ((morph - 0.14f) / 0.86f).coerceIn(0f, 1f)
        if (playerAlpha > 0.005f) {
            val playerColor = tint.copy(alpha = tint.alpha * playerAlpha)
            val playerScale = 0.78f + 0.22f * playerAlpha
            val frameRadius = (5.2f + (1f - playerAlpha) * 2.0f) * sx
            withTransform({
                scale(playerScale, playerScale, pivot = Offset(size.width * 0.5f, size.height * 0.5f))
                rotate((1f - playerAlpha) * 12f, pivot = Offset(size.width * 0.5f, size.height * 0.5f))
            }) {
                drawRoundRect(
                    color = playerColor,
                    topLeft = Offset(3.5f * sx, 3.5f * sy),
                    size = Size(17f * sx, 17f * sy),
                    cornerRadius = CornerRadius(frameRadius, frameRadius),
                    style = stroke,
                )
                val playTriangle = Path().apply {
                    moveTo(9.8f * sx, 8.2f * sy)
                    lineTo(16.2f * sx, 12.0f * sy)
                    lineTo(9.8f * sx, 15.8f * sy)
                    close()
                }
                drawPath(playTriangle, color = playerColor.copy(alpha = playerColor.alpha * 0.22f))
                drawPath(playTriangle, color = playerColor, style = stroke)
            }
        }
    }
}
