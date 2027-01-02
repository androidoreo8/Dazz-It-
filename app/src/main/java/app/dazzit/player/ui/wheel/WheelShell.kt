package app.dazzit.player.ui.wheel

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.ui.components.rateSongOnHold
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.dap.Action
import app.dazzit.player.dap.WHEEL_HINT_SEEN
import app.dazzit.player.dap.dapPrefs
import app.dazzit.player.dap.nextLetterJumpIndex
import app.dazzit.player.dap.restoreIndex
import app.dazzit.player.dap.scrollTarget
import app.dazzit.player.dap.shouldUseLetterJumpBurst
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.components.DrawTrigger
import app.dazzit.player.ui.components.drawOrigin
import app.dazzit.player.ui.components.openDazzDraw
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.components.LocalAppUiShell
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.stableItemKeys
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.theme.ProvideDazzitUiScale
import app.dazzit.player.ui.theme.contrastingInk
import kotlinx.coroutines.delay

private val ROW = 48.dp

/** The shape and type of whichever shell look is chosen. Colours and finish come from the theme. */
private class WheelLook(val shape: androidx.compose.ui.graphics.Shape, val mono: Boolean) {
    fun type(style: TextStyle): TextStyle = if (mono) style.copy(fontFamily = FontFamily.Monospace) else style
}

@Composable
private fun rememberWheelLook(): WheelLook {
    val shell = LocalAppUiShell.current
    return remember(shell) {
        when (shell) {
            AppUiShell.OBBY -> WheelLook(CircleShape, false)
            AppUiShell.PIXEL -> WheelLook(RoundedCornerShape(2.dp), true)
            else -> WheelLook(ContinuousRoundedShape(HigRadius.group), false)
        }
    }
}

/** The list presentation of the app: one highlighted row, moved by the wheel. */
@Composable
internal fun WheelShell(ui: DazzitUiState, vm: DazzitViewModel, host: WheelHost) {
    val state = host.state
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val prefs = context.dapPrefs()
        if (!prefs.getBoolean(WHEEL_HINT_SEEN, false)) {
            prefs.edit().putBoolean(WHEEL_HINT_SEEN, true).apply()
            state.push(WheelPage(WheelKind.HELP, "Buttons"))
        }
    }
    // The touch back gesture walks the list levels too.
    BackHandler(enabled = state.stack.size > 1) { state.pop() }
    val page = state.stack.last()
    val look = rememberWheelLook()
    ProvideDazzitUiScale {
        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp)) {
                key(page) { WheelPageView(page, ui, vm, host, look, Modifier.weight(1f)) }
                MiniLine(ui, look, host.openPlayer)
            }
            state.letter?.let { letter ->
                LaunchedEffect(letter) {
                    delay(700L)
                    state.letter = null
                }
                val accent = MaterialTheme.colorScheme.primary
                Box(
                    Modifier.align(Alignment.Center).size(112.dp).background(accent, look.shape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(letter.toString(), style = look.type(HigType.largeTitle).copy(fontSize = 64.sp, lineHeight = 72.sp),
                        color = contrastingInk(accent))
                }
            }
        }
    }
}

