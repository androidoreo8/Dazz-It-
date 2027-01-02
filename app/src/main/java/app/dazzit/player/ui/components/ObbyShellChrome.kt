package app.dazzit.player.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import app.dazzit.player.dap.dapButton
import app.dazzit.player.dap.dapFocusBoundary
import app.dazzit.player.dap.dapScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.hig.GlassRim
import app.dazzit.player.ui.hig.liquidSurfaceActive
import app.dazzit.player.ui.hig.PopupGlass
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigMaterial
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.LiquidGlassStyle
import app.dazzit.player.ui.hig.LocalLiquidGlassEnabled
import app.dazzit.player.ui.hig.LocalSurfaceFinish
import app.dazzit.player.ui.hig.higLiquidGlass
import app.dazzit.player.ui.hig.higMaterial
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higIconMorph
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.isShortScreenHeight
import kotlinx.coroutines.launch

/**
 * Clean-room "Obby" full-app shell preferences helper.
 * Tracks first-launch shell selection ("Daxx" vs "Obby") so the prompt only appears once.
 */
object ObbyShellPrefs {
    private const val PREFS_NAME = "dazzit_shell_prefs"
    private const val KEY_FIRST_LAUNCH_PICKED = "first_launch_shell_picked"

    fun hasPickedOnFirstLaunch(context: android.content.Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_FIRST_LAUNCH_PICKED, false)

    fun markFirstLaunchPicked(context: android.content.Context) {
        context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FIRST_LAUNCH_PICKED, true)
            .apply()
    }
}

/**
 * Icon-only floating frosted-glass capsule bottom navigation bar for the "Obby" shell.
 * Keeps every underlying route, ViewModel, and deck/library renderer untouched.
 */
