package app.dazzit.player.ui.screens

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.StitchMiniplayerCard
import app.dazzit.player.ui.components.StitchPrimaryNavBar
import app.dazzit.player.ui.components.buildCategoryItems
import app.dazzit.player.ui.theme.MonoSmStyle

@Composable
fun LibraryScreen(
    uiState: DazzitUiState,
    onOpenNowPlaying: () -> Unit,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onAddFiles: () -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onDismissMiniplayer: () -> Unit = {},
) {
    var selectedCategory by rememberSaveable { mutableStateOf(LibraryCategory.SONGS) }
    var sortDescending by rememberSaveable { mutableStateOf(false) }
    var activeIndex by rememberSaveable { mutableIntStateOf(0) }
    var headerReadout by remember { mutableStateOf<String?>(null) }
    var lastTappedTrackId by remember { mutableStateOf<String?>(null) }
    var lastTappedTimeMs by remember { mutableLongStateOf(0L) }

    val handleTrackTap: (LibraryTrack) -> Unit = { track ->
        val now = SystemClock.elapsedRealtime()
        val alreadyActiveAndPlaying = uiState.activeTrack?.id == track.id && uiState.isPlaying
        val isQuickDoubleTap = lastTappedTrackId == track.id && (now - lastTappedTimeMs) <= 650L
        lastTappedTrackId = track.id
        lastTappedTimeMs = now
        if (alreadyActiveAndPlaying || isQuickDoubleTap) {
            onOpenNowPlaying()
        } else {
            onSelectTrack(track)
        }
    }

    val (headerTitle, items) = remember(uiState.queue, selectedCategory, sortDescending) {
        buildCategoryItems(
            queue = uiState.queue,
            category = selectedCategory,
            sortDescending = sortDescending,
        )
    }

    LaunchedEffect(items.size) {
        if (items.isEmpty()) {
            activeIndex = 0
        } else if (activeIndex !in items.indices) {
            activeIndex = activeIndex.coerceIn(0, items.lastIndex)
        }
    }

    val currentTheme = uiState.settings.libraryTheme

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        if (currentTheme == LibraryTheme.DEFAULT) {
            XmbVerticalGuideArcs(
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top XMB Library Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 14.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("library_header_count"),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val readout = headerReadout
                    if (!readout.isNullOrBlank()) {
                        Text(
                            text = readout,
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            modifier = Modifier.testTag("library_header_readout"),
                        )
                    }
                    IconButton(
                        onClick = onAddFiles,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .testTag("library_add_files_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Open Audio Files",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Main Stage dispatching across Default (with nested Angle/POV variants) & alternate Library UIs
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (items.isEmpty()) {
                    EmptyLibraryStage(onAddFiles = onAddFiles)
                } else {
                    when (currentTheme) {
                        LibraryTheme.DEFAULT -> DefaultLibraryView(
                            style = uiState.settings.defaultLibraryStyle,
                            items = items,
                            activeIndex = activeIndex.coerceIn(0, items.lastIndex),
                            onActiveIndexChange = { activeIndex = it },
                            onPlayTrack = handleTrackTap,
                            onToggleSort = { sortDescending = !sortDescending },
                            onHeaderReadout = { headerReadout = it },
                        )

                        LibraryTheme.CARD_DECK -> CardDeckLibraryStage(
                            items = items,
                            activeIndex = activeIndex.coerceIn(0, items.lastIndex),
                            onActiveIndexChange = { activeIndex = it },
                            onPlayTrack = handleTrackTap,
                            onHeaderReadout = { headerReadout = it },
                        )

                        LibraryTheme.CLUSTER -> ClusterHoneycombStage(
                            items = items,
                            activeIndex = activeIndex.coerceIn(0, items.lastIndex),
                            onActiveIndexChange = { activeIndex = it },
                            onPlayTrack = handleTrackTap,
                            onHeaderReadout = { headerReadout = it },
                        )

                        LibraryTheme.DOOR_FLIP -> DoorFlipLibraryStage(
                            items = items,
                            activeIndex = activeIndex.coerceIn(0, items.lastIndex),
                            onActiveIndexChange = { activeIndex = it },
                            onPlayTrack = handleTrackTap,
                            onHeaderReadout = { headerReadout = it },
                        )

                        LibraryTheme.WALL_3D -> Wall3DLibraryStage(
                            items = items,
                            onPlayTrack = handleTrackTap,
                            onHeaderReadout = { headerReadout = it },
                        )

                        LibraryTheme.JRIVER_DPAD -> JRiverDpadLibraryStage(
                            items = items,
                            activeTrackId = uiState.activeTrack?.id,
                            onPlayTrack = handleTrackTap,
                            onHeaderReadout = { headerReadout = it },
                        )
                    }
                }
            }

            // Lower Stack: Miniplayer -> Category Tabs -> Primary Page Nav
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 20.dp)
                    .padding(top = 6.dp, bottom = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AnimatedVisibility(
                    visible = uiState.isMiniplayerVisible,
                    enter = expandVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                    exit = shrinkVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) +
                        slideOutVertically { -it / 2 } + fadeOut(),
                ) {
                    StitchMiniplayerCard(
                        track = uiState.activeTrack ?: uiState.queue.firstOrNull(),
                        isPlaying = uiState.isPlaying,
                        onOpenNowPlaying = onOpenNowPlaying,
                        onSkipNext = onSkipNext,
                        onSkipPrevious = onSkipPrevious,
                        onShufflePlay = onShufflePlay,
                        onTogglePlayPause = onTogglePlayPause,
                        onDismissMiniplayer = onDismissMiniplayer,
                    )
                }

                LibraryCategoryTabs(
                    selected = selectedCategory,
                    onSelect = { cat ->
                        selectedCategory = cat
                        activeIndex = 0
                    },
                )

                StitchPrimaryNavBar(
                    activeTab = PrimaryNavTab.LIBRARY,
                    onSelectTab = onNavigateTab,
                )
            }
        }
    }
}

@Composable
private fun LibraryCategoryTabs(
    selected: LibraryCategory,
    onSelect: (LibraryCategory) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LibraryCategory.entries.forEach { category ->
                val isSelected = category == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clickable(
                            role = Role.Tab,
                            onClick = { onSelect(category) },
                        )
                        .testTag("library_cat_${category.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = category.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.7f)
                                .height(2.dp)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surface
                                )
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
    }
}

@Composable
private fun XmbVerticalGuideArcs(modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    val secondary = MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val p1 = Path().apply {
            moveTo(w * 0.28f, -h * 0.02f)
            cubicTo(w * 0.63f, h * 0.27f, w * 0.63f, h * 0.72f, w * 0.28f, h * 1.02f)
        }
        val p2 = Path().apply {
            moveTo(w * 0.22f, -h * 0.02f)
            cubicTo(w * 0.56f, h * 0.27f, w * 0.56f, h * 0.72f, w * 0.22f, h * 1.02f)
        }
        drawPath(p1, primary, style = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round))
        drawPath(p2, secondary, style = Stroke(width = 0.75.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun EmptyLibraryStage(onAddFiles: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Album,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "No matching tracks",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Open FLAC, WAV, ALAC, or MP3 files from device storage.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onAddFiles)
                .testTag("empty_library_add_button"),
            color = MaterialTheme.colorScheme.primary,
        ) {
            Text(
                text = "Open Audio Files",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}
