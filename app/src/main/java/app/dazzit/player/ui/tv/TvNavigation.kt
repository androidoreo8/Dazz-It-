package app.dazzit.player.ui.tv

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import app.dazzit.player.ui.components.systemMotionOff
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.dap.restoreIndex
import app.dazzit.player.ui.components.stableItemKeys
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.wheel.*
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull

internal fun Context.isTelevision(): Boolean =
    getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

internal fun Intent.isTvLauncherStart() = action == Intent.ACTION_MAIN &&
    (hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) || hasCategory(Intent.CATEGORY_LAUNCHER))

// Both playback PendingIntents use SINGLE_TOP. A bare explicit launch can also have no action.
internal fun Intent.isTvSessionStart() = action == null && data == null &&
    flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0

@Composable
internal fun RestoreTvFocus(requester: FocusRequester) {
    val window = LocalWindowInfo.current
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(requester) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    LaunchedEffect(requester, resumed, window.isWindowFocused) {
        if (resumed) {
            // Let the outgoing focus target detach before requesting on the incoming page.
            withFrameNanos { }
            requester.requestFocus()
        }
    }
}

private val privateLink = Regex("""(?i)(?:[a-z][a-z0-9+.-]*://|[?&](?:token|sig|signature|key|auth)=)""")

/** A missing tag can fall back to a stream locator. Never render it as a label. */
internal fun tvLabel(value: String): String =
    if (privateLink.containsMatchIn(value)) "Unavailable" else value

@Composable
internal fun TvNavigation(state: WheelShellState, content: @Composable (WheelPage) -> Unit) {
    BackHandler(enabled = state.stack.size > 1) { state.pop() }
    val page = state.stack.last()
    key(page) { content(page) }
}

/** One key target, like the wheel shell. A recycled row cannot take focus with it. */
@Composable
internal fun TvList(
    page: WheelPage,
    rows: List<WheelRow>,
    modifier: Modifier = Modifier,
    horizontal: ((WheelRow, Boolean, Int) -> Unit)? = null,
    itemContent: (@Composable (Int, Boolean) -> Unit)? = null,
    preview: @Composable RowScope.(WheelRow) -> Unit,
) {
    if (rows.isEmpty()) return
    val keys = remember(rows) { stableItemKeys(rows, "tv") { it.key } }
    val index = restoreIndex(keys, page.key, page.index)
    SideEffect {
        page.index = index
        page.key = keys[index]
    }
    val state = page.list
    val requester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var hold by remember { mutableStateOf<Job?>(null) }
    var pressed by remember { mutableStateOf<String?>(null) }
    var pressedAt by remember { mutableLongStateOf(0L) }
    val holdTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    fun cancelPress() {
        hold?.cancel()
        pressed = null
    }
    RestoreTvFocus(requester)
    LaunchedEffect(keys[index]) { if (pressed != keys[index]) cancelPress() }
    LaunchedEffect(index, rows.size, state) {
        // Also respond to a changed row height (new metadata) or a resized window.
        snapshotFlow {
            val layout = state.layoutInfo
            val visible = layout.visibleItemsInfo
            val item = visible.firstOrNull { it.index == index }
            when {
                layout.totalItemsCount <= index || visible.isEmpty() -> null
                item != null && item.offset >= 0 && item.offset + item.size <= layout.viewportEndOffset -> null
                index <= state.firstVisibleItemIndex -> index
                else -> {
                    val count = visible.count { it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset }
                    (index - count + 1).coerceIn(state.firstVisibleItemIndex + 1, index)
                }
            }
        }.filterNotNull().collect { state.scrollToItem(it) }
    }
    Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        preview(rows[index])
        LazyColumn(
            state = state,
            userScrollEnabled = false,
            modifier = Modifier.weight(1f).fillMaxHeight().testTag("tv_list")
                .focusRequester(requester)
                .onFocusChanged { if (!it.hasFocus) cancelPress() }
                .onPreviewKeyEvent { event ->
                    val key = event.nativeKeyEvent
                    val down = key.action == KeyEvent.ACTION_DOWN
                    val at = restoreIndex(keys, page.key, page.index)
                    val row = rows[at]
                    when (key.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (down) {
                            cancelPress()
                            val step = if (key.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                            page.index = (at + step).coerceIn(rows.indices)
                            page.key = keys[page.index]
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) {
                            cancelPress()
                            horizontal?.invoke(row, key.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT, key.repeatCount)
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                        KeyEvent.KEYCODE_BUTTON_A -> {
                            if (down && key.repeatCount == 0) {
                                cancelPress()
                                pressed = keys[at]
                                pressedAt = SystemClock.uptimeMillis()
                                row.menu?.let { menu ->
                                    // Start timing on key-down, independent of the next Compose frame.
                                    hold = scope.launch(Dispatchers.Main.immediate) {
                                        delay(holdTimeout)
                                        if (pressed == keys[at] && page.key == keys[at]) {
                                            pressed = null
                                            menu()
                                        }
                                    }
                                }
                            } else if (key.action == KeyEvent.ACTION_UP) {
                                val released = !key.isCanceled && pressed == keys[at]
                                // Input may beat the timeout callback on a busy TV. Commit only once.
                                val held = SystemClock.uptimeMillis() - pressedAt >= holdTimeout
                                cancelPress()
                                if (released) {
                                    if (held && row.menu != null) row.menu.invoke() else row.open()
                                }
                            }
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }.focusable(),
        ) {
            items(rows.size, key = { keys[it] }) { i ->
                if (itemContent == null) TvOption(rows[i], i == index) else itemContent(i, i == index)
            }
        }
    }
}

@Composable
internal fun Modifier.tvFocus(row: WheelRow, active: Boolean): Modifier {
    val colors = rememberHigColors()
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current && !systemMotionOff()
    val scale by animateFloatAsState(
        if (active && animate) 1.018f else 1f,
        animationSpec = if (animate) motion.microSpringSpec() else snap(),
        label = "TV focus",
    )
    val shape = ContinuousRoundedShape(HigRadius.group)
    return graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (active) Modifier.background(colors.accent.copy(alpha = .16f), shape)
            .border(3.dp, colors.accent, shape) else Modifier)
        .semantics(mergeDescendants = true) {
            selected = active
            onClick { row.open(); true }
            row.menu?.let { menu -> onLongClick { menu(); true } }
        }
}

@Composable
private fun TvOption(row: WheelRow, active: Boolean) {
    val colors = rememberHigColors()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
            .tvFocus(row, active).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        row.track?.let { TvCover(it, Modifier.size(60.dp), 128) }
        Column(Modifier.weight(1f)) {
            Text(tvLabel(row.title), style = HigType.title2, color = colors.label,
                softWrap = false, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (row.subtitle.isNotBlank()) {
                Text(tvLabel(row.subtitle), style = HigType.title3, color = colors.secondaryLabel,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (active && row.menu != null) Text("Hold OK", style = HigType.headline, color = colors.accent)
    }
}
