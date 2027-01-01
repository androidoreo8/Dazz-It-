package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.dap.dapScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.HigSheet
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.derivedStateOf
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.SubpageSwipePillBar
import dev.chrisbanes.haze.HazeState
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import app.dazzit.player.dap.usingDapKeys
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MonoSmStyle

/** Reads the scroll position on its own, so scrolling moves the rail without rebuilding the view beside it. */
@Composable
internal fun LiveScrollRail(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    scrollPos: () -> Float,
    onSelectIndex: (Int) -> Unit,
    onToggleSort: () -> Unit,
    onLongPressSort: () -> Unit,
) {
    val wheel = usingDapKeys()
    var showLetterPicker by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (wheel && items.size > 1) {
            KeyLetterJumpButton(onClick = { showLetterPicker = true })
        }
        Box(Modifier.weight(1f)) {
            VerticalAzRail(
                items = items,
                activeIndex = activeIndex,
                scrollPos = scrollPos,
                onSelectIndex = onSelectIndex,
                onToggleSort = onToggleSort,
                onLongPressSort = onLongPressSort,
            )
        }
    }
    if (showLetterPicker) {
        KeyLetterPickerSheet(
            items = items,
            activeIndex = activeIndex,
            onSelectIndex = { idx ->
                showLetterPicker = false
                onSelectIndex(idx)
            },
            onOpenSort = {
                showLetterPicker = false
                onLongPressSort()
            },
            onDismiss = { showLetterPicker = false },
        )
    }
}

