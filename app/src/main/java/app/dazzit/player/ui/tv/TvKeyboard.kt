package app.dazzit.player.ui.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import app.dazzit.player.ui.wheel.WheelText

@Composable
internal fun TvKeyboard(field: WheelText, title: String, close: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val requester = remember { FocusRequester() }
    val done = remember { FocusRequester() }
    var value by remember(field) { mutableStateOf(TextFieldValue(field.text, TextRange(field.text.length))) }
    fun submit() {
        keyboard?.hide()
        close()
        field.set(value.text.trim())
        field.done()
    }
    BackHandler { keyboard?.hide(); close() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(
            value, { value = it.copy(text = it.text.take(160)) },
            Modifier.weight(1f).focusRequester(requester).onPreviewKeyEvent {
                val key = it.nativeKeyEvent
                val leave = key.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                    (key.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && value.selection.collapsed &&
                        value.selection.end == value.text.length)
                if (leave && key.action == KeyEvent.ACTION_DOWN) {
                    keyboard?.hide()
                    done.requestFocus()
                }
                leave
            },
            textStyle = HigType.title1,
            label = { Text(tvLabel(title), style = HigType.title3) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
        )
        TvButton("Done", Modifier.focusRequester(done), ::submit)
    }
    LaunchedEffect(Unit) {
        requester.requestFocus()
        keyboard?.show()
    }
}

@Composable
internal fun TvButton(label: String, modifier: Modifier = Modifier, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val shape = ContinuousRoundedShape(HigRadius.control)
    TextButton(
        onClick = click,
        shape = shape,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.heightIn(min = 52.dp)
            .then(if (focused) Modifier.background(colors.primary, shape)
                .border(2.dp, colors.onSurface, shape) else Modifier),
    ) {
        Text(label, style = HigType.title2, color = if (focused) colors.onPrimary else colors.onSurface)
    }
}
