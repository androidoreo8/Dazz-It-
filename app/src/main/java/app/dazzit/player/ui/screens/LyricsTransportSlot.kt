package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.transportLimitDp

/** Measure after bar padding and any deck header. A 384 × 512 dp F20 is wider
 * than the Mini DAP breakpoint but still needs room for the lyric pane. */
@Composable
internal fun LyricsTransportSlot(
    showingLyrics: Boolean,
    tiny: Boolean,
    stagePadsStatusBar: Boolean = false,
    controls: @Composable (Modifier) -> Unit,
) {
    if (!showingLyrics) {
        controls(Modifier.fillMaxWidth())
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
