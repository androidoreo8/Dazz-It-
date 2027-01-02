package app.dazzit.player.ui.tv

import android.view.KeyEvent
import android.webkit.WebView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.HigType

/** Hosted inside TvSafeArea. Only the existing provider screen owns navigation and sign-in. */
@Composable
internal fun TvLoginBar(
    view: WebView?, host: String, failed: Boolean, close: () -> Unit, open: () -> Unit, complete: () -> Unit,
) {
    val entry = remember { FocusRequester() }
    fun enter() { view?.requestFocus() }
    DisposableEffect(view) {
        view?.apply {
            isFocusable = true
            isFocusableInTouchMode = true
            settings.textZoom = 135
            setOnKeyListener { _, code, event ->
                // A held Up also escapes a provider that consumes every directional key.
                if (code == KeyEvent.KEYCODE_DPAD_UP && event.action == KeyEvent.ACTION_DOWN &&
                    (!canScrollVertically(-1) || event.repeatCount >= 4)) {
                    entry.requestFocus()
                    true
                } else false
            }
        }
        onDispose { view?.setOnKeyListener(null) }
    }
    LaunchedEffect(view) { if (view != null) entry.requestFocus() }
    Row(
        Modifier.fillMaxWidth().padding(8.dp).onPreviewKeyEvent {
            val key = it.nativeKeyEvent
            if (key.keyCode != KeyEvent.KEYCODE_DPAD_DOWN) false else {
                if (key.action == KeyEvent.ACTION_DOWN) enter()
                true
            }
        },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TvButton("Close", click = close)
        Text(host, Modifier.weight(1f), style = HigType.title3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        TvButton("Sign in", Modifier.focusRequester(entry), ::enter)
        TvButton("Open player", click = open)
        TvButton("Complete", click = complete)
    }
    if (failed) Text("Sign in and open the player first", style = HigType.title3)
}

@Composable
internal fun Modifier.tvWebFocus(): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this.onFocusChanged { focused = it.hasFocus }
        .then(if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary).padding(3.dp) else Modifier.padding(3.dp))
}
