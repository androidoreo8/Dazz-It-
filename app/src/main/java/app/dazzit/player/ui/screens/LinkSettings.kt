package app.dazzit.player.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.dazzit.player.stream.dacit.*

@Composable
private fun <T> Choice(title: String, selected: T, entries: List<T>, label: (T) -> String, choose: (T) -> Unit) {
    var opened by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Box {
            TextButton(onClick = { opened = true }) { Text(label(selected) + " ▾") }
            app.dazzit.player.ui.hig.HigPopoverMenu(expanded = opened, onDismissRequest = { opened = false }) {
                entries.forEach { item ->
                    DropdownMenuItem(text = { Text(label(item)) }, onClick = { choose(item); opened = false })
                }
            }
        }
    }
}

@Composable
internal fun LinkSettings(options: DacItOptions, update: (LinkPreferences) -> Unit) {
    val p = options.preferences
    val bluetooth = options.link == DacLink.BLUETOOTH
    val codecs = StreamCodec.values().filter { it != StreamCodec.ADPCM || bluetooth }
    val selected = p.codec.takeIf { it in codecs } ?: StreamCodec.AUTO
    if (options.session) {
        Choice("Codec", selected, codecs, { when (it) {
            StreamCodec.AUTO -> if (bluetooth) "Auto · Opus" else "Auto · PCM"
            StreamCodec.OPUS -> "Opus"
            else -> it.name
        } }) { update(p.copy(codec = it)) }
    }
    val opus = options.session && (selected == StreamCodec.OPUS || (bluetooth && selected == StreamCodec.AUTO))
    if (opus) {
        Choice("Bitrate", p.kbps, LinkPreferences.bitrates, { "$it kbps" }) { update(p.copy(kbps = it)) }
        Text("Opus uses lossy audio at 48 kHz.", style = MaterialTheme.typography.bodySmall)
    } else if ((options.pc || options.session) && selected != StreamCodec.ADPCM) {
        Choice("Send rate", p.sampleRate, listOf(0, -1, -2) + LinkPreferences.rates, { when (it) {
            0 -> "Auto"
            -1 -> "Match DAC maximum"
            -2 -> "Source only"
            else -> "$it Hz"
        } }) { update(p.copy(sampleRate = it)) }
    }
    Choice("Buffer", p.buffer, BufferMode.values().toList(), { when (it) {
        BufferMode.AUTO -> "Adaptive"
        BufferMode.LOW -> "Low latency"
        BufferMode.STABLE -> "Stable"
    } }) { update(p.copy(buffer = it)) }
    val paths = ReceiverPath.values().filter {
        (it != ReceiverPath.HAL || Build.VERSION.SDK_INT >= 34) &&
            (it != ReceiverPath.VENDOR || Build.VERSION.SDK_INT in 29..33)
    }
    Choice("Receiver output", p.path, paths, { when (it) {
        ReceiverPath.AUTO -> "Auto"
        ReceiverPath.USB -> "Direct USB"
        ReceiverPath.HAL -> "Bit-perfect HAL"
        ReceiverPath.VENDOR -> "Vendor direct"
        ReceiverPath.SYSTEM -> "Android mixer"
    } }) { update(p.copy(path = it)) }
    if (p.path == ReceiverPath.VENDOR) Text("Android cannot verify SRC bypass.", style = MaterialTheme.typography.bodySmall)
    if (p.path == ReceiverPath.AUTO) Option("Stop on DAC loss", p.stopOnUnplug) { update(p.copy(stopOnUnplug = it)) }
    if (options.network) Option("Wi-Fi performance", p.wifi) { update(p.copy(wifi = it)) }
}
