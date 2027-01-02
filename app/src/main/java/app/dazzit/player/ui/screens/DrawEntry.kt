package app.dazzit.player.ui.screens

import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import app.dazzit.player.dap.BindDapWindow
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.rememberHigColors
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun Float.range(start: Float, end: Float) = ((this - start) / (end - start)).coerceIn(0f, 1f)
internal fun Float.ease() = this * this * (3f - 2f * this)

@Composable
internal fun DrawEntry(draw: DazzDraw, animate: Boolean, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = draw::back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BindDapWindow(draw::back)
        val view = LocalView.current
        DisposableEffect(view) {
            (view.parent as? DialogWindowProvider)?.window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            onDispose { }
        }
        val sound by rememberUpdatedState(LocalInterfaceSound.current)
        val progress = remember { Animatable(draw.entry) }
        var skip by remember { mutableStateOf(false) }
        val spin = animate && !LocalDeepPerformanceMode.current
        val closing = draw.closing
        LaunchedEffect(closing, skip, spin) {
            val end = if (closing) 0f else 1f
            if (closing && spin) sound(InterfaceSound.LEAVE)
            if (!closing && !skip && spin && progress.value == 0f) launch {
                delay(165)
                sound(InterfaceSound.ENTRY)
            }
            val duration = when {
                !spin -> 120
                closing -> (420 * progress.value).toInt()
                skip -> 100
                else -> (1440 * (1f - progress.value)).toInt()
            }
            progress.animateTo(end, tween(duration, easing = LinearEasing)) { draw.entry = value }
            if (closing) draw.closed()
        }
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val ready by remember { derivedStateOf { progress.value >= 1f } }
            Box(Modifier.fillMaxSize().graphicsLayer {
                val p = progress.value
                alpha = if (spin) p.range(.54f, 1f).ease() else p
                if (spin) {
                    scaleX = .84f + .16f * alpha
                    scaleY = scaleX
                }
            }.then(if (ready) Modifier else Modifier.clearAndSetSemantics { })) {
                CompositionLocalProvider(LocalContentColor provides rememberHigColors().label, content = content)
            }
            if (!ready || closing) {
                if (spin) {
                    val center = Offset(constraints.maxWidth * .5f, constraints.maxHeight * .5f)
                    DrawVinyl(Modifier.size(minOf(maxWidth, maxHeight)).graphicsLayer {
                        val p = progress.value
                        val delta = draw.origin - center
                        val travel = 1f - p.range(.06f, .56f).ease()
                        translationX = delta.x * travel
                        translationY = delta.y * travel
                        val radius = sqrt(center.x * center.x + center.y * center.y)
                        scaleX = .08f + 2.2f * radius / size.minDimension * p.range(0f, .62f).ease()
                        scaleY = scaleX
                        rotationZ = 360f * p * p
                        alpha = p.range(0f, .06f) * (1f - p.range(.54f, .91f).ease())
                    })
                }
                Box(Modifier.fillMaxSize().pointerInput(closing) { detectTapGestures { skip = true } })
            }
        }
    }
}
