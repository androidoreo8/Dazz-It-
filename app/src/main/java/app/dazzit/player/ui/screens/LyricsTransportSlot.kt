package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
    controls: @Composable (Modifier) -> Unit,
) {
    if (!showingLyrics) {
        controls(Modifier.fillMaxWidth())
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val bounded = constraints.hasBoundedHeight && (maxHeight < 540.dp || tiny)
        val limit = if (bounded) {
            Modifier.heightIn(max = transportLimitDp(maxHeight.value).dp)
                .verticalScroll(rememberScrollState(), reverseScrolling = true)
        } else Modifier
        controls(Modifier.fillMaxWidth().then(limit))
    }
}
