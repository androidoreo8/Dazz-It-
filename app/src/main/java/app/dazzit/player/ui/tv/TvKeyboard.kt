package app.dazzit.player.ui.tv

import androidx.activity.compose.BackHandler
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
    var value by remember { mutableStateOf(field.text) }
    fun submit() {
        keyboard?.hide()
        close()
        field.set(value.trim())
        field.done()
    }
    BackHandler { keyboard?.hide(); close() }
    Row(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value, { value = it.take(160) }, Modifier.weight(1f).focusRequester(requester),
            label = { Text(tvLabel(title)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
        )
        TextButton(onClick = ::submit) { Text("Done") }
    }
    LaunchedEffect(Unit) {
        requester.requestFocus()
        keyboard?.show()
    }
}
