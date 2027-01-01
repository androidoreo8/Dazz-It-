package app.dazzit.player.share

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigToggleRow

@Composable
internal fun LayoutSharePanel(vm: DazzitViewModel, incoming: LayoutOffer?, close: () -> Unit) {
    val source = remember(incoming) {
        incoming ?: vm.uiState.value.settings.run { LayoutOffer(playerUiStyle, libraryTheme, seekbarStyle,
            showArtworkWaveOverlay, showBottomLyricsCaption, fadeSeekbar,
            wheel = libraryTheme == LibraryTheme.DEFAULT && defaultLibraryStyle == DefaultLibraryStyle.WHEEL) }
    }
    var chosen by remember(source) {
        mutableStateOf(incoming ?: source.copy(waveform = null, captions = null, fadeSeekbar = null))
    }
    var showing by remember(chosen) { mutableStateOf(false) }
    Text(if (incoming == null) "Choose what to share." else "Choose which appearance settings to apply.")
    source.player?.let { style ->
        HigToggleRow("Player: ${style.title}", chosen.player != null, { chosen = chosen.copy(player = if (it) style else null) })
    }
    source.library?.let { style ->
        val title = if (source.wheel) DefaultLibraryStyle.WHEEL.title else style.title
        HigToggleRow("Library: $title", chosen.library != null, { chosen = chosen.copy(library = if (it) style else null) })
    }
    source.seekbar?.let { style ->
        HigToggleRow("Seek bar: ${style.title}", chosen.seekbar != null, { chosen = chosen.copy(seekbar = if (it) style else null) })
    }
    source.waveform?.let { value ->
        HigToggleRow("Artwork waveform: ${onOff(value)}", chosen.waveform != null, {
            chosen = chosen.copy(waveform = if (it) value else null)
        })
    }
    source.captions?.let { value ->
        HigToggleRow("Lyrics caption: ${onOff(value)}", chosen.captions != null, {
            chosen = chosen.copy(captions = if (it) value else null)
        })
    }
    source.fadeSeekbar?.let { value ->
        HigToggleRow("Fade seek bar: ${onOff(value)}", chosen.fadeSeekbar != null, {
            chosen = chosen.copy(fadeSeekbar = if (it) value else null)
        })
    }
    if (incoming != null) {
        HigButton("Apply selected", {
            chosen.player?.let(vm::setPlayerUiStyle)
            chosen.library?.let {
                vm.setLibraryTheme(it)
                if (chosen.wheel) vm.setDefaultLibraryStyle(DefaultLibraryStyle.WHEEL)
            }
            chosen.seekbar?.let(vm::setSeekbarStyle)
            chosen.waveform?.let(vm::setShowArtworkWaveOverlay)
            chosen.captions?.let(vm::setShowBottomLyricsCaption)
            chosen.fadeSeekbar?.let(vm::setFadeSeekbar)
            close()
        }, enabled = !chosen.empty)
    } else if (!chosen.empty) {
        HigButton(if (showing) "Hide code" else "Show selected settings", { showing = !showing })
        if (showing) key(chosen) { OfferQr(chosen.encode()) }
    }
}

private fun onOff(enabled: Boolean) = if (enabled) "On" else "Off"
