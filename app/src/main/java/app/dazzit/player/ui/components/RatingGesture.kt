package app.dazzit.player.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.LocalUnlockFirst
import app.dazzit.player.ui.screens.LocalStudioPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val LocalRatingWindow = compositionLocalOf<RatingWindow?> { null }

private fun LibraryTrack?.ratingKey() = this?.takeUnless { it.isReferenceTone }
    ?.let { StarRatingsStore.trackKey(it) }?.takeIf { it.isNotEmpty() }

@Composable
internal fun rememberRatingWindow(track: LibraryTrack?, vm: DazzitViewModel): RatingWindow {
    val context = LocalContext.current.applicationContext
    val config = LocalConfiguration.current
    val density = LocalDensity.current.density
    val haptic = LocalHapticFeedback.current
    val root = remember { RatingAnchor() }
    var ready by remember(context) { mutableStateOf(false) }
    LaunchedEffect(context) {
        withContext(Dispatchers.IO) { StarRatingsStore.ensureLoaded(context) }
        ready = true
    }
    val key = if (ready) track.ratingKey() else null
    return remember(key, config.orientation, config.screenWidthDp, config.screenHeightDp, density, vm, haptic) {
        RatingWindow(key, root, density, { vm.uiState.value.activeTrack.ratingKey() == key }, { value ->
            if (key != null) StarRatingsStore.setRating(context, key, value)
            vm.playInterfaceSound(InterfaceSound.CONFIRM)
        }) { strong ->
            haptic.performHapticFeedback(if (strong) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
        }
    }
}

internal class RatingWindow(
    val key: String?,
    val root: RatingAnchor,
    private val density: Float,
    private val current: () -> Boolean,
    private val save: (Float) -> Unit,
    private val tick: (Boolean) -> Unit,
) {
    var session by mutableStateOf<RatingSession?>(null)

    fun open(button: LayoutCoordinates?, held: Boolean): RatingSession? {
        val id = key ?: return null
        val window = root.coords?.takeIf { it.isAttached } ?: return null
        val source = button?.takeIf { it.isAttached } ?: return null
        if (!current()) return null
        val center = Offset(source.size.width / 2f, source.size.height / 2f)
        val origin = window.localPositionOf(source, center)
        tick(true)
        return RatingSession(origin, window.size, density, StarRatingsStore.ratingOf(id), held, tick) {
            if (current()) save(it)
        }.also { session = it }
    }
}

internal class RatingAnchor {
    var coords: LayoutCoordinates? = null
}

/** Observe before tap and drag recognizers. Only a completed hold takes the remaining events. */
internal fun Modifier.rateSongOnHold(enabled: Boolean = true): Modifier = composed {
    if (!enabled || LocalStudioPreview.current != null) return@composed this
    val window by rememberUpdatedState(LocalRatingWindow.current)
    val unlock = LocalUnlockFirst.current
    val anchor = remember { RatingAnchor() }
    fun open(held: Boolean): RatingSession? {
        if (window?.key == null) return null
        if (unlock != null) {
            unlock()
            return null
        }
        return window?.open(anchor.coords, held)
    }
    this.onGloballyPositioned { anchor.coords = it }
        .semantics(mergeDescendants = true) {
            if (window?.key != null) {
                customActions = listOf(CustomAccessibilityAction("Rate song") { open(false) != null || unlock != null })
            }
        }
        .pointerInput(unlock) {
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                val owner = window
                val cancelled = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    var waiting = true
                    while (waiting) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull()
                        waiting = change != null && change.id == down.id && change.pressed &&
                            !change.isConsumed && (change.position - down.position).getDistance() <= viewConfiguration.touchSlop
                    }
                    true
                }
                if (cancelled == true) return@awaitEachGesture
                val session = if (owner === window) open(true) else null
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                            ?: break
                        if (change.isConsumed) break
                        change.consume()
                        val button = anchor.coords
                        val root = owner?.root?.coords
                        if (session == null || owner !== window || root?.isAttached != true || button?.isAttached != true) {
                            if (!change.pressed) break
                            continue
                        }
                        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop || session.selecting) {
                            session.move(root.localPositionOf(button, change.position))
                        }
                        if (!change.pressed) {
                            session.release()
                            break
                        }
                    }
                } finally {
                    if (session?.touching == true) session.dismiss()
                }
            }
        }
}
