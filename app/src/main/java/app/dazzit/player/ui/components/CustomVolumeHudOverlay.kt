package app.dazzit.player.ui.components

import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Emitted whenever a hardware volume button or explicit volume gesture requests
 * the in-app volume capsule.
 */
data class CustomVolumeHudEvent(
    val volume01: Float,
    val seq: Long,
)

/**
 * Lightweight singleton bus bridging [MainActivity.dispatchKeyEvent] to [CustomVolumeHudOverlay].
 */
object CustomVolumeHudBus {
    @Volatile
    var suppressedBySeekbar: Boolean = false

    private val _events = MutableStateFlow<CustomVolumeHudEvent?>(null)
    val events: StateFlow<CustomVolumeHudEvent?> = _events.asStateFlow()
    private var counter = 0L

    fun show(volume01: Float) {
        if (suppressedBySeekbar) return
        counter++
        _events.value = CustomVolumeHudEvent(volume01.coerceIn(0f, 1f), counter)
    }
}

/**
 * Apple Control Center-inspired full-bleed vertical volume capsule.
 * The accent fill spans the entire pill width and fills 100% of the capsule at max volume.
 * Zero blur/shadow passes so it stays silky smooth even on weak DAP chipsets.
 */
@Composable
fun CustomVolumeHudOverlay(
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val animate = app.dazzit.player.ui.theme.LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val glassEnabled = app.dazzit.player.ui.hig.LocalLiquidGlassEnabled.current
    val glassTransparency = app.dazzit.player.ui.hig.LocalGlassTransparency.current.coerceIn(0.2f, 1.0f)
    val hudBgAlpha = if (glassEnabled) app.dazzit.player.ui.hig.scaleGlassAlpha(0.95f, glassTransparency).coerceAtLeast(0.45f) else 1f
    val ctx = LocalContext.current
    val event by CustomVolumeHudBus.events.collectAsState()
    var visible by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var liveVol by remember { mutableFloatStateOf(0f) }
    var pillHeightPx by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(event?.seq) {
        if (event != null) {
            liveVol = event!!.volume01
            visible = true
            delay(2000L)
            if (!isDragging) visible = false
        }
    }

    LaunchedEffect(isDragging) {
        if (!isDragging && visible) {
            delay(1800L)
            if (!isDragging) visible = false
        }
    }

    val animatedVol by animateFloatAsState(
        targetValue = liveVol.coerceIn(0f, 1f),
        animationSpec = if (animate) spring(dampingRatio = 0.88f, stiffness = if (isDragging) 1400f else 540f) else androidx.compose.animation.core.snap(),
        label = "volumeFill",
    )
    val pct = (liveVol * 100f).roundToInt().coerceIn(0, 100)
    val shape = RoundedCornerShape(22.dp)

    AnimatedVisibility(
        visible = visible,
        enter = if (animate) slideInHorizontally { it } + fadeIn(spring(stiffness = 500f)) else androidx.compose.animation.EnterTransition.None,
        exit = if (animate) slideOutHorizontally { it } + fadeOut(spring(stiffness = 520f)) else androidx.compose.animation.ExitTransition.None,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .width(56.dp)
                .height(176.dp)
                .clip(shape)
                .background(colors.surfaceContainerHigh.copy(alpha = hudBgAlpha))
                .border(
                    width = 0.75.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            colors.onSurface.copy(alpha = 0.24f),
                            colors.onSurface.copy(alpha = 0.06f),
                        )
                    ),
                    shape = shape,
                )
                .onSizeChanged { pillHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { isDragging = true },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val delta = -dragAmount / pillHeightPx.coerceAtLeast(80f)
                            val next = (liveVol + delta).coerceIn(0f, 1f)
                            liveVol = next
                            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val targetStep = (next * max).roundToInt().coerceIn(0, max)
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
                        },
                    )
                }
                .testTag("custom_volume_hud_overlay"),
            contentAlignment = Alignment.BottomCenter,
        ) {
            // Full-bleed edge-to-edge accent fill — occupies 100% of the capsule at max volume
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(animatedVol)
                    .background(colors.primary),
            )

            // Crisp percentage anchored near bottom with automatic contrast flip
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 14.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text(
                    text = "$pct",
                    modifier = Modifier
                        .background(if (animatedVol >= 0.14f) colors.primary else colors.surfaceContainerHigh, shape)
                        .padding(horizontal = 4.dp),
                    style = MonoSmStyle.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = if (animatedVol >= 0.14f) colors.onPrimary else colors.onSurface,
                )
            }
        }
    }
}
