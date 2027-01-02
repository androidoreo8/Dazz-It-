package app.dazzit.player.ui.tv

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.KeyEvent
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.dap.restoreIndex
import app.dazzit.player.ui.components.stableItemKeys
import app.dazzit.player.ui.wheel.*
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

internal fun Context.isTelevision(): Boolean =
    getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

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
    seek: ((Boolean, Int) -> Unit)? = null,
    preview: @Composable RowScope.(WheelRow) -> Unit,
) {
    if (rows.isEmpty()) return
    val keys = remember(rows) { stableItemKeys(rows, "tv") { it.key } }
    val index = restoreIndex(keys, page.key, page.index)
    val state = page.list
    val requester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var hold by remember { mutableStateOf<Job?>(null) }
    var pressed by remember { mutableStateOf<String?>(null) }
    fun cancelPress() {
        hold?.cancel()
        pressed = null
    }
    LaunchedEffect(Unit) { requester.requestFocus() }
    LaunchedEffect(index, rows.size) {
        val layout = state.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null || item.offset < 0 || item.offset + item.size > layout.viewportEndOffset) {
            val count = layout.visibleItemsInfo.count { it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset }
            val first = if (index <= state.firstVisibleItemIndex) index else (index - count + 1).coerceIn(0, index)
            state.scrollToItem(first)
            val visible = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
            if (visible == null || visible.offset + visible.size > state.layoutInfo.viewportEndOffset) {
                state.scrollToItem(index)
            }
        }
    }
    Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        preview(rows[index])
        LazyColumn(
            state = state,
            userScrollEnabled = false,
            modifier = Modifier.weight(1f).fillMaxHeight()
                .focusRequester(requester)
                .onFocusChanged { if (!it.hasFocus) cancelPress() }
                .onPreviewKeyEvent { event ->
                    val key = event.nativeKeyEvent
                    val down = key.action == KeyEvent.ACTION_DOWN
                    val row = rows[index]
                    when (key.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (down) {
                            cancelPress()
                            val step = if (key.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                            page.index = (restoreIndex(keys, page.key, page.index) + step).coerceIn(rows.indices)
                            page.key = keys[page.index]
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) {
                            seek?.invoke(key.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT, key.repeatCount)
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                        KeyEvent.KEYCODE_BUTTON_A -> {
                            if (down && key.repeatCount == 0) {
                                cancelPress()
                                pressed = keys[index]
                                row.menu?.let { menu ->
                                    hold = scope.launch {
                                        delay(ViewConfiguration.getLongPressTimeout().toLong())
                                        pressed = null
                                        menu()
                                    }
                                }
                            } else if (key.action == KeyEvent.ACTION_UP) {
                                val click = !key.isCanceled && pressed == keys[index]
                                cancelPress()
                                if (click) row.open()
                            }
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }.focusable(),
        ) {
            items(rows.size, key = { keys[it] }) { i ->
                TvOption(rows[i], i == index)
            }
        }
    }
}

@Composable
private fun TvOption(row: WheelRow, active: Boolean) {
    val colors = rememberHigColors()
    val motion = LocalDazzitMotion.current
    val scale by animateFloatAsState(
        if (active && motion.enabled) 1.018f else 1f,
        animationSpec = motion.microSpringSpec(), label = "TV focus",
    )
    val shape = ContinuousRoundedShape(HigRadius.group)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (active) Modifier.background(colors.accent.copy(alpha = 0.16f), shape)
                .border(3.dp, colors.accent, shape) else Modifier)
            .semantics(mergeDescendants = true) {
                selected = active
                onClick { row.open(); true }
                row.menu?.let { menu -> onLongClick { menu(); true } }
            }
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(row.title, style = HigType.title2, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (row.subtitle.isNotBlank()) {
            Text(row.subtitle, style = HigType.body, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