/** The same for an opened album, artist or playlist. */
@Composable
internal fun DrillScrollRail(
    items: List<LibraryBrowserItem>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onSelectIndex: (Int) -> Unit,
    onToggleSort: () -> Unit,
) {
    if (items.isEmpty()) return
    val wheel = usingDapKeys()
    val activeIndex by remember(listState, items.size) {
        derivedStateOf { listState.firstVisibleItemIndex.coerceIn(0, items.lastIndex) }
    }
    var showLetterPicker by remember { mutableStateOf(false) }
    val scrollPos by remember(listState, items.size) {
        derivedStateOf {
            val info = listState.layoutInfo
            val firstIdx = listState.firstVisibleItemIndex.toFloat()
            val firstSize = info.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
            val itemFraction = (listState.firstVisibleItemScrollOffset.toFloat() / firstSize).coerceIn(0f, 1f)
            val visibleCount = info.visibleItemsInfo.size.coerceAtLeast(1)
            val span = (items.size - visibleCount).coerceAtLeast(1)
            ((firstIdx + itemFraction) / span.toFloat()).coerceIn(0f, 1f) * (items.size - 1)
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (wheel && items.size > 1) {
            KeyLetterJumpButton(onClick = { showLetterPicker = true })
        }
        Box(Modifier.weight(1f)) {
            VerticalAzRail(
                items = items,
                activeIndex = activeIndex,
                scrollPos = { scrollPos },
                onSelectIndex = onSelectIndex,
                onToggleSort = onToggleSort,
            )
        }
    }
    if (showLetterPicker) {
        KeyLetterPickerSheet(
            items = items,
            activeIndex = activeIndex,
            onSelectIndex = { idx ->
                showLetterPicker = false
                onSelectIndex(idx)
            },
            onOpenSort = null,
            onDismiss = { showLetterPicker = false },
        )
    }
}

@Composable
private fun KeyLetterJumpButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(role = Role.Button, onClickLabel = "Jump to letter", onClick = onClick)
            .testTag("az_jump_button"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "A-Z",
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeyLetterPickerSheet(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onOpenSort: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val itemLetters = remember(items) { items.map { it.letter } }
    val letters = remember(itemLetters) { app.dazzit.player.dap.distinctLetters(itemLetters) }
    val currentLetter = itemLetters.getOrNull(activeIndex.coerceIn(0, (itemLetters.size - 1).coerceAtLeast(0)))
    val scroll = rememberScrollState()
    HigSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .dapScroll(scroll)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Jump to letter", style = MaterialTheme.typography.titleMedium)
            if (onOpenSort != null) {
                app.dazzit.player.ui.hig.HigButton(
                    text = "Sort options",
                    onClick = onOpenSort,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth().testTag("az_picker_sort_button"),
                )
            }
            letters.chunked(4).forEach { rowLetters ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowLetters.forEach { letter ->
                        app.dazzit.player.ui.hig.HigButton(
                            text = letter.toString(),
                            onClick = {
                                app.dazzit.player.dap.jumpToLetterIndex(itemLetters, letter)?.let(onSelectIndex)
                                    ?: onDismiss()
                            },
                            style = if (letter == currentLetter) {
                                app.dazzit.player.ui.hig.HigButtonStyle.Filled
                            } else {
                                app.dazzit.player.ui.hig.HigButtonStyle.Gray
                            },
                            size = app.dazzit.player.ui.hig.HigButtonSize.Medium,
                            modifier = Modifier.weight(1f).testTag("az_picker_letter_$letter"),
                        )
                    }
                    repeat(4 - rowLetters.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
            app.dazzit.player.ui.hig.HigButton(
                text = "Close",
                onClick = onDismiss,
                style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun LibraryCategoryTabs(
    selected: LibraryCategory,
    modifier: Modifier,
    dockBackdrop: HazeState?,
    onSelect: (LibraryCategory) -> Unit,
) {
    val vertical = LocalDazzitAdaptive.current.isLandscape
    SubpageSwipePillBar(
        count = LibraryCategory.entries.size,
        usePrimarySlots = true,
        selectedIndex = selected.ordinal,
        label = { LibraryCategory.entries[it].label },
        tag = { index ->
            val category = LibraryCategory.entries[index]
            "library_cat_${category.name.lowercase()}"
        },
        modifier = modifier,
        dockBackdrop = dockBackdrop,
        onSelect = { onSelect(LibraryCategory.entries[it]) },
    ) { index, tint, _ ->
        val category = LibraryCategory.entries[index]
        if (vertical) {
            val icon = when (category) {
                LibraryCategory.SONGS -> Icons.Outlined.MusicNote
                LibraryCategory.ALBUMS -> Icons.Outlined.Album
                LibraryCategory.ARTISTS -> Icons.Outlined.Person
                LibraryCategory.PLAYLISTS -> Icons.AutoMirrored.Outlined.QueueMusic
                LibraryCategory.SAVED -> Icons.Outlined.Bookmark
                LibraryCategory.LIKED -> Icons.Outlined.FavoriteBorder
                LibraryCategory.FOLDERS -> Icons.Outlined.Folder
            }
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp).glassIconShadow())
        } else {
            Text(
                text = category.label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = HigSpacing.half),
            )
        }
    }
}

@Composable
internal fun XmbVerticalGuideArcs(modifier: Modifier = Modifier) {
    if (LocalDeepPerformanceMode.current) return
    val primary = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    val secondary = MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)
    Spacer(modifier.drawWithCache {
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
        val primaryStroke = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round)
        val secondaryStroke = Stroke(width = 0.75.dp.toPx(), cap = StrokeCap.Round)
        onDrawBehind {
            drawPath(p1, primary, style = primaryStroke)
            drawPath(p2, secondary, style = secondaryStroke)
        }
    })
}

@Composable
internal fun EmptyLibraryStage(
    hasSearchFilter: Boolean = false,
    title: String = if (hasSearchFilter) "No search results" else "No matching tracks",
    onClearFilter: () -> Unit = {},
) {
    val shortWindow = LocalDazzitAdaptive.current.isShortWindow
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = HigSpacing.x2, vertical = if (shortWindow) HigSpacing.half else HigSpacing.x1),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = if (hasSearchFilter) Icons.Outlined.Search else Icons.Outlined.Album,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(if (shortWindow) 36.dp else HigSpacing.x6),
        )
        Spacer(modifier = Modifier.height(HigSpacing.x1))
        Text(
            text = title,
            style = HigType.headline,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (hasSearchFilter) {
            Spacer(modifier = Modifier.height(HigSpacing.x2))
            HigButton(
                text = "Clear Search",
                onClick = onClearFilter,
                style = HigButtonStyle.Tinted,
                modifier = Modifier.testTag("empty_library_clear_search_button"),
            )
        }
    }
}
