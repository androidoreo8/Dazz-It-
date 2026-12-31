package app.dazzit.player.share

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle

@Composable
internal fun EqShareSection(vm: DazzitViewModel, scanned: String?, onDone: () -> Unit) {
    Text("Parametric EQ", style = MaterialTheme.typography.titleMedium)
    if (scanned == null) {
        var qr by remember { mutableStateOf<String?>(null) }
        var unsupported by remember { mutableStateOf(false) }
        Text("Anyone who scans this code can copy your EQ filters, preamp and channel trims.")
        val code = qr
        if (code == null) {
            HigButton("Show current EQ code", {
                qr = EqShare.encode(vm.uiState.value.eqPreset)
                unsupported = qr == null
            }, style = HigButtonStyle.Tinted)
            if (unsupported) Text("This EQ can’t be shared in one code.")
        } else {
            OfferQr(code)
            HigButton("Hide EQ code", { qr = null }, style = HigButtonStyle.Tinted)
        }
        return
    }
    val preset = remember(scanned) { EqShare.parse(scanned) }
    if (preset == null) {
        Text("Invalid or unsupported EQ code.")
        return
    }
    Text("Unverified EQ. Saving a copy leaves playback and device assignments unchanged.")
    Text("Preamp ${preset.preampDb} dB · Left ${preset.leftTrimDb} dB · Right ${preset.rightTrimDb} dB")
    Text(remember(preset) { preset.previewBands() }, style = MaterialTheme.typography.bodySmall)
    var saved by remember(scanned) { mutableStateOf(false) }
    var failed by remember(scanned) { mutableStateOf(false) }
    HigButton("Save inactive copy", {
        if (!saved) {
            val name = vm.peqLibrary.saveSharedCopy(preset)
            failed = name == null
            if (name != null) {
                saved = true
                vm.setTransientStatus("Saved $name")
                onDone()
            }
        }
    })
    if (failed) Text("Couldn’t save this EQ.")
}

private fun PeqPreset.previewBands(): String = buildString {
    for (channel in 0..if (dualChannel) 1 else 0) {
        if (dualChannel) appendLine(if (channel == 0) "Left" else "Right")
        for (band in bandsForChannel(channel)) {
            if (!band.enabled) append("Off · ")
            appendLine("${band.kind.code} · ${band.freqHz} Hz · ${band.gainDb} dB · Q ${band.q}")
        }
    }
}.trimEnd()
