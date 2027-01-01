package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.CardDeckConfig
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// Cards below this depth show only their edges, so they skip the artwork.
private const val PRINTED = 2

/** A steady -1..1 per card, so every card keeps its own slightly careless angle. */
internal fun cardLean(slot: Int): Float {
    val wave = sin(slot * 12.9898f) * 437.585f
    return (wave - floor(wave)) * 2f - 1f
}

/**
 * A fanned stack with a played pile beside it. Cards follow the finger both ways:
 * pull left to deal one onto the pile, pull right to take it back.
 */
@Composable
fun CardDeckLibraryStage(
    scrollMode: LibraryScrollMode,
    config: CardDeckConfig,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    onLongPressItem: ((LibraryBrowserItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val cfg = config.clamped()
    val remaining = (items.size - activeIndex).coerceAtLeast(0)
    LaunchedEffect(remaining) { onHeaderReadout("$remaining LEFT") }
    val turn = rememberPageTurn(items.size, activeIndex, bounce = true, onLiveScrollPos)
    val deep = LocalDeepPerformanceMode.current
    var grab by remember { mutableFloatStateOf(0f) }
    var lift by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val fit = minOf(maxWidth.value * .73f / cfg.cardWidthDp, maxHeight.value * .86f / cfg.cardHeightDp, 1f)
        val width = (cfg.cardWidthDp * fit).dp
        val height = (cfg.cardHeightDp * fit).dp
        // On a phone the pile peeks in from the edge. Wider screens show all of it.
        val pile = minOf(maxWidth / 2 + width * .28f, width * 1.15f)
        val step = with(LocalDensity.current) { pile.toPx().coerceAtLeast(1f) }
        val layers = cfg.stackLayers
        val corners = remember { RoundedCornerShape(16.dp) }
        val base by remember(turn) { derivedStateOf { floor(turn.position).toInt() } }
        val top by remember(turn, items.size) {
            derivedStateOf { turn.position.roundToInt().coerceIn(0, items.lastIndex) }
        }

        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        grab = ((down.position.y / size.height.coerceAtLeast(1)) * 2f - 1f).coerceIn(-1f, 1f)
                        lift = 0f
                        do {
                            val change = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id }
                            if (change != null) lift = change.position.y - down.position.y
                        } while (change?.pressed == true)
                    }
                }
                .pageTurn(turn, step, items.size, scrollMode, cfg.throwSensitivity / .68f, onActiveIndexChange)
                .testTag("card_deck_stage"),
            contentAlignment = Alignment.Center,
        ) {
            val first = (base - 2).coerceAtLeast(0)
            val last = (base + layers).coerceAtMost(items.lastIndex)
            for (slot in last downTo first) key(slot) {
                val place = Modifier.size(width, height)
                    // The pile grows upwards while the stack grows down, so order only changes once per card.
                    .zIndex(if (slot <= base) 40f + slot - base else 30f - (slot - base))
                    .graphicsLayer {
                        val r = slot - turn.position
                        // Every card clips itself. The shape here is only for the shadow.
                        this.shape = corners
                        cameraDistance = 14f * density
                        if (r >= 0f) {
                            rotationZ = 2.2f * cfg.stackSpread * r + 1.7f * cardLean(slot) * min(r, 1f)
                            translationX = (5f * cfg.stackSpread * r).dp.toPx()
                            translationY = (-3f * cfg.stackSpread * r).dp.toPx()
                            scaleX = (1f - .028f * r).coerceAtLeast(.6f)
                            alpha = (layers - r).coerceIn(0f, 1f)
                            // Deeper cards are hidden by the ones above, so their shadows never show.
                            shadowElevation = if (deep || r > 2f) 0f else 5.dp.toPx()
                        } else {
                            val t = min(-r, 1f)
                            val under = (-r - 1f).coerceAtLeast(0f)
                            val arc = sin(PI.toFloat() * t)
                            translationX = -step * t - 7.dp.toPx() * under
                            translationY = lift.coerceIn(-size.height * .4f, size.height * .4f) * arc - 12.dp.toPx() * arc
                            // The far end of the card trails behind the finger.
                            rotationZ = (-8f + 4f * cardLean(slot)) * t * t + 7f * grab * arc
                            rotationY = 12f * arc
                            scaleX = 1f + .05f * arc - .1f * t
                            alpha = (2f - under).coerceIn(0f, 1f)
                            shadowElevation = if (deep) 0f else (5f + 16f * arc).dp.toPx()
                        }
                        scaleY = scaleX
                    }
                if (slot - base > PRINTED) {
                    Box(place.background(MaterialTheme.colorScheme.surfaceContainerHigh, corners)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, corners))
                } else {
                    val item = items[slot]
                    // The moving parts stay on this box, so the card inside is not rebuilt as the deck advances.
                    Box(place
                        .foil(if (deep) 0f else .3f, 16.dp) { turn.position - slot }
                        .drawWithContent {
                            drawContent()
                            val r = slot - turn.position
                            // Everything but the card in hand sits a little in the shade.
                            val shade = if (r < 0f) .34f * min(-r, 1f) else .12f * min(abs(r), 3f)
                            if (shade > .004f) drawRoundRect(Color.Black, cornerRadius = CornerRadius(16.dp.toPx()), alpha = shade)
                        }
                        .then(if (slot == top) Modifier.testTag("card_deck_top") else Modifier)) {
                        DeckRichCard(
                            item = item,
                            gradientStyle = cfg.gradientStyle,
                            artResolutionPx = cfg.artResolution.cardPx,
                            showGlow = cfg.showGlow && slot == top,
                            borderColor = if (slot == top) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            onClick = { if (slot == top) onActivateItem(item) else onActiveIndexChange(slot) },
                            onLongClick = onLongPressItem?.let { open -> { open(item) } },
                            modifier = Modifier.fillMaxSize().then(
                                if (slot == top) Modifier.pageActions(slot, items.size, onActiveIndexChange)
                                else Modifier.clearAndSetSemantics {}
                            ),
                        )
                    }
                }
            }
        }
    }
}
