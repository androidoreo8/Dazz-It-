package app.dazzit.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.launch

/**
 * Full lyrics that grow out of whatever opened them and shrink back into it. One interruptible
 * value drives both directions; the back gesture and a drag on the grabber close it.
 *
 * [anchor] is the trigger's bounds in this surface's coordinates and is only read while drawing.
 */
@Composable
internal fun DazzleLyricsExpansion(
    open: Boolean,
    instant: Boolean,
    anchor: () -> Rect,
    onClose: () -> Unit,
    backdrop: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val scope = rememberCoroutineScope()
    val expansion = remember { Animatable(if (open) 1f else 0f) }
    val pendingVelocity = remember { floatArrayOf(0f) }
    val snap = instant || !motion.enabled || app.dazzit.player.ui.components.LocalDeepPerformanceMode.current

    LaunchedEffect(open, snap) {
        val target = if (open) 1f else 0f
        val releaseVel = pendingVelocity[0]
        pendingVelocity[0] = 0f
        if (snap) {
            expansion.snapTo(target)
        } else {
            expansion.animateTo(
                targetValue = target,
                animationSpec = motion.smoothSpringSpec(visibilityThreshold = 0.001f),
                initialVelocity = releaseVel,
            )
        }
    }
    val stillShowing by remember { derivedStateOf { expansion.value > 0.001f } }
    if (!open && !stillShowing) return

    BackHandler(enabled = open, onBack = onClose)

    val latestClose by rememberUpdatedState(onClose)
    val latestSnap by rememberUpdatedState(snap)
    val latestMotion by rememberUpdatedState(motion)
    var heightPx by remember { mutableFloatStateOf(1f) }
    val clip = remember { Path() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(10f)
            .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
            .graphicsLayer { alpha = (expansion.value / 0.35f).coerceIn(0f, 1f) }
            .drawWithContent {
                val progress = expansion.value.coerceIn(0f, 1f)
                if (progress >= 0.999f) {
                    drawContent()
                } else {
                    val from = anchor().takeUnless { it.isEmpty }
                        ?: Rect(size.width * 0.1f, size.height * 0.72f, size.width * 0.9f, size.height * 0.82f)
                    val radius = CornerRadius(lerp(24.dp.toPx(), 0f, progress))
                    clip.reset()
                    clip.addRoundRect(
                        RoundRect(
                            rect = Rect(
                                left = lerp(from.left, 0f, progress),
                                top = lerp(from.top, 0f, progress),
                                right = lerp(from.right, size.width, progress),
                                bottom = lerp(from.bottom, size.height, progress),
                            ),
                            cornerRadius = radius,
                        ),
                    )
                    clipPath(clip) { this@drawWithContent.drawContent() }
                }
            }
            .background(MaterialTheme.colorScheme.background)
            // Nothing underneath may be tapped through the lyrics while open; let taps through while closing.
            .then(if (open) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier)
            .testTag("dazzle_full_lyrics"),
    ) {
        backdrop()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .then(
                        if (open) {
                            Modifier.semantics {
                                contentDescription = "Close lyrics"
                                onClick {
                                    latestClose()
                                    true
                                }
                            }
                        } else {
                            Modifier
                        },
                    )
                    .pointerInput(Unit) { detectTapGestures { latestClose() } }
                    .pointerInput(Unit) {
                        val tracker = VelocityTracker()
                        var start = 1f
                        var dragged = 0f

                        fun release(velocityY: Float) {
                            val velocity = -velocityY / (heightPx * 0.7f)
                            // Where an exponential glide at this speed would come to rest.
                            val projected = expansion.value + velocity / 1000f * 0.998f / (1f - 0.998f)
                            val closing = projected < 0.6f
                            if (closing) {
                                pendingVelocity[0] = velocity
                                latestClose()
                            } else {
                                scope.launch {
                                    if (latestSnap) {
                                        expansion.snapTo(1f)
                                    } else {
                                        expansion.animateTo(
                                            targetValue = 1f,
                                            animationSpec = latestMotion.smoothSpringSpec(visibilityThreshold = 0.001f),
                                            initialVelocity = velocity,
                                        )
                                    }
                                }
                            }
                        }

                        detectVerticalDragGestures(
                            onDragStart = {
                                tracker.resetTracking()
                                pendingVelocity[0] = 0f
                                start = expansion.value
                                dragged = 0f
                            },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                tracker.addPosition(change.uptimeMillis, change.position)
                                dragged += amount
                                val next = (start - dragged / (heightPx * 0.7f)).coerceIn(0f, 1f)
                                scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { expansion.snapTo(next) }
                            },
                            onDragEnd = { release(tracker.calculateVelocity().y) },
                            onDragCancel = { release(0f) },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(38.dp)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)),
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}
