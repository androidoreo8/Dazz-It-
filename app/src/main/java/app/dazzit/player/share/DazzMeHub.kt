package app.dazzit.player.share

import android.content.Intent
import android.net.Uri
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
    private const val PUBLIC_VERSION = "2.0.2-nightly.5"
    private var showing by mutableStateOf(false)
    private var preview by mutableStateOf<String?>(null)
    private var error by mutableStateOf<String?>(null)

    fun open() {
        preview = null
        error = null
        showing = true
    }

    private fun dismiss() {
        showing = false
        preview = null
        error = null
    }

    private fun receive(raw: String) {
        preview = ReleaseLink.parse(raw)
        error = when {
            preview != null -> null
            raw.startsWith(OfferPreview.PREFIX) -> "Private invites need a verified connection."
            else -> "This code isn’t a supported Dazz It! link."
        }
    }

    fun acceptView(intent: Intent): Boolean {
        if (intent.action != Intent.ACTION_VIEW || intent.data?.scheme != "dazzit-music" ||
            intent.data?.host != "share") return false
        open()
        receive(intent.dataString.orEmpty())
        return true
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Host() {
        if (!showing) return
        val context = LocalContext.current
        fun launch(intent: Intent) {
            runCatching { context.startActivity(intent) }
                .onSuccess { dismiss() }
                .onFailure { error = "No app available to open this link." }
        }
        HigSheet(onDismissRequest = ::dismiss) {
            val version = preview
            key(version) {
                val scroll = rememberScrollState()
                Column(Modifier.fillMaxWidth().dapScroll(scroll).verticalScroll(scroll).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Dazz Me!", style = MaterialTheme.typography.headlineSmall)
                    error?.let { Text(it) }
                    if (version != null) {
                        Text("Dazz It! v$version")
                        Text("View this release on GitHub before choosing a download.")
                        HigButton("Open GitHub", {
                            launch(Intent(Intent.ACTION_VIEW, Uri.parse(ReleaseLink.publicUrl(version))))
                        })
                    } else {
                        ScanOffer(::receive)
                        HorizontalDivider()
                        val url = ReleaseLink.publicUrl(PUBLIC_VERSION)
                        Text("Share Dazz It! v$PUBLIC_VERSION", style = MaterialTheme.typography.titleMedium)
                        OfferQr(url)
                        HigButton("Share release link", {
                            launch(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, url)
                            }, null))
                        })
                    }
                    HigButton(if (version == null) "Close" else "Cancel", ::dismiss, style = HigButtonStyle.Tinted)
                }
            }
        }
    }
}
