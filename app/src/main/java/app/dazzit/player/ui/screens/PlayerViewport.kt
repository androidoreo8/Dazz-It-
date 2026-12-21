package app.dazzit.player.ui.screens

import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.*
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.StitchPrimaryNavIcon
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
internal fun PlayerViewport(
    state: DazzitUiState,
    minimize: () -> Unit,
    navigate: (PrimaryNavTab) -> Unit,
    previous: () -> Unit,
    next: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val settings = state.settings
    val prefs = PlayerControls.prefs(LocalContext.current)
    val openReel = settings.playerUiStyle == PlayerUiStyle.CASSETTE &&
        settings.cassettePlayerConfig.deckLayout == CassetteDeckLayout.OPEN_REEL
    var touches by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(touches, state.isPlaying, settings.controlsFadeSeconds) {
        visible = true
        if (state.isPlaying && settings.controlsFadeSeconds > 0) {
            delay(settings.controlsFadeSeconds * 1000L)
            visible = false
        }
    }
    val back by rememberUpdatedState(previous)
    val forward by rememberUpdatedState(next)
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(openReel, state.showLyrics) {
        awaitEachGesture {
            val start = awaitFirstDown(false, PointerEventPass.Initial)
            touches++
            if (openReel && !state.showLyrics) return@awaitEachGesture
            // Give scrubbing, carousels and mechanical gestures first refusal.
            val change = awaitHorizontalTouchSlopOrCancellation(start.id) { c, _ -> c.consume() }
                ?: return@awaitEachGesture
            var dx = change.position.x - start.position.x
            if (horizontalDrag(change.id) {
                    dx += it.positionChange().x
                    it.consume()
                } && abs(dx) > 72.dp.toPx()) {
                if (playerSwipeDirection(dx) < 0) back() else forward()
            }
        }
    }) {
        Box(Modifier.fillMaxSize(), content = content)
        if (visible) {
            val target = PrimaryNavTab.entries.firstOrNull { it.name == settings.playerNavButtonTarget.name }
            val close = prefs.getInt("collapse", 0)
            val nav = prefs.getInt("shortcut", 1)
            val transport = prefs.getInt("anchor", 2)
            fun anchor(side: Int) = when (side) {
                0 -> Alignment.BottomStart
                1 -> Alignment.BottomCenter
                else -> Alignment.BottomEnd
            }
            fun position(key: String, side: Int): Modifier {
                val lift = if (side == transport || (maxWidth > maxHeight && key == "collapse"))
                    68 + prefs.getInt("bottom", 0) else 0
                val stack = if (key == "collapse" && close == nav && target != null) 52 else 0
                return Modifier.align(anchor(side)).navigationBarsPadding()
                    .padding(horizontal = if (side == 1) 0.dp else prefs.getInt(key + "Side", 12).dp)
                    .padding(bottom = (lift + stack + prefs.getInt(key + "Bottom", 12)).dp)
                    .size(48.dp)
            }
            IconButton(minimize, position("collapse", close).testTag("player_minimize")) {
                Icon(Icons.Outlined.KeyboardArrowDown, "Minimize")
            }
            if (target != null) IconButton({ navigate(target) }, position("shortcut", nav)
                .semantics { contentDescription = "Open " + target.label }.testTag("home_nav_button")) {
                StitchPrimaryNavIcon(target, MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(28.dp))
            }
        }
    }
}

internal fun playerSwipeDirection(dx: Float) = dx.compareTo(0f)
