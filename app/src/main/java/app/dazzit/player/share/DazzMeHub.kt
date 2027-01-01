package app.dazzit.player.share

import app.dazzit.player.ui.screens.playCountLabel
import android.content.Intent
import android.net.Uri
import android.os.Build
import app.dazzit.player.stream.dacit.pair.validPin
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.screens.DevicePairPanel
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSheet

internal object DazzMeHub {
    // A known published release, independent of the local development build.
    private const val PUBLIC_VERSION = "2.0.4-nightly.9"
    private sealed interface Page {
        data object Menu : Page
        data object ShareRelease : Page
        data class Stats(val totals: PressingStats, val sending: Boolean) : Page
        data class Release(val version: String) : Page
        data class Playlist(val offer: PlaylistOffer?) : Page
        data class Layout(val value: LayoutOffer?) : Page
        data class Presets(val preset: ListeningPreset?) : Page
        data class Eq(val code: String?) : Page
        data class Fingerprint(val pin: String) : Page
        data class Pairing(val pin: String) : Page
        data class Match(val challenge: MatchChallenge?) : Page
    }

    private var page by mutableStateOf<Page?>(null)
    private var error by mutableStateOf<String?>(null)

    fun open() {
        page = Page.Menu
        error = null
    }

    fun previewStats(totals: PressingStats) {
        error = null
        page = Page.Stats(totals, sending = true)
    }

    private fun dismiss() {
        page = null
        error = null
    }

    private fun receive(raw: String) {
        open()
        if (raw.length <= 1024) {
            PressingStats.parse(raw)?.let { page = Page.Stats(it, sending = false); return }
            ReleaseLink.parse(raw)?.let { page = Page.Release(it); return }
            PlaylistOffer.parse(raw)?.let { page = Page.Playlist(it); return }
            ListeningPreset.parse(raw)?.let { page = Page.Presets(it); return }
            LayoutOffer.parse(raw)?.let { page = Page.Layout(it); return }
            MatchChallenge.parse(raw)?.let { page = Page.Match(it); return }
            if (raw.startsWith(EqShare.PREFIX)) {
                page = Page.Eq(raw)
                return
            }
            if (raw.startsWith("DZI1:") && validPin(raw.drop(5))) {
                if (Build.VERSION.SDK_INT >= 33) page = Page.Fingerprint(raw.drop(5))
                else error = "Device pairing needs Android 13 or later."
                return
            }
        }
        error = if (raw.startsWith(OfferPreview.PREFIX)) "Private invites need a verified connection."
            else "This code isn’t a supported Dazz It! link."
    }

    fun acceptView(intent: Intent): Boolean {
        if (intent.action != Intent.ACTION_VIEW || intent.data?.scheme != "dazzit-music" ||
            intent.data?.host != "share") return false
        receive(intent.dataString.orEmpty())
        return true
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Host(vm: DazzitViewModel) {
        val current = page ?: return
        val context = LocalContext.current
        fun launch(intent: Intent) {
            runCatching { context.startActivity(intent) }
                .onSuccess { dismiss() }
                .onFailure { error = "No app available to open this link." }
        }
        HigSheet(onDismissRequest = ::dismiss) {
            key(current) {
                val scroll = rememberScrollState()
                Column(Modifier.fillMaxWidth().dapScroll(scroll).verticalScroll(scroll).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Dazz Me!", style = MaterialTheme.typography.headlineSmall)
                    error?.let { Text(it) }
                    when (current) {
                        is Page.Stats -> {
                            val totals = current.totals
                            Text(totals.label, style = MaterialTheme.typography.titleMedium)
                            Text(playCountLabel(totals.plays))
                            Text(totals.duration)
                            if (current.sending) {
                                var visible by remember { mutableStateOf(false) }
                                Text("Only totals are shared.")
                                if (visible) OfferQr(totals.link)
                                HigButton(if (visible) "Hide QR" else "Show QR", { visible = !visible })
                            } else {
                                Text("Shared totals are self-reported and won’t change your stats.")
                            }
                        }
                        is Page.Fingerprint -> {
                            // DevicePairing.load replaces the active session. Wait for a deliberate tap.
                            Text("Check this fingerprint on the other device.")
                            Text(current.pin.chunked(8).joinToString(" "))
                            Text("Opening pairing ends any current verification.")
                            HigButton("Review pairing", { page = Page.Pairing(current.pin) })
                        }
                        is Page.Release -> {
                            Text("Dazz It! v${current.version}")
                            Text("View this release on GitHub before choosing a download.")
                            HigButton("Open GitHub", {
                                launch(Intent(Intent.ACTION_VIEW, Uri.parse(ReleaseLink.publicUrl(current.version))))
                            })
                        }
                        is Page.Playlist -> PlaylistSharePanel(vm, current.offer, ::dismiss)
                        is Page.Layout -> LayoutSharePanel(vm, current.value, ::dismiss)
                        is Page.Presets -> PresetPanel(vm, current.preset, ::dismiss)
                        is Page.Eq -> EqShareSection(vm, current.code, ::dismiss)
                        is Page.Match -> MatchLobby(current.challenge, ::dismiss)
                        is Page.Pairing -> if (Build.VERSION.SDK_INT >= 33) {
                            DevicePairPanel(current.pin, ::dismiss)
                        } else Text("Device pairing needs Android 13 or later.")
                        Page.Menu -> {

                            ScanOffer(::receive)
                            HorizontalDivider()
                            HigButton("Presets", { page = Page.Presets(null) })
                            HigButton("Share appearance", { page = Page.Layout(null) })
                            HigButton("Share playlist", { page = Page.Playlist(null) })
                            HigButton("Share EQ", { page = Page.Eq(null) })
                            HigButton("Dazz Off!", { page = Page.Match(null) })
                            if (Build.VERSION.SDK_INT >= 33) {
                                HigButton("Pair a DACIt device", { page = Page.Pairing("") })
                            }
                            HigButton("Share official release", { page = Page.ShareRelease })
                        }
                        Page.ShareRelease -> {
                            var visible by remember { mutableStateOf(false) }
                            val url = ReleaseLink.publicUrl(PUBLIC_VERSION)
                            Text("Share Dazz It! v$PUBLIC_VERSION", style = MaterialTheme.typography.titleMedium)
                            Text(url, style = MaterialTheme.typography.bodySmall)
                            Text("This opens the official GitHub page. Nothing installs automatically.")
                            if (visible) OfferQr(url)
                            HigButton(if (visible) "Hide QR" else "Show release QR", { visible = !visible })
                            HigButton("Share release link", {
                                launch(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, url)
                                }, null))
                            })
                        }
                    }
                    if (current !is Page.Match && current !is Page.Pairing) {
                        HigButton(if (current == Page.Menu || current is Page.Stats) "Close" else "Cancel", ::dismiss, style = HigButtonStyle.Tinted)
                    }
                }
            }
        }
    }
}
