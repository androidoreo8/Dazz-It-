package app.dazzit.player.ui.screens

import androidx.compose.ui.zIndex
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.transportLimitDp
import app.dazzit.player.ui.theme.LocalDazzitMotion

/** Measure after bar padding and any deck header. A 384 × 512 dp F20 is wider
 * than the Mini DAP breakpoint but still needs room for the lyric pane. */
@Composable
internal fun LyricsTransportSlot(
    showingLyrics: Boolean,
    tiny: Boolean,
    stagePadsStatusBar: Boolean = false,
    lowerLyrics: Boolean = false,
    lyrics: @Composable (Modifier) -> Unit = {},
    controls: @Composable (Modifier) -> Unit,
) {
    if (!showingLyrics) {
        val swap = animateFloatAsState(if (lowerLyrics) 1f else 0f, LocalDazzitMotion.current.tweenSpec(380), label = "lowerLyrics")
        val mounted by remember { derivedStateOf { swap.value > 0f } }
        Box(Modifier.fillMaxWidth()) {
            // The controls keep their place, so the deck above never moves. Modulated alpha doesn't crop parts
            // that the layout editor has moved out of this block.
            controls(Modifier.fillMaxWidth().graphicsLayer {
                alpha = 1f - swap.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            })
            if (lowerLyrics || mounted) lyrics(
                // Once the controls are waking they take touches again, even while the lyrics still fade.
                Modifier.matchParentSize().zIndex(if (lowerLyrics) 1f else -1f).graphicsLayer { alpha = swap.value },
            )
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val bounded = constraints.hasBoundedHeight && (maxHeight < 540.dp || tiny)
        val limit = if (bounded) {
            // CoverFlow has already removed both bars. XMB and analog apply
            // the top inset inside the weighted lyrics stage after this measure.
            val top = if (stagePadsStatusBar) with(LocalDensity.current) {
                WindowInsets.statusBars.getTop(this).toDp()
            } else 0.dp
            Modifier.heightIn(max = transportLimitDp(maxHeight.value, top.value).dp)
                .verticalScroll(rememberScrollState(), reverseScrolling = true)
        } else Modifier
        controls(Modifier.fillMaxWidth().then(limit))
    }
}
