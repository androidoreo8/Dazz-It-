package app.dazzit.player.ui.hig

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.dazzit.player.widget.widgetGallery
import dev.chrisbanes.haze.rememberHazeState

/**
 * Debug-only interactive gallery for inspecting every Apple HIG primitive and live
 * Haze frosted-glass backdrop blur on-device before migrating non-player screens.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HigGalleryScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = rememberHigColors()
    val hazeState = rememberHazeState()
    var blurEnabled by remember { mutableStateOf(true) }
    val activeHaze = if (blurEnabled) hazeState else null

    val listState = rememberLazyListState()
    val collapseFraction by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (listState.firstVisibleItemScrollOffset / 160f).coerceIn(0f, 1f)
            }
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var sampleToggleA by remember { mutableStateOf(true) }
    var sampleToggleB by remember { mutableStateOf(false) }
    var selectedOption by remember { mutableIntStateOf(0) }
    var menuExpanded by remember { mutableStateOf(false) }
    var menuChecked by remember { mutableStateOf(true) }
    var showSheet by remember { mutableStateOf(false) }

    CompositionLocalProvider(LocalHigHazeState provides activeHaze) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.groupedBackground),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .higBlurSource(hazeState),
                contentPadding = PaddingValues(
                    top = 128.dp,
                    bottom = 40.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x3),
            ) {
                item(key = "segmented") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HigSpacing.x2),
                        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                    ) {
                        HigSegmentedControl(
                            options = listOf("All", "Controls", "Surfaces", "Widgets"),
                            selectedIndex = selectedTab,
                            onSelect = { selectedTab = it },
                        )
                    }
                }

                item(key = "blur_toggle") {
                    HigListSection(
                        header = "Backdrop Blur",
                        footer = "Toggle Haze frosted-glass blur on or off to compare against the translucent tint fallback.",
                    ) {
                        HigToggleRow(
                            title = "Live Haze Blur",
                            subtitle = if (blurEnabled) "Hardware blur active (12–30dp)" else "Fallback tint + hairline",
                            leadingIcon = Icons.Outlined.BlurOn,
                            leadingTint = Color(0xFF0A84FF),
                            checked = blurEnabled,
                            onCheckedChange = { blurEnabled = it },
                            showDivider = false,
                        )
                    }
                }

                if (selectedTab == 0 || selectedTab == 2) {
                    item(key = "materials") {
                        HigMaterialShowcase(
                            hazeState = activeHaze,
                            isDark = colors.isDark,
                        )
                    }
                }

                if (selectedTab == 0 || selectedTab == 1) {
                    item(key = "list_controls") {
                        HigListSection(
                            header = "Switches & Selection",
                            footer = "Tapping the row toggles the control with spring physics and a 33dp press stretch.",
                        ) {
                            HigToggleRow(
                                title = "System Green Toggle",
                                leadingIcon = Icons.Outlined.AutoAwesome,
                                leadingTint = colors.systemGreen,
                                checked = sampleToggleA,
                                onCheckedChange = { sampleToggleA = it },
                            )
                            HigToggleRow(
                                title = "Secondary Toggle",
                                subtitle = "Includes subtitle wrapping",
                                leadingIcon = Icons.Outlined.Tune,
                                leadingTint = Color(0xFFFF9F0A),
                                checked = sampleToggleB,
                                onCheckedChange = { sampleToggleB = it },
                            )
                            listOf("Standard", "Compact", "Expanded").forEachIndexed { idx, label ->
                                HigSelectRow(
                                    title = label,
                                    selected = selectedOption == idx,
                                    onClick = { selectedOption = idx },
                                )
                            }
                            HigNavigationRow(
                                title = "Navigation Row",
                                value = "Detail",
                                leadingIcon = Icons.Outlined.Palette,
                                leadingTint = Color(0xFFBF5AF2),
                                onClick = { showSheet = true },
                                showDivider = false,
                            )
                        }
                    }

                    item(key = "standalone_switches") {
                        HigListSection(header = "Standalone Switches") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(HigSpacing.x2),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                HigSwitch(checked = sampleToggleA, onCheckedChange = { sampleToggleA = it })
                                HigSwitch(
                                    checked = sampleToggleB,
                                    onCheckedChange = { sampleToggleB = it },
                                    onColor = colors.accent,
                                )
                                HigSwitch(checked = true, onCheckedChange = {}, enabled = false)
                                HigSwitch(checked = false, onCheckedChange = {}, enabled = false)
                            }
                        }
                    }

                    item(key = "buttons") {
                        HigListSection(header = "Buttons") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(HigSpacing.x2),
                                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                                ) {
                                    HigButton("Filled", onClick = {}, style = HigButtonStyle.Filled)
                                    HigButton("Tinted", onClick = {}, style = HigButtonStyle.Tinted)
                                    HigButton("Gray", onClick = {}, style = HigButtonStyle.Gray)
                                    HigButton("Plain", onClick = {}, style = HigButtonStyle.Plain)
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                                ) {
                                    HigButton("Small", onClick = {}, size = HigButtonSize.Small, style = HigButtonStyle.Tinted)
                                    HigButton("Medium", onClick = {}, size = HigButtonSize.Medium, style = HigButtonStyle.Filled)
                                    HigButton(
                                        "Delete",
                                        onClick = {},
                                        style = HigButtonStyle.Tinted,
                                        destructive = true,
                                        leadingIcon = Icons.Outlined.DeleteOutline,
                                    )
                                    HigButton("Disabled", onClick = {}, enabled = false)
                                }
                                HigButton(
                                    text = "Large Primary Action",
                                    onClick = { showSheet = true },
                                    style = HigButtonStyle.Filled,
                                    size = HigButtonSize.Large,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    item(key = "menus_sheets") {
                        HigListSection(header = "Menus & Sheets") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(HigSpacing.x2),
                                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box {
                                    HigButton(
                                        text = "Open Popover Menu",
                                        onClick = { menuExpanded = true },
                                        style = HigButtonStyle.Tinted,
                                    )
                                    HigPopoverMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false },
                                    ) {
                                        HigMenuItem(
                                            title = "Favorite",
                                            icon = Icons.Outlined.FavoriteBorder,
                                            checked = menuChecked,
                                            onClick = {
                                                menuChecked = !menuChecked
                                                menuExpanded = false
                                            },
                                        )
                                        HigMenuItem(
                                            title = "Share",
                                            icon = Icons.Outlined.Share,
                                            onClick = { menuExpanded = false },
                                            showDivider = false,
                                        )
                                        HigMenuSectionDivider()
                                        HigMenuItem(
                                            title = "Remove",
                                            icon = Icons.Outlined.DeleteOutline,
                                            destructive = true,
                                            onClick = { menuExpanded = false },
                                            showDivider = false,
                                        )
                                    }
                                }
                                HigButton(
                                    text = "Open Sheet",
                                    onClick = { showSheet = true },
                                    style = HigButtonStyle.Gray,
                                )
                            }
                        }
                    }
                }

                if (selectedTab == 3) widgetGallery()

                if (selectedTab == 0) {
                    item(key = "typography") {
                        HigListSection(header = "Typography (Inter / Dynamic Type)") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(HigSpacing.x2),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("Large Title · 34/41", style = HigType.largeTitle, color = colors.label)
                                Text("Title 1 · 28/34", style = HigType.title1, color = colors.label)
                                Text("Title 2 · 22/28", style = HigType.title2, color = colors.label)
                                Text("Title 3 · 20/25", style = HigType.title3, color = colors.label)
                                Text("Headline · 17/22 SemiBold", style = HigType.headline, color = colors.label)
                                Text("Body · 17/22 Regular", style = HigType.body, color = colors.label)
                                Text("Callout · 16/21", style = HigType.callout, color = colors.secondaryLabel)
                                Text("Subheadline · 15/20", style = HigType.subheadline, color = colors.secondaryLabel)
                                Text("Footnote · 13/18", style = HigType.footnote, color = colors.secondaryLabel)
                                Text("Caption 1 · 12/16", style = HigType.caption1, color = colors.secondaryLabel)
                                Text("Caption 2 · 11/13", style = HigType.caption2, color = colors.secondaryLabel)
                            }
                        }
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(24.dp))
                }
            }

            HigLargeTitleBar(
                title = "HIG Gallery",
                collapseFraction = collapseFraction,
                hazeState = activeHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding(),
                leading = {
                    Row(
                        modifier = Modifier
                            .higPressable(onClick = onBack)
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Back",
                            tint = colors.accent,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = "Settings",
                            style = HigType.body,
                            color = colors.accent,
                        )
                    }
                },
            )
        }

        if (showSheet) {
            HigSheet(onDismissRequest = { showSheet = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = HigSpacing.x3),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                ) {
                    Text(
                        text = "Sample HIG Sheet",
                        style = HigType.title3,
                        color = colors.label,
                        modifier = Modifier.padding(horizontal = HigSpacing.x2),
                    )
                    HigListSection {
                        HigListRow(title = "Regular Material Container")
                        HigListRow(title = "Continuous 16dp Top Corners")
                        HigListRow(
                            title = "36×5dp Capsule Grabber",
                            showDivider = false,
                        )
                    }
                    Box(modifier = Modifier.padding(horizontal = HigSpacing.x2)) {
                        HigButton(
                            text = "Done",
                            onClick = { showSheet = false },
                            size = HigButtonSize.Large,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HigMaterialShowcase(
    hazeState: dev.chrisbanes.haze.HazeState?,
    isDark: Boolean,
) {
    val colors = rememberHigColors()
    val outerShape = remember { ContinuousRoundedShape(HigRadius.sheet) }
    val cardShape = remember { ContinuousRoundedShape(HigRadius.group) }
    // Use a sibling HazeState on the gradient backdrop so cards never blur their own ancestor.
    val backdropHaze = rememberHazeState()
    val activeCardHaze = if (hazeState != null) backdropHaze else null

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HigSpacing.x2)
            .clip(outerShape),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .higBlurSource(backdropHaze)
                .background(
                    brush = Brush.linearGradient(
                        colors = if (isDark) {
                            listOf(Color(0xFF0A84FF), Color(0xFFBF5AF2), Color(0xFFFF375F), Color(0xFFFF9F0A))
                        } else {
                            listOf(Color(0xFF64D2FF), Color(0xFF5E5CE6), Color(0xFFFF6482), Color(0xFFFFD60A))
                        },
                    ),
                    shape = outerShape,
                ),
        )
        Column(
            modifier = Modifier.padding(HigSpacing.x2),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                MaterialCard(HigMaterial.UltraThin, cardShape, activeCardHaze, colors, Modifier.weight(1f))
                MaterialCard(HigMaterial.Thin, cardShape, activeCardHaze, colors, Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                MaterialCard(HigMaterial.Regular, cardShape, activeCardHaze, colors, Modifier.weight(1f))
                MaterialCard(HigMaterial.Thick, cardShape, activeCardHaze, colors, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MaterialCard(
    material: HigMaterial,
    shape: ContinuousRoundedShape,
    hazeState: dev.chrisbanes.haze.HazeState?,
    colors: HigColors,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .higMaterial(material = material, shape = shape, hazeState = hazeState)
            .padding(HigSpacing.x2),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = material.name,
            style = HigType.headline,
            color = colors.label,
        )
        Text(
            text = "blur ${material.blurRadius.value.toInt()}dp",
            style = HigType.caption1,
            color = colors.secondaryLabel,
        )
    }
}
