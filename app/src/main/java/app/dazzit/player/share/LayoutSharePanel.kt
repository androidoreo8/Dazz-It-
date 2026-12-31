package app.dazzit.player.share

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigToggleRow

@Composable
internal fun LayoutSharePanel(vm: DazzitViewModel, incoming: LayoutOffer?, close: () -> Unit) {
    val source = remember(incoming) {
        incoming ?: vm.uiState.value.settings.run { LayoutOffer(playerUiStyle, libraryTheme, seekbarStyle) }
    }
    var chosen by remember(source) { mutableStateOf(source) }
    Text(if (incoming == null) "Choose what to share." else "Choose which appearance settings to apply.")
    source.player?.let { style ->
        HigToggleRow("Player · ${style.title}", chosen.player != null, { chosen = chosen.copy(player = if (it) style else null) })
    }
    source.library?.let { style ->
        HigToggleRow("Library · ${style.title}", chosen.library != null, { chosen = chosen.copy(library = if (it) style else null) })
    }
    source.seekbar?.let { style ->
        HigToggleRow("Seek bar · ${style.title}", chosen.seekbar != null, { chosen = chosen.copy(seekbar = if (it) style else null) })
    }
    if (incoming != null) {
        HigButton("Apply selected", {
            chosen.player?.let(vm::setPlayerUiStyle)
            chosen.library?.let(vm::setLibraryTheme)
            chosen.seekbar?.let(vm::setSeekbarStyle)
            close()
        }, enabled = !chosen.empty)
    } else if (!chosen.empty) {
        key(chosen) { OfferQr(chosen.encode()) }
    }
}