@Composable
fun ObbyFloatingIconNavBar(
    activeTab: PrimaryNavTab,
    onSelectTab: (PrimaryNavTab) -> Unit,
    onOpenSearch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    batteryBarEnabled: Boolean = false,
    hideStatusBar: Boolean = false,
) {
    val haptic = LocalHapticFeedback.current
    val draw = openDazzDraw()
    val motion = LocalDazzitMotion.current
    val pillShape = CircleShape
    val (batteryState, showBatteryBar) = rememberNavBatteryState(batteryBarEnabled, hideStatusBar)

    val selectTab by rememberUpdatedState(onSelectTab)
    val openSearch by rememberUpdatedState(onOpenSearch)
    val hasSearch = onOpenSearch != null
    val items: List<Triple<String, ImageVector, () -> Unit>> = remember(hasSearch) {
        buildList {
            add(Triple("Home", Icons.Outlined.Home) { selectTab(PrimaryNavTab.HOME) })
            add(Triple("Library", Icons.Outlined.LibraryMusic) { selectTab(PrimaryNavTab.LIBRARY) })
            if (hasSearch) {
                add(Triple("Search", Icons.Outlined.Search) { openSearch?.invoke() })
            }
            add(Triple("Settings", Icons.Outlined.Settings) { selectTab(PrimaryNavTab.SETTINGS) })
        }
    }

    val selectedIndex = remember(items, activeTab) {
        items.indexOfFirst { (label, _, _) ->
            when (label) {
                "Home" -> activeTab == PrimaryNavTab.HOME
                "Library" -> activeTab == PrimaryNavTab.LIBRARY
                "Settings" -> activeTab == PrimaryNavTab.SETTINGS
                else -> false
            }
        }.coerceAtLeast(0)
    }

    val pill = rememberNavPill(selectedIndex)
    val adaptive = app.dazzit.player.ui.theme.LocalDazzitAdaptive.current
    val liquid = liquidSurfaceActive()
    val innerHPad = if (liquid) 4.dp else if (adaptive.isTinyScreen) 6.dp else 10.dp
    val innerVPad = if (adaptive.isShortWindow) 0.dp else if (adaptive.isTinyScreen) 2.dp else 4.dp

    val deepPerf = LocalDeepPerformanceMode.current
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = adaptive.navBarMinHeight),
        contentAlignment = Alignment.Center,
    ) {
        val count = items.size.coerceAtLeast(1)
        val availableForRow = (maxWidth - innerHPad * 2).coerceAtLeast(0.dp)
        val preferredSpacing = if (adaptive.isTinyScreen) 4.dp else 10.dp
        val itemSpacingDp = if (liquid) 0.dp else if (count > 1 && availableForRow < 56.dp * count + preferredSpacing * (count - 1)) 2.dp else preferredSpacing
        val rawItemWidth = ((availableForRow - itemSpacingDp * (count - 1)) / count).coerceAtLeast(HigSpacing.minTouch)
        val itemWidthDp = if (liquid) rawItemWidth else rawItemWidth.coerceAtMost(56.dp)
        val stepDp = itemWidthDp + itemSpacingDp
        app.dazzit.player.ui.hig.NavigationGlass(
            modifier = Modifier.testTag("obby_floating_nav_bar"),
            shape = pillShape,
            coverTinted = true,
        ) {
            if (showBatteryBar) {
                NavBatteryFadeLight(
                    percent = batteryState.percent,
                    modifier = Modifier
                        .matchParentSize()
                        .testTag("nav_battery_indicator"),
                )
            }
            val hasSharedPill = LocalNavPill.current != null
            val pillTint = app.dazzit.player.ui.hig.LocalCoverTint.current?.pill
            val tabSlotIndices = remember(items) {
                listOf("Home", "Library", "Settings").mapNotNull { name ->
                    items.indexOfFirst { it.first == name }.takeIf { it >= 0 }
                }
            }
            Row(
                modifier = Modifier.selectableGroup().padding(horizontal = innerHPad, vertical = innerVPad).navPill(
                    pill,
                    navSelectionColor(),
                    slotMap = { pos -> if (hasSharedPill) mapNavPillSlot(pos, tabSlotIndices) else pos },
                    tint = pillTint,
                ) {
                    // Same pill height/inset as the Daxx primary bar and the aligned subpage strips, centred on each item.
                    centeredNavPillTrack(stepDp.toPx(), itemWidthDp.toPx(), adaptive.navBarMinHeight)
                },
                horizontalArrangement = Arrangement.spacedBy(itemSpacingDp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, (label, icon, action) ->
                    val isSelected = index == selectedIndex
                    val targetTint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    val tint = if (motion.enabled && !deepPerf) {
                        animateColorAsState(
                            targetValue = targetTint,
                            animationSpec = motion.springSpec(0.9f, 520f),
                            label = "obbyNavTint_$label",
                        ).value
                    } else targetTint
                    val interactionSource = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .size(width = itemWidthDp, height = HigSpacing.minTouch)
                            .drawOrigin(draw.takeIf { isSelected })
                            .clip(CircleShape)
                            .semantics {
                                contentDescription = label
                                selected = isSelected
                            }
                            .higPressable(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    action()
                                },
                                role = Role.Tab,
                                pressedScale = 0.97f,
                                interactionSource = interactionSource,
                                onLongClickLabel = "Dazz Draw",
                                onLongClick = draw.takeIf { isSelected },
                            )
                            .testTag("obby_nav_${label.lowercase()}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier
                                .size(22.dp)
                                .higIconMorph(isSelected, 1.08f, interactionSource)
                                .glassIconShadow(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * First-launch shell picker letting users choose between "Daxx" (XrossMediaBar)
 * and "Obby" (obsidian frosted glass + auto-switching Player UI to Dazzle on first startup).
 */
@Composable
fun FirstLaunchShellPickerDialog(
    currentShell: AppUiShell,
    onConfirm: (selectedShell: AppUiShell) -> Unit,
) {
    val colors = rememberHigColors()
    val motion = LocalDazzitMotion.current
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet) }
    val cardShape = remember { ContinuousRoundedShape(HigRadius.group) }
    val scale = remember { Animatable(if (motion.enabled) 0.93f else 1f) }
    val alpha = remember { Animatable(if (motion.enabled) 0f else 1f) }
    val springSpec = higSnappySpring<Float>()

    LaunchedEffect(Unit) {
        if (motion.enabled) {
            launch { scale.animateTo(1f, springSpec) }
            launch { alpha.animateTo(1f, springSpec) }
        } else {
            scale.snapTo(1f)
            alpha.snapTo(1f)
        }
    }

    val choices = listOf(
        Triple(
            AppUiShell.XROSS_MEDIA_BAR,
            "Daxx",
            "Classic horizontal silk-wave shell with your current deck.",
        ),
        Triple(
            AppUiShell.OBBY,
            "Obby",
            "Minimal obsidian glass, icon-only capsule nav, pairs with Dazzle.",
        ),
        Triple(AppUiShell.PIXEL, AppUiShell.PIXEL.title, AppUiShell.PIXEL.subtitle),
    )
    val selected = remember { androidx.compose.runtime.mutableStateOf(currentShell) }

    Dialog(
        onDismissRequest = { onConfirm(selected.value) },
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        app.dazzit.player.dap.BindDapWindow({ onConfirm(selected.value) })
        val scroll = rememberScrollState()
        val configHeightDp = LocalConfiguration.current.screenHeightDp.dp
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val compact = isShortScreenHeight(minOf(configHeightDp, maxHeight))
            val hPad = if (compact) 14.dp else 20.dp
            val vPad = if (compact) 12.dp else 20.dp
            val gap = if (compact) 8.dp else 12.dp
            PopupGlass(
                shape = shape,
                modifier = Modifier
                    .fillMaxWidth()
                    .dapFocusBoundary()
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                        this.alpha = alpha.value
                        this.shape = shape
                        clip = false
                    },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad, vertical = vPad)
                        .testTag("first_launch_shell_picker"),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .dapScroll(scroll)
                            .verticalScroll(scroll),
                        verticalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        Text(
                            text = "Choose your look",
                            style = if (compact) HigType.headline else HigType.title3,
                            color = colors.label,
                        )
                        Text(
                            text = "You can switch anytime in Settings → Appearance.",
                            style = if (compact) HigType.caption1 else HigType.footnote,
                            color = colors.secondaryLabel,
                        )

                        choices.forEach { (shell, title, desc) ->
                            val isPicked = selected.value == shell
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(cardShape)
                                    .background(
                                        if (isPicked) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        else colors.secondaryGroupedBackground,
                                    )
                                    .border(
                                        width = higHairline(),
                                        color = if (isPicked) MaterialTheme.colorScheme.primary else colors.separator,
                                        shape = cardShape,
                                    )
                                    .higPressable(onClick = { selected.value = shell }, pressedScale = 0.985f)
                                    .padding(
                                        horizontal = if (compact) 12.dp else 14.dp,
                                        vertical = if (compact) 8.dp else 12.dp,
                                    )
                                    .testTag("first_launch_shell_${shell.name.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 2.dp),
                                ) {
                                    Text(
                                        text = title,
                                        style = if (compact) HigType.subheadline else HigType.headline,
                                        color = colors.label,
                                    )
                                    Text(
                                        text = desc,
                                        style = HigType.caption1,
                                        color = colors.secondaryLabel,
                                        maxLines = if (compact) 2 else Int.MAX_VALUE,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                HigCheckmark(visible = isPicked, color = MaterialTheme.colorScheme.primary, size = 18.dp)
                            }
                        }
                    }

                    HigButton(
                        text = "Continue with ${selected.value.title}",
                        onClick = { onConfirm(selected.value) },
                        style = HigButtonStyle.Filled,
                        size = if (compact) HigButtonSize.Medium else HigButtonSize.Large,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (compact) 0.dp else 4.dp)
                            .defaultMinSize(minHeight = if (compact) HigSpacing.minTouch else 48.dp),
                    )
                }
            }
        }
    }
}

