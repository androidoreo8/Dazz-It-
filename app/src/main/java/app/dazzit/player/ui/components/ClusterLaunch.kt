package app.dazzit.player.ui.components

import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

val LocalClusterLaunch = staticCompositionLocalOf<(Rect, String) -> Unit> { { _, _ -> } }

internal class ClusterLaunch {
    private var pending: Pair<Rect, String>? = null
    private var recorded = 0L
    var flight by mutableStateOf<Pair<Rect, String>?>(null)
        private set

    fun record(bounds: Rect, uri: String) {
        pending = bounds to uri
        recorded = SystemClock.uptimeMillis()
    }

    fun open() {
        flight = pending?.takeIf { SystemClock.uptimeMillis() - recorded < 120 && !it.first.isEmpty }
        pending = null
    }

    fun clear() { flight = null }
}

@Composable
internal fun ClusterFlight(
    source: Pair<Rect, String>,
    destination: () -> Rect?,
    progress: () -> Float,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val side = minOf(maxWidth, maxHeight) * 0.78f
        val density = LocalDensity.current
        val sidePx = with(density) { side.toPx() }
        val fallback = Rect(
            center = androidx.compose.ui.geometry.Offset(constraints.maxWidth / 2f, constraints.maxHeight * 0.4f),
            radius = sidePx / 2f,
        )
        val uri = remember(source.second) { Uri.parse(source.second) }
        StitchTrackArtwork(uri, null, Modifier.size(side).graphicsLayer {
            val t = progress().coerceIn(0f, 1f)
            val target = destination()?.takeUnless { it.isEmpty } ?: fallback
            val rect = androidx.compose.ui.geometry.lerp(source.first, target, t)
            transformOrigin = TransformOrigin(0f, 0f)
            translationX = rect.left
            translationY = rect.top
            scaleX = rect.width / size.width.coerceAtLeast(1f)
            scaleY = rect.height / size.height.coerceAtLeast(1f)
            shape = RoundedCornerShape((size.minDimension * (0.5f - 0.45f * t)).toDp())
            clip = true
            alpha = ((1f - t) * 5f).coerceIn(0f, 1f)
        })
    }
}
