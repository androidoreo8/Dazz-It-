package app.dazzit.player.ui.wheel

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.dap.Action
import app.dazzit.player.dap.LetterPicker
import app.dazzit.player.dap.WheelAccel
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigOverlayDialog
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.theme.LocalUiSizeMode
import app.dazzit.player.ui.theme.ProvideDazzitUiScale
import app.dazzit.player.ui.theme.contrastingInk

/** The letter picker for any text field. [bind] hands it every key while it is open. */
@Composable
internal fun WheelTextDialog(field: WheelText, bind: (((Action) -> Boolean)?) -> Unit, close: () -> Unit) {
    var picker by remember(field) { mutableStateOf(LetterPicker(field.text)) }
    val accel = remember(field) { WheelAccel() }
    fun change(next: LetterPicker) {
        if (next.text != picker.text) field.set(next.text)
        picker = next
    }
    fun finish() {
        close()
        field.done()
    }
    fun press() {
        val next = picker.press()
        if (next == null) finish() else change(next)
    }
    val uiSizeMode = LocalUiSizeMode.current
    HigOverlayDialog(onDismissRequest = close) {
        ProvideDazzitUiScale(uiSizeMode) {
        DisposableEffect(field) {
            bind { action ->
                when (action) {
                    Action.EARLIER -> change(picker.turn(-accel.record(SystemClock.uptimeMillis(), -1)))
                    Action.LATER -> change(picker.turn(accel.record(SystemClock.uptimeMillis(), 1)))
                    Action.SELECT, Action.PLAY_SELECT -> press()
                    Action.PREVIOUS -> change(picker.delete())
                    Action.NEXT -> change(picker.space())
                    Action.ITEM_MENU -> finish()
                    Action.BACK, Action.PLAYER_HOME -> close()
                    else -> Unit
                }
                true
            }
            onDispose { bind(null) }
        }
        val accent = MaterialTheme.colorScheme.primary
        val ink = MaterialTheme.colorScheme.onSurface
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val typed = if (field.secret) "•".repeat(picker.text.length) else picker.text
            Text(typed + "▏", style = HigType.title3, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                for (offset in -2..2) {
                    val at = (picker.cursor + offset).mod(LetterPicker.KEYS.size)
                    val here = offset == 0
                    Box(
                        Modifier.weight(if (here) 1.6f else 1f).height(56.dp)
                            .clip(ContinuousRoundedShape(HigRadius.control))
                            .then(if (here) Modifier.background(accent) else Modifier)
                            .clickable {
                                change(picker.copy(cursor = at))
                                press()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val label = picker.shown(at)
                        Text(
                            label,
                            style = if (label.length > 1) HigType.footnote else HigType.title2,
                            color = if (here) contrastingInk(accent) else ink,
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(
                "Previous deletes, Next adds a space, hold Play when done.",
                style = HigType.caption1, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        }
    }
}
