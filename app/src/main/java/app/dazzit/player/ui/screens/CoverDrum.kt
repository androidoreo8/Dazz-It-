package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.allowsPlayback
import app.dazzit.player.ui.components.ArtworkVideoLayer
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.nextTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val STEP_DEG = 50f
private const val SIDES = 2

/** Which song sits where on the drum. The middle moves up by one for the next song and down for the previous. */
internal data class DrumFace(val middle: Int, val song: LibraryTrack?, val before: List<LibraryTrack> = emptyList()) {
    fun turnTo(next: LibraryTrack?): DrumFace = when {
        next?.id == song?.id -> copy(song = next)
        next != null && before.lastOrNull()?.id == next.id -> DrumFace(middle - 1, next, before.dropLast(1))
        else -> DrumFace(middle + 1, next, (before + listOfNotNull(song)).takeLast(SIDES + 1))
    }

    fun at(slot: Int, after: List<LibraryTrack>): LibraryTrack? = when {
        slot == middle -> song
        slot > middle -> after.getOrNull(slot - middle - 1)
        else -> before.getOrNull(before.size - (middle - slot))
    }
}

/** What a skip would play, when that is already decided. */
internal fun DazzitUiState.songsAhead(): List<LibraryTrack> {
    val next = nextTrack(this, manual = true)?.track ?: return emptyList()
    return (listOf(next) + upNextQueue.filter { it.id != next.id && allowsPlayback(it) }).take(SIDES + 1)
}

/**
 * Covers on a drum. Each tilts back and dims as it rolls away from the middle.
 * A sideways swipe skips like on every other player, and the drum follows the finger.
 */
@Composable
internal fun CoverDrumStage(
    uiState: DazzitUiState,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config = uiState.settings.defaultPlayerConfig
    val motion = LocalDazzitMotion.current
    val still = !motion.enabled || LocalDeepPerformanceMode.current
    val song = uiState.activeTrack
    var face by remember { mutableStateOf(DrumFace(0, song)) }
    if (face.song != song) face = face.turnTo(song)
    val ahead = remember(song?.id, uiState.upNextQueue, uiState.playbackMode, uiState.queue) { uiState.songsAhead() }
    val roll = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(face.middle, still) {
        if (still) roll.snapTo(face.middle.toFloat()) else roll.animateTo(face.middle.toFloat(), motion.smoothSpringSpec())
    }
    val latestNext by rememberUpdatedState(onSkipNext)
    val latestPrevious by rememberUpdatedState(onSkipPrevious)
    val latestAhead by rememberUpdatedState(ahead)

    BoxWithConstraints(
        modifier
            .pointerInput(still) {
                val speed = VelocityTracker()
                var start = 0f
                var drag = 0f
                fun settle() {
                    scope.launch { roll.animateTo(face.middle.toFloat(), motion.smoothSpringSpec()) }
                }
                detectHorizontalDragGestures(
                    onDragStart = {
                        speed.resetTracking()
                        start = roll.value
                        drag = 0f
                    },
                    onDragCancel = { settle() },
                    onDragEnd = {
                        val flick = speed.calculateVelocity().x
                        val way = when {
                            drag < -72f || flick < -900f && drag < 0f -> 1
                            drag > 72f || flick > 900f && drag > 0f -> -1
                            else -> 0
                        }
                        val from = face.middle
                        if (way == 1) latestNext() else if (way == -1) latestPrevious()
                        if (way == 0 || still || face.middle != from) settle() else scope.launch {
                            // Roll on at once. If the song does not change after all, roll back.
                            val known = if (way == 1) latestAhead.isNotEmpty() else face.before.isNotEmpty()
                            if (known) {
                                roll.animateTo(from + way.toFloat(), motion.smoothSpringSpec(), -flick / size.width.coerceAtLeast(1))
                                delay(1_500)
                            }
                            if (face.middle == from) roll.animateTo(from.toFloat(), motion.smoothSpringSpec())
                        }
                    },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        speed.addPosition(change.uptimeMillis, change.position)
                        drag += amount
                        if (!still) {
                            val wanted = start - drag / (size.width * .6f).coerceAtLeast(1f)
                            val low = face.middle - if (face.before.isEmpty()) .18f else 1f
                            val high = face.middle + if (latestAhead.isEmpty()) .18f else 1f
                            scope.launch { roll.snapTo(wanted.coerceIn(low, high)) }
                        }
                    },
                )
            }
            .testTag("cover_drum"),
        contentAlignment = Alignment.Center,
    ) {
        val side = minOf(maxWidth * .9f, maxHeight * .66f) * (config.uiSize / .75f).coerceIn(.7f, 1.1f) *
            (config.artworkScale * config.uiScale).coerceIn(.6f, 1.1f)
        val shape = RoundedCornerShape(config.artworkCornerDp.dp)
        for (slot in face.middle - SIDES..face.middle + SIDES) key(slot) {
            val cover = face.at(slot, ahead)
            if (cover != null) Box(
                Modifier.size(side)
                    .zIndex(-abs(slot - face.middle).toFloat())
                    .graphicsLayer {
                        val turn = (slot - roll.value) * STEP_DEG
                        val rad = Math.toRadians(turn.toDouble()).toFloat()
                        cameraDistance = 10f * density
                        translationY = sin(rad) * size.height * .74f
                        rotationX = -turn
                        scaleX = 1f - (1f - cos(rad)) * .28f
                        scaleY = scaleX
                        // Gone before it would show its back.
                        alpha = ((92f - abs(turn)) / 22f).coerceIn(0f, 1f)
                    }
                    .clip(shape)
                    .background(Color.Black)
                    .drawWithContent {
                        drawContent()
                        val away = abs(slot - roll.value)
                        if (away > .01f) drawRect(Color.Black, alpha = (away * .55f).coerceAtMost(.8f))
                    },
            ) {
                StitchTrackArtwork(
                    uri = cover.uri,
                    contentDescription = if (slot == face.middle) cover.title else null,
                    modifier = Modifier.fillMaxSize(),
                    maxDimPx = if (slot == face.middle) 0 else 720,
                    coverUrl = cover.coverUrl,
                )
                if (slot == face.middle) ArtworkVideoLayer(corner = config.artworkCornerDp.dp)
            }
        }
    }
}