@Composable
private fun WheelPageView(
    page: WheelPage, ui: DazzitUiState, vm: DazzitViewModel, host: WheelHost, look: WheelLook, modifier: Modifier,
) {
    val state = host.state
    val built = wheelRows(page, ui, vm, host)
    val rows = built.orEmpty()
    val keys = remember(rows) { stableItemKeys(rows, "w") { it.key } }
    val letters = remember(rows) { rows.map { it.letter ?: ' ' } }
    val index = restoreIndex(keys, page.key, page.index)
    SideEffect {
        // An empty reload must not forget where the highlight was.
        if (keys.isNotEmpty()) {
            page.index = index
            page.key = keys[index]
        }
    }

    val latestRows by rememberUpdatedState(rows)
    val latestKeys by rememberUpdatedState(keys)
    val latestLetters by rememberUpdatedState(letters)
    val handler = remember(page) {
        fun at() = restoreIndex(latestKeys, page.key, page.index)
        fun move(turn: Int) {
            if (latestKeys.isEmpty()) return
            val from = at()
            val steps = state.accel.record(SystemClock.uptimeMillis(), turn)
            val lettered = state.accel.lettering && latestLetters[from] != ' ' &&
                shouldUseLetterJumpBurst(latestLetters.size)
            val jump = if (lettered) nextLetterJumpIndex(latestLetters, from, turn) else null
            val to = jump ?: (from + turn * steps).coerceIn(0, latestKeys.lastIndex)
            if (jump != null) state.letter = latestLetters[jump]
            page.index = to
            page.key = latestKeys[to]
        }
        val handle: (Action) -> Boolean = handle@{ action ->
            // A page opened by this burst takes keys once it is drawn.
            if (state.stack.last() !== page) return@handle action == Action.EARLIER || action == Action.LATER
            when (action) {
                Action.EARLIER -> { move(-1); true }
                Action.LATER -> { move(1); true }
                Action.SELECT, Action.PLAY_SELECT -> { latestRows.getOrNull(at())?.open?.invoke(); true }
                Action.ITEM_MENU -> {
                    val menu = latestRows.getOrNull(at())?.menu
                    if (menu != null) menu()
                    else if (page.kind != WheelKind.ACTIONS) state.push(WheelPage(WheelKind.ACTIONS, "Menu"))
                    true
                }
                Action.BACK -> state.pop()
                else -> false
            }
        }
        handle
    }
    DisposableEffect(handler) {
        state.handler = handler
        onDispose { if (state.handler === handler) state.handler = null }
    }

    Column(modifier) {
        val title = look.type(HigType.headline)
        NavigationGlass(Modifier.fillMaxWidth(), look.shape, coverTinted = true) {
            Row(
                Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.stack.size > 1) Icon(
                    Icons.Outlined.ChevronLeft, "Back",
                    Modifier.size(44.dp).focusProperties { canFocus = false }.clickable { state.pop() }.padding(10.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(page.title, style = title, color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 6.dp))
                if (rows.isNotEmpty()) Text("${index + 1} of ${rows.size}", style = look.type(HigType.caption1),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(4.dp))
        if (rows.isEmpty()) {
            Text(if (built == null) "Loading" else "Nothing here", style = look.type(HigType.body),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
            // Larger system text gets taller rows.
            val rowHeight = ROW * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val visible = (maxHeight / rowHeight).toInt()
            LaunchedEffect(index, visible, rows.size) {
                val list = page.list
                scrollTarget(index, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, visible)
                    ?.let { list.scrollToItem(it) }
            }
            LazyColumn(Modifier.fillMaxSize(), state = page.list) {
                itemsIndexed(rows, key = { at, _ -> keys[at] }) { at, row ->
                    WheelRowView(row, at == index, look, rowHeight) {
                        page.index = at
                        page.key = keys[at]
                        row.open()
                    }
                }
            }
        }
    }
}

@Composable
private fun WheelRowView(
    row: WheelRow, focused: Boolean, look: WheelLook, height: androidx.compose.ui.unit.Dp, click: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val ink = if (focused) contrastingInk(accent) else MaterialTheme.colorScheme.onSurface
    val faint = if (focused) ink.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().height(height).clip(look.shape)
            .then(if (focused) Modifier.background(accent) else Modifier)
            // The wheel keeps its own highlight, so these rows never take Compose focus.
            .focusProperties { canFocus = false }
            .then(if (row.menu is DrawTrigger) Modifier.drawOrigin(row.menu)
                .higPressable(onClick = click, onLongClickLabel = "Dazz Draw", onLongClick = row.menu)
                else Modifier.clickable(onClick = click))
            .semantics { selected = focused }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val track = row.track
        if (track != null) {
            StitchTrackArtwork(
                uri = track.uri, contentDescription = null,
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)),
                maxDimPx = 96, coverUrl = track.coverUrl,
            )
        } else row.icon?.let { Icon(it, null, Modifier.size(22.dp), tint = if (focused) ink else accent) }
        Column(Modifier.weight(1f)) {
            Text(row.title, style = look.type(HigType.callout), color = ink, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (row.subtitle.isNotEmpty()) Text(row.subtitle, style = look.type(HigType.caption1), color = faint,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What is playing, in one still line. */
@Composable
private fun MiniLine(ui: DazzitUiState, look: WheelLook, open: () -> Unit) {
    val track = ui.activeTrack ?: return
    val draw = openDazzDraw(app.dazzit.player.ui.screens.DrawSource.Strip)
    Spacer(Modifier.height(4.dp))
    NavigationGlass(Modifier.fillMaxWidth(), look.shape, coverTinted = true) {
        Row(
            Modifier.fillMaxWidth().height(44.dp).focusProperties { canFocus = false }
                .clickable(onClick = open).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(if (ui.isPlaying) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                if (ui.isPlaying) "Playing" else "Paused", Modifier.size(18.dp).rateSongOnHold(),
                tint = MaterialTheme.colorScheme.primary)
            // Leave the transport icon's long press to ratings.
            Box(Modifier.weight(1f).fillMaxHeight().focusProperties { canFocus = false }
                .drawOrigin(draw).higPressable(onClick = open, onLongClickLabel = "Dazz Draw", onLongClick = draw)
                .semantics { contentDescription = "Now Playing" }, contentAlignment = Alignment.CenterStart) {
                Text("${track.title}  ${track.artist}", style = look.type(HigType.footnote),
                    color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
