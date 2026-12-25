package app.dazzit.player.ui.components

import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

data class CustomVolumeHudEvent(
    val volume01: Float,
    val seq: Long,
)

/**
 * Lightweight event bus fired when physical volume keys are intercepted
 * with the opt-in "Custom Volume HUD" toggle enabled.
 */
object CustomVolumeHudBus {
    private var counter = 0L
    @Volatile
    var suppressedBySeekbar: Boolean = false
    private val _events = MutableStateFlow<CustomVolumeHudEvent?>(null)
    val events: StateFlow<CustomVolumeHudEvent?> = _events.asStateFlow()

    fun show(volume01: Float) {
        if (suppressedBySeekbar) return
        counter++
        _events.value = CustomVolumeHudEvent(volume01.coerceIn(0f, 1f), counter)
    }

    fun dismiss() {
        _events.value = null
    }
}

/**
 * Right-thumb, interactive Apple-style vertical volume HUD pill.
 * - Positioned on the right edge (easy one-handed right-thumb access).
 * - Drag vertically directly on the bar to adjust STREAM_MUSIC volume smoothly.
 * - Zero blur / zero shadow pass so it stays silky smooth on weak DAP chipsets.
 */
@Composable
fun CustomVolumeHudOverlay(
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val event by CustomVolumeHudBus.events.collectAsState()
    var visible by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var liveVol by remember { mutableFloatStateOf(0f) }
    var trackHeightPx by remember { mutableFloatStateOf(1f) }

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

    val pct = (liveVol * 100f).roundToInt().coerceIn(0, 100)
    val shape = RoundedCornerShape(999.dp)

    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally { it } + fadeIn(),
        exit = slideOutHorizontally { it } + fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            shape = shape,
            color = Color(0xFF09090C).copy(alpha = 0.94f),
            shadowElevation = 0.dp,
            modifier = Modifier
                .width(60.dp)
                .clip(shape)
                .border(
                    width = 0.75.dp,
                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.22f),
                            Color.White.copy(alpha = 0.05f),
                        )
                    ),
                    shape = shape,
                )
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { isDragging = true },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val delta = -dragAmount / trackHeightPx.coerceAtLeast(80f)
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
        ) {
            Column(
                modifier = Modifier.padding(vertical = 14.dp, horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "$pct",
                    style = MonoSmStyle,
                    color = Color.White,
                )
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(148.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.14f))
                        .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(liveVol.coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.92f)),
                    )
                }
                Icon(
                    imageVector = if (pct == 0) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                    contentDescription = "Volume",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
