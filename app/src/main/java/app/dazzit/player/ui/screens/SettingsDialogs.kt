package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.formatFadeSeconds
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle

enum class GestureSlot {
    PLAY_UP,
    PLAY_DOWN,
    MODE_LEFT,
    MODE_RIGHT,
}

enum class FadeTimerSlot(val title: String, val defaultSeconds: Int) {
    CONTROLS("Controls Fade", 5),
    TEXT("Track Text Fade", 5),
    HUD("Status HUD Fade", 2),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GesturePickerSheet(
    slot: GestureSlot,
    uiState: DazzitUiState,
    onSelectPlaySwipeUp: (PlaySwipeAction) -> Unit,
    onSelectPlaySwipeDown: (PlaySwipeAction) -> Unit,
    onSelectModeSwipeLeft: (ModeSwipeAction) -> Unit,
    onSelectModeSwipeRight: (ModeSwipeAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetTitle = when (slot) {
        GestureSlot.PLAY_UP -> "Play · Up"
        GestureSlot.PLAY_DOWN -> "Play · Down"
        GestureSlot.MODE_LEFT -> "Mode · Left"
        GestureSlot.MODE_RIGHT -> "Mode · Right"
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = sheetTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            if (slot == GestureSlot.PLAY_UP || slot == GestureSlot.PLAY_DOWN) {
                val isUp = slot == GestureSlot.PLAY_UP
                val currentAction = if (isUp) {
                    uiState.settings.playSwipeUpAction
                } else {
                    uiState.settings.playSwipeDownAction
                }
                PlaySwipeAction.entries.forEach { action ->
                    GestureOptionRow(
                        title = action.title,
                        selected = action == currentAction,
                        isDefault = action == PlaySwipeAction.UNASSIGNED,
                        tag = "gesture_option_${slot.name.lowercase()}_${action.name.lowercase()}",
                        onSelect = {
                            if (isUp) onSelectPlaySwipeUp(action) else onSelectPlaySwipeDown(action)
                            onDismiss()
                        },
                    )
                }
            } else {
                val isLeft = slot == GestureSlot.MODE_LEFT
                val currentAction = if (isLeft) {
                    uiState.settings.modeSwipeLeftAction
                } else {
                    uiState.settings.modeSwipeRightAction
                }
                ModeSwipeAction.entries.forEach { action ->
                    GestureOptionRow(
                        title = action.title,
                        selected = action == currentAction,
                        isDefault = action == ModeSwipeAction.UNASSIGNED,
                        tag = "gesture_option_${slot.name.lowercase()}_${action.name.lowercase()}",
                        onSelect = {
                            if (isLeft) onSelectModeSwipeLeft(action) else onSelectModeSwipeRight(action)
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FadeSecondsSheet(
    slot: FadeTimerSlot,
    currentSeconds: Int,
    onSelectSeconds: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var inputText by remember(slot, currentSeconds) { mutableStateOf(currentSeconds.toString()) }
    val parsedSeconds = inputText.toIntOrNull()?.coerceIn(0, 300) ?: currentSeconds

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = slot.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = formatFadeSeconds(parsedSeconds),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(0, 2, 3, 5, 10, 15).forEach { preset ->
                    val selected = parsedSeconds == preset
                    Text(
                        text = if (preset == 0) "0 (Never)" else "${preset}s",
                        style = MonoSmStyle,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .clickable {
                                inputText = preset.toString()
                                onSelectSeconds(preset)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("fade_preset_${slot.name.lowercase()}_$preset"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconButton(
                    onClick = {
                        val next = (parsedSeconds - 1).coerceAtLeast(0)
                        inputText = next.toString()
                        onSelectSeconds(next)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .testTag("fade_dec_${slot.name.lowercase()}"),
                ) {
                    Icon(Icons.Outlined.Remove, contentDescription = "Decrease seconds")
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(3)
                        inputText = digits
                        digits.toIntOrNull()?.let { onSelectSeconds(it.coerceIn(0, 300)) }
                    },
                    singleLine = true,
                    label = { Text("Seconds (0 = Never)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("fade_input_${slot.name.lowercase()}"),
                )

                IconButton(
                    onClick = {
                        val next = (parsedSeconds + 1).coerceAtMost(300)
                        inputText = next.toString()
                        onSelectSeconds(next)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .testTag("fade_inc_${slot.name.lowercase()}"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Increase seconds")
                }
            }

            Button(
                onClick = {
                    onSelectSeconds(inputText.toIntOrNull()?.coerceIn(0, 300) ?: 0)
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("fade_done_${slot.name.lowercase()}"),
            ) {
                Text("Done")
            }
        }
    }
}

@Composable
private fun GestureOptionRow(
    title: String,
    selected: Boolean,
    isDefault: Boolean,
    tag: String,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.surfaceContainerHighest
                else MaterialTheme.colorScheme.surfaceContainer
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (isDefault) Text("DEFAULT", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
        }
        RadioButton(
            selected = selected,
            onClick = onSelect,
            colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary),
        )
    }
}