/**
 * Floating frosted-glass miniplayer pill for the "Obby" shell.
 * Pairs above [ObbyFloatingIconNavBar] with artwork, title/artist, thin live progress edge,
 * VelocityTracker swipe-to-skip / flick-up-to-dismiss, and tap-to-open player.
 */
@Composable
fun ObbyFloatingMiniplayer(
    track: app.dazzit.player.ui.LibraryTrack?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onOpenNowPlaying: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onDismissMiniplayer: () -> Unit,
    modifier: Modifier = Modifier,
    bufferedMs: Long = 0L,
    coverUrl: String = "",
    isUnavailable: Boolean = false,
    minHeight: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val colors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    val adaptive = app.dazzit.player.ui.theme.LocalDazzitAdaptive.current
    val mpCtx = androidx.compose.ui.platform.LocalContext.current
    remember(mpCtx) { app.dazzit.player.core.CustomPlayerBarsPrefs.ensureLoaded(mpCtx) }
    val mpCfg by app.dazzit.player.core.CustomPlayerBarsPrefs.miniplayer.collectAsState()
    val isClassicBar = mpCfg.style == app.dazzit.player.core.MiniplayerBarStyle.CLASSIC_BAR
    val isArtFocus = mpCfg.style == app.dazzit.player.core.MiniplayerBarStyle.ARTWORK_FOCUS
    val pillShape = CircleShape
    val deepPerf = LocalDeepPerformanceMode.current
    val allowFling = LocalDazzitMotion.current.enabled && !deepPerf
    val weakChip = remember(mpCtx) { app.dazzit.player.core.LowEndChipsetProfile.detect(mpCtx).disableHeavyBlur }
    val glassEnabled = LocalLiquidGlassEnabled.current
    val glassTransparency = app.dazzit.player.ui.hig.LocalGlassTransparency.current.coerceIn(0.2f, 1.0f)
    val finish = LocalSurfaceFinish.current
    val isSolid = deepPerf || weakChip || !glassEnabled ||
        finish == app.dazzit.player.data.SurfaceFinish.TONAL ||
        finish == app.dazzit.player.data.SurfaceFinish.MATTE
    val barBgOverride: Color? = when (mpCfg.theme) {
        app.dazzit.player.core.PlayerBarTheme.OLED_MINIMAL -> colors.groupedBackground
        app.dazzit.player.core.PlayerBarTheme.OBBY_DAZZLE ->
            MaterialTheme.colorScheme.surfaceContainerLow.let {
                if (isSolid) it else it.copy(alpha = app.dazzit.player.ui.hig.scaleGlassAlpha(0.68f, glassTransparency))
            }
        app.dazzit.player.core.PlayerBarTheme.ARTWORK_TINT ->
            MaterialTheme.colorScheme.primaryContainer.let {
                if (isSolid) it else it.copy(alpha = app.dazzit.player.ui.hig.scaleGlassAlpha(0.62f, glassTransparency))
            }
        app.dazzit.player.core.PlayerBarTheme.FROSTED_GLASS ->
            if (isSolid) colors.secondaryGroupedBackground
            else colors.secondaryGroupedBackground.copy(alpha = app.dazzit.player.ui.hig.scaleGlassAlpha(0.56f, glassTransparency))
        app.dazzit.player.core.PlayerBarTheme.MATCH_SHELL -> null
    }
    val primary = MaterialTheme.colorScheme.primary
    val effectiveBarBg = (barBgOverride ?: MaterialTheme.colorScheme.surface).compositeOver(MaterialTheme.colorScheme.surface)
    val playCircleBg = transportPlayButtonColor(primary, colors.isDark)
    val playCircleComposite = playCircleBg.compositeOver(effectiveBarBg)
    val playIconTint = remember(primary, playCircleComposite) {
        resolveTransportPlayTint(primary, playCircleComposite)
    }
    val barHeight = if (isArtFocus) maxOf(adaptive.miniplayerMinHeight, 68.dp) else adaptive.miniplayerMinHeight
    val artworkSize = if (adaptive.isShortWindow) 34.dp else if (adaptive.isLandscape) HigSpacing.x5 else if (isArtFocus) 50.dp else 44.dp
    val rowVPad = if (adaptive.isShortWindow) 0.dp else 8.dp
    val resolvedPillHeight = if (adaptive.isShortWindow) {
        maxOf(adaptive.miniplayerMinHeight, minHeight)
    } else {
        maxOf(
            barHeight,
            maxOf(HigSpacing.minTouch, if (mpCfg.showArtwork) artworkSize else HigSpacing.minTouch) + 16.dp,
        )
    }
    val artShape = remember(resolvedPillHeight, artworkSize) {
        RoundedCornerShape(concentricArtworkRadius(resolvedPillHeight, 8.dp, artworkSize))
    }

    val latestOpen by rememberUpdatedState(onOpenNowPlaying)
    val latestNext by rememberUpdatedState(onSkipNext)
    val latestPrev by rememberUpdatedState(onSkipPrevious)
    val latestToggle by rememberUpdatedState(onTogglePlayPause)
    val latestDismiss by rememberUpdatedState(onDismissMiniplayer)

    val safeDuration = if (durationMs > 0L) durationMs else (track?.durationMs ?: 0L)
    val played = rememberPlayedFraction(positionMs, safeDuration)
    val bufferedFraction = if (safeDuration > 0L) (bufferedMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f) else 0f

    Box(
        modifier = modifier.miniplayerFrame(adaptive.isLandscape).fillMaxWidth(),
    ) {
        NavigationGlass(
            shape = pillShape,
            style = LiquidGlassStyle.MiniPlayer,
            coverTinted = true,
            fallback = if (mpCfg.theme == app.dazzit.player.core.PlayerBarTheme.OLED_MINIMAL) {
                Modifier
                    .clip(pillShape)
                    .background(colors.groupedBackground)
                    .border(
                        width = higHairline(),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                        shape = pillShape,
                    )
            } else {
                Modifier.higLiquidGlass(
                    style = LiquidGlassStyle.MiniPlayer,
                    shape = pillShape,
                    tintOverride = barBgOverride,
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = resolvedPillHeight)
                .semantics {
                    onClick(label = "Open player") {
                        latestOpen()
                        true
                    }
                    customActions = listOf(
                        CustomAccessibilityAction("Open player") { latestOpen(); true },
                        CustomAccessibilityAction("Next track") { latestNext(); true },
                        CustomAccessibilityAction("Previous track") { latestPrev(); true },
                        CustomAccessibilityAction("Dismiss mini player") { latestDismiss(); true },
                    )
                }
                .dapButton { latestOpen() }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestOpen() })
                }
                .pointerInput(allowFling) {
                    // Keep deliberate distance-based swipes available even with motion off.
                    val tracker = if (allowFling) VelocityTracker() else null
                    var dx = 0f
                    var dy = 0f
                    val slopPx = 10.dp.toPx()
                    val dismissDistPx = 28.dp.toPx()
                    val swipeDistPx = 24.dp.toPx()
                    val dismissVelPx = 500.dp.toPx()
                    val swipeVelPx = 400.dp.toPx()
                    detectDragGestures(
                        onDragStart = {
                            tracker?.resetTracking()
                            dx = 0f
                            dy = 0f
                        },
                        onDragCancel = {
                            dx = 0f
                            dy = 0f
                        },
                        onDrag = { change, drag ->
                            change.consume()
                            tracker?.addPosition(change.uptimeMillis, change.position)
                            dx += drag.x
                            dy += drag.y
                        },
                        onDragEnd = {
                            val vel = tracker?.calculateVelocity() ?: androidx.compose.ui.unit.Velocity.Zero
                            when {
                                abs(dy) > slopPx && abs(dy) > abs(dx) && (dy < -dismissDistPx || vel.y < -dismissVelPx) -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestDismiss()
                                }
                                abs(dx) > slopPx && (dx < -swipeDistPx || vel.x < -swipeVelPx) -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestNext()
                                }
                                abs(dx) > slopPx && (dx > swipeDistPx || vel.x > swipeVelPx) -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestPrev()
                                }
                            }
                            dx = 0f
                            dy = 0f
                        },
                    )
                }
                .testTag("obby_floating_miniplayer"),
        ) {
            // Beside four library buttons there is only room for play.
            var width by remember { mutableIntStateOf(0) }
            val tight = width > 0 && width < with(LocalDensity.current) { 128.dp.roundToPx() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { width = it.width }
                    .defaultMinSize(minHeight = resolvedPillHeight)
                    .padding(horizontal = 8.dp, vertical = rowVPad),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (mpCfg.showArtwork && !tight) {
                    StitchTrackArtwork(
                        uri = track?.uri,
                        contentDescription = track?.let { "${it.title} artwork" } ?: "Track artwork",
                        maxDimPx = 128,
                        coverUrl = coverUrl,
                        isUnavailable = isUnavailable,
                        modifier = Modifier
                            .size(artworkSize)
                            .clip(artShape),
                    )
                    Spacer(modifier = Modifier.width(if (adaptive.isLandscape) HigSpacing.half else 12.dp))
                }
                if (!tight) Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(if (adaptive.isShortWindow) 0.dp else 1.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (mpCfg.showOutputDot && !adaptive.isLandscape) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                        Text(
                            text = track?.title ?: "Not Playing",
                            style = (if (isArtFocus) HigType.headline else HigType.subheadline).copy(shadow = GlassTextShadow),
                            color = colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (mpCfg.showArtist) {
                        Text(
                            text = track?.artist ?: "Select a track",
                            style = HigType.caption1.copy(shadow = GlassTextShadow),
                            color = colors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!tight) Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(HigSpacing.minTouch)
                        .clip(CircleShape)
                        .background(playCircleBg)
                        .border(1.dp, GlassRim, CircleShape)
                        .roomTransport()
                        .rateSongOnHold()
                        .higPressable(
                            enabled = !LocalTransportLocked.current,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestToggle()
                            },
                            role = Role.Button,
                            pressedScale = 0.90f,
                        )
                        .testTag("obby_miniplayer_play"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = playIconTint,
                        modifier = Modifier
                            .size(22.dp)
                            .glassIconShadow(),
                    )
                }
            }
            if (mpCfg.showProgressBar) {
                ObbyMiniplayerProgress(played, if (mpCfg.showBufferedSegment) bufferedFraction else 0f)
            }
        }
    }
}

/** Kept apart so a position tick updates this bar and nothing else in the mini player. */
@Composable
private fun BoxScope.ObbyMiniplayerProgress(played: State<Float>, buffered: Float) {
    val progress = played.value
    if (buffered > progress + 0.002f) {
        ObbyProgressFill(buffered, rememberHigColors().label.copy(alpha = 0.28f))
    }
    if (progress > 0.002f) {
        ObbyProgressFill(progress, MaterialTheme.colorScheme.primary.copy(alpha = 0.9f))
    }
}

/** Same spring and whole-pixel width as HigProgressBar, without resizing a clipped child each frame. */
@Composable
private fun BoxScope.ObbyProgressFill(target: Float, color: Color) {
    val animated = animateFloatAsState(target, animationSpec = higSmoothSpring(), label = "obbyProgress")
    Canvas(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.5.dp).clip(CircleShape)) {
        val fraction = animated.value
        if (fraction <= 0.002f) return@Canvas
        val width = (size.width * fraction.coerceAtMost(1f)).roundToInt().toFloat()
        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
        drawRoundRect(
            color = color,
            topLeft = Offset(left, 0f),
            size = Size(width, size.height),
            cornerRadius = CornerRadius(minOf(width, size.height) / 2f),
        )
    }
}
