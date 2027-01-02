package app.dazzit.player.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.higPressable

@Composable
internal fun PressingView(art: PressingArt, copy: ListeningPressing, touch: PressingTouch) {
    val flat = LocalDeepPerformanceMode.current || !touch.motion.enabled
    val lip = animateFloatAsState(if (touch.wrapped) 0f else .068f,
        animationSpec = touch.motion.smoothSpringSpec(), label = "Record edge")
    val description = when {
        touch.wrapped -> "Sealed record"
        touch.target == Pose.BACK -> (listOf("Back cover") + copy.tracks + copy.artists +
            listOf(copy.duration, copy.catalogue)).filter { it.isNotEmpty() }.joinToString(", ")
        touch.target == Pose.OUT -> "Record"
        copy.empty -> "White test pressing"
        else -> "Front cover"
    }
    Box(
        Modifier.fillMaxSize()
            .semantics { contentDescription = "$description. ${touch.target.action}" }
            .higPressable(onClick = touch::tap, role = Role.Button, pressedScale = 1f)
            .handlePressing(touch),
    ) {
        // Move each centre by half the separation. The exposed width follows the finger
        // while the outer edges stay inside the page even on the smallest players.
        Plate(art.disc, Modifier.graphicsLayer {
            val travel = if (touch.wrapped) 0f else (lip.value + touch.position).coerceAtLeast(0f)
            alpha = if (travel > 0f) 1f else 0f
            translationX = travel * size.width * .5f
            scaleX = 1f - travel
            scaleY = scaleX
        })
        Box(Modifier.fillMaxSize().graphicsLayer {
            val travel = if (touch.wrapped) 0f else (lip.value + touch.position).coerceAtLeast(0f)
            translationX = -travel * size.width * .5f
            scaleX = 1f - travel
            scaleY = scaleX
        }) {
            Plate(art.front, Modifier.graphicsLayer {
                val turn = if (touch.wrapped) 0f else (touch.position / Pose.BACK.offset).coerceIn(0f, 1f)
                cameraDistance = size.width * 3f
                rotationY = -180f * turn
                alpha = if (turn < .5f) 1f else 0f
            })
            Plate(art.back, Modifier.graphicsLayer {
                val turn = if (touch.wrapped) 0f else (touch.position / Pose.BACK.offset).coerceIn(0f, 1f)
                cameraDistance = size.width * 3f
                rotationY = 180f * (1f - turn)
                alpha = if (turn >= .5f) 1f else 0f
            })
            if (touch.wrapped) {
                Plate(art.wrap, if (flat) Modifier.graphicsLayer { alpha = touch.position.coerceIn(0f, 1f) }
                    else Modifier.peel(touch))
            }
        }
    }
}

@Composable
private fun Plate(bitmap: Bitmap, modifier: Modifier) {
    Image(remember(bitmap) { bitmap.asImageBitmap() }, null, modifier.fillMaxSize())
}

private fun Modifier.peel(touch: PressingTouch) = drawWithCache {
    val width = size.width * .10f
    val shine = Brush.horizontalGradient(
        listOf(Color.Transparent, Color(0x99000000), Color.White, Color(0x50ffffff), Color.Transparent),
        endX = width,
    )
    onDrawWithContent {
        val remaining = touch.position.coerceIn(0f, 1f)
        val edge = size.width * (if (touch.fromLeft) 1f - remaining else remaining)
        val start = if (touch.fromLeft) edge else 0f
        val end = if (touch.fromLeft) size.width else edge
        clipRect(left = start, right = end) { this@onDrawWithContent.drawContent() }
        if (remaining > 0f && remaining < 1f) {
            // Fold the lifted part back over itself. The seal travels with the film.
            clipRect(left = start, right = end) {
                scale(-.66f, .98f, Offset(edge, size.height / 2f)) {
                    this@onDrawWithContent.drawContent()
                }
            }
            translate(left = edge - width * .55f) {
                drawRect(shine, Offset(0f, size.height * .036f), Size(width, size.height * .928f),
                    alpha = minOf(remaining * 8f, (1f - remaining) * 8f, .83f))
            }
        }
    }
}
