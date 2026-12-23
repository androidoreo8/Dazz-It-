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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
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
 * Samples up to [maxVisible] distinct letters while strictly prioritizing English `'A'..'Z'` letters
 * so non-English characters (`'#'`, CJK, Hangul, Kana, etc.) can never replace or push away
 * `'A'` or any English letter.
 */
fun sampleAlphabetLetters(
    letters: List<Char>,
    maxVisible: Int,
): List<Char> {
    if (letters.isEmpty() || maxVisible <= 0) return emptyList()
    val distinct = letters.distinct()
    if (distinct.size <= maxVisible) return distinct
    if (maxVisible == 1) {
        return listOf(distinct.firstOrNull { it in 'A'..'Z' } ?: distinct.first())
    }

    val english = distinct.filter { it in 'A'..'Z' }
    val nonEnglish = distinct.filter { it !in 'A'..'Z' }

    val chosenEnglish: List<Char> = when {
        english.isEmpty() -> emptyList()
        english.size <= maxVisible -> english
        else -> {
            val sampled = ArrayList<Char>(maxVisible)
            for (slot in 0 until maxVisible) {
                val ratio = slot.toFloat() / (maxVisible - 1).toFloat()
                val idx = (ratio * (english.size - 1)).roundToInt().coerceIn(0, english.lastIndex)
                val ch = english[idx]
                if (sampled.lastOrNull() != ch) sampled.add(ch)
            }
            sampled
        }
    }

    val remaining = (maxVisible - chosenEnglish.size).coerceAtLeast(0)
    val chosenNonEnglish: List<Char> = when {
        remaining <= 0 || nonEnglish.isEmpty() -> emptyList()
        nonEnglish.size <= remaining -> nonEnglish
        remaining == 1 -> listOf(nonEnglish.last())
        else -> {
            val sampled = ArrayList<Char>(remaining)
            for (slot in 0 until remaining) {
                val ratio = slot.toFloat() / (remaining - 1).toFloat()
                val idx = (ratio * (nonEnglish.size - 1)).roundToInt().coerceIn(0, nonEnglish.lastIndex)
                val ch = nonEnglish[idx]
                if (sampled.lastOrNull() != ch) sampled.add(ch)
            }
            sampled
        }
    }

    val selectedSet = (chosenEnglish + chosenNonEnglish).toHashSet()
    return distinct.filter { it in selectedSet }
}

/**
 * Resolves which letter should be highlighted on the scrollbar for [activeIndex].
 * If the active item's letter (e.g., a trailing non-English character) is not present in
 * [visibleLetters], falls back to the nearest preceding visible letter (so trailing non-English
 * items indicate the last scrollbar character instead of indicating none), then forward fallback.
 */
fun resolveActiveScrollbarLetter(
    itemLetters: List<Char>,
    activeIndex: Int,
    visibleLetters: List<Char>,
): Char? {
    if (itemLetters.isEmpty() || visibleLetters.isEmpty()) return null
    val visibleSet = visibleLetters.toHashSet()
    val safeIdx = activeIndex.coerceIn(0, itemLetters.lastIndex)
    val direct = itemLetters[safeIdx]
    if (direct in visibleSet) return direct

    for (i in (safeIdx - 1) downTo 0) {
        val candidate = itemLetters[i]
        if (candidate in visibleSet) return candidate
    }
    for (j in (safeIdx + 1) until itemLetters.size) {
        val candidate = itemLetters[j]
        if (candidate in visibleSet) return candidate
    }
    return visibleLetters.last()
}

/**
 * Maps a pointer coordinate [posPx] across a scrollbar track of length [trackPx]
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
 * Maps a vertical pointer Y coordinate along a right-edge A-Z scrollbar to a library index
 * aligned with [visibleLetters], cleanly covering any leading/trailing omitted non-English items.
 */
fun computeVerticalScrubTargetIndex(
    yPx: Float,
    heightPx: Float,
    itemLetters: List<Char>,
    visibleLetters: List<Char>,
): Int {
    val count = itemLetters.size
    if (count <= 1 || heightPx <= 1f || yPx.isNaN()) return 0
    if (visibleLetters.isEmpty()) return computeScrubTargetIndex(yPx, heightPx, count)

    val clampedRatio = (yPx / heightPx).coerceIn(0f, 0.9999f)
    val slotFloat = clampedRatio * visibleLetters.size.toFloat()
    val slotIdx = slotFloat.toInt().coerceIn(0, visibleLetters.lastIndex)
    val withinSlot = (slotFloat - slotIdx).coerceIn(0f, 1f)

    if (slotIdx == 0 && withinSlot < 0.18f) {
        val firstVisiblePos = itemLetters.indexOf(visibleLetters.first())
        if (firstVisiblePos > 0) return 0
    }

    val letter = visibleLetters[slotIdx]
    val bucketStart = itemLetters.indexOf(letter)
    if (bucketStart < 0) return computeScrubTargetIndex(yPx, heightPx, count)

    val nextVisiblePos = if (slotIdx < visibleLetters.lastIndex) {
        itemLetters.indexOf(visibleLetters[slotIdx + 1]).takeIf { it > bucketStart }
    } else {
        null
    }
    val bucketEnd = (nextVisiblePos?.minus(1) ?: itemLetters.lastIndex).coerceAtLeast(bucketStart)
    return (bucketStart + ((bucketEnd - bucketStart) * withinSlot).roundToInt()).coerceIn(0, count - 1)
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
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var lastHapticIdx by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    var isScrubbing by remember { androidx.compose.runtime.mutableStateOf(false) }
    val thumbScaleX by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isScrubbing) 1.45f else 1f,
        animationSpec = app.dazzit.player.ui.hig.higSnappySpring(),
        label = "scrollbarThumbScaleX",
    )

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
            if (targetIdx != lastHapticIdx) {
                lastHapticIdx = targetIdx
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            }
            latestJump(targetIdx)
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(26.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        isScrubbing = true
                        dispatchAtY(offset.y)
                        isScrubbing = false
                    }
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            isScrubbing = true
                            dispatchAtY(offset.y)
                        },
                        onDragEnd = { isScrubbing = false },
                        onDragCancel = { isScrubbing = false },
                    ) { change, _ ->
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
                    .graphicsLayer {
                        translationY = offsetY.toFloat()
                        scaleX = thumbScaleX
                    }
                    .width(6.dp)
                    .height(thumbHeightDp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = if (isScrubbing) 1f else 0.88f)),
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
