package app.dazzit.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Normalizes any unbounded/infinite continuous [scrollPos] (including negative wrap-back past 0
 * or wrap-forward past [itemCount] - 1) onto a continuous [0f, 1f] scrollbar fraction so the thumb
 * never disappears or jumps off the track.
 */
fun computeWrappedScrollFraction(
    scrollPos: Float,
    itemCount: Int,
): Float {
    if (itemCount <= 1 || scrollPos.isNaN()) return 0f
    val n = itemCount.toFloat()
    val m = ((scrollPos % n) + n) % n
    val maxIdx = (itemCount - 1).toFloat()
    return if (m <= maxIdx) {
        (m / maxIdx).coerceIn(0f, 1f)
    } else {
        // Seamless wrap bridge between lastIndex (1f) and 0 (0f)
        (1f - (m - maxIdx)).coerceIn(0f, 1f)
    }
}

/**
 * Evenly samples up to [maxVisible] distinct alphabet letters while always preserving the
 * first and last letter so the full A-Z span remains reachable on compact displays.
 */
fun sampleAlphabetLetters(
    letters: List<Char>,
    maxVisible: Int,
): List<Char> {
    if (letters.isEmpty() || maxVisible <= 0) return emptyList()
    val distinct = letters.distinct()
    if (distinct.size <= maxVisible) return distinct
    if (maxVisible == 1) return listOf(distinct.first())
    val out = ArrayList<Char>(maxVisible)
    for (slot in 0 until maxVisible) {
        val ratio = slot.toFloat() / (maxVisible - 1).toFloat()
        val idx = (ratio * (distinct.size - 1)).roundToInt().coerceIn(0, distinct.lastIndex)
        val ch = distinct[idx]
        if (out.lastOrNull() != ch) out.add(ch)
    }
    return out
}

/**
 * Maps a horizontal pointer X coordinate across a scrollbar track of width [widthPx]
 * directly to a continuous library index in `0..(itemCount - 1)`.
 */
fun computeScrubTargetIndex(
    xPx: Float,
    widthPx: Float,
    itemCount: Int,
): Int {
    if (itemCount <= 1 || widthPx <= 1f || xPx.isNaN()) return 0
    val fraction = (xPx / widthPx).coerceIn(0f, 1f)
    return (fraction * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
}

/**
 * Continuous right-edge scrollbar helper kept for callers that only need wrapped fraction math.
 */
@Composable
fun LibraryWrapScrollbar(
    scrollPos: Float,
    itemCount: Int,
    onJumpToIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (itemCount <= 1) return
    val fraction = computeWrappedScrollFraction(scrollPos, itemCount)
    val latestCount by rememberUpdatedState(itemCount)
    val latestJump by rememberUpdatedState(onJumpToIndex)
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .width(26.dp)
            .fillMaxHeight()
            .padding(vertical = 10.dp)
            .semantics { contentDescription = "Library scrollbar" }
            .testTag("library_wrap_scrollbar"),
        contentAlignment = Alignment.TopCenter,
    ) {
        val trackHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val thumbHeightDp = 34.dp
        val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
        val travelPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
        val offsetY = (fraction * travelPx).roundToInt()

        fun dispatchAtY(yPx: Float) {
            val f = ((yPx - thumbHeightPx * 0.5f) / travelPx).coerceIn(0f, 1f)
            val targetIdx = (f * (latestCount - 1)).roundToInt().coerceIn(0, latestCount - 1)
            latestJump(targetIdx)
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(26.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset -> dispatchAtY(offset.y) }
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        dispatchAtY(change.position.y)
                    }
                },
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
            )
            Box(
                modifier = Modifier
                    .offset { IntOffset(0, offsetY) }
                    .width(6.dp)
                    .height(thumbHeightDp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.88f)),
            )
        }
    }
}

/**
 * Scrollbar bridge for standard [LazyListState] drill-down lists so every Library view keeps
 * a continuous positional indicator.
 */
@Composable
fun LazyListWrapScrollbar(
    listState: LazyListState,
    itemCount: Int,
    onJumpToIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (itemCount <= 1) return
    val scrollPos by remember(listState, itemCount) {
        derivedStateOf {
            val info = listState.layoutInfo
            val firstIdx = listState.firstVisibleItemIndex.toFloat()
            val firstItemSize = info.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
            val itemFraction = (listState.firstVisibleItemScrollOffset.toFloat() / firstItemSize).coerceIn(0f, 1f)
            val visibleCount = info.visibleItemsInfo.size.coerceAtLeast(1)
            val scrollableSpan = (itemCount - visibleCount).coerceAtLeast(1)
            ((firstIdx + itemFraction) / scrollableSpan.toFloat()).coerceIn(0f, 1f) * (itemCount - 1)
        }
    }
    LibraryWrapScrollbar(
        scrollPos = scrollPos,
        itemCount = itemCount,
        onJumpToIndex = onJumpToIndex,
        modifier = modifier,
    )
}
