package app.dazzit.player.share

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.screens.IZ_ROUNDS_PER_GAME

@Composable
internal fun MatchLobby(incoming: MatchChallenge? = null, onClose: () -> Unit) {
    var selected by remember(incoming) { mutableStateOf(incoming) }
    Text("Dazz Off!", style = MaterialTheme.typography.titleLarge)
    Text("Online matches and verified rankings are unavailable.")
    Text("Iz Dazz It? · Local challenge", style = MaterialTheme.typography.titleMedium)
    Text("Up to $IZ_ROUNDS_PER_GAME rounds with the same settings. Each player uses their own library.")
    val challenge = selected
    if (incoming == null) {
        MatchChallenge.entries.forEach { option ->
            HigButton(option.label, { selected = option },
                style = if (option == challenge) HigButtonStyle.Filled else HigButtonStyle.Tinted)
        }
        if (challenge != null) {
            Text("This public code shares settings only.")
            OfferQr(challenge.link)
        }
    } else {
        Text(incoming.label)
        Text("This public preset has no verified sender or score.")
    }
    if (challenge != null) {
        Text("Long-press the mode button on Home to open Iz Dazz It? when ready.")
        HigButton(if (incoming == null) "Use these settings" else "Accept settings", {
            matchInbox.accept(challenge)
            onClose()
        })
    }
    HigButton(if (incoming == null) "Close" else "Cancel", onClose, style = HigButtonStyle.Tinted)
}

@Composable
internal fun MatchStart(onStart: (Boolean) -> Unit) {
    val preset = matchInbox.pending ?: return
    Text("Dazz Off! · Local practice · ${preset.label}")
    HigButton("Start challenge", {
        if (matchInbox.take(preset)) onStart(preset.hook)
    })
    HigButton("Remove challenge", { matchInbox.take(preset) }, style = HigButtonStyle.Tinted)
}

@Composable
internal fun MatchRematch(hook: Boolean) {
    var visible by remember(hook) { mutableStateOf(false) }
    val preset = if (hook) MatchChallenge.HOOK else MatchChallenge.INTRO
    HigButton(if (visible) "Hide challenge code" else "Share challenge settings",
        { visible = !visible }, style = HigButtonStyle.Tinted)
    if (visible) {
        Text("Local library · ${preset.label} · Settings only")
        OfferQr(preset.link)
    }
}
