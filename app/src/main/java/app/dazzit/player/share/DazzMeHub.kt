package app.dazzit.player.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import app.dazzit.player.stream.dacit.pair.validPin
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.screens.DevicePairPanel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.hig.rememberPopupCardSurface

internal object DazzMeHub {
    // A known published release, independent of the local development build.
    private const val PUBLIC_VERSION = "2.5.0"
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
        data object Online : Page
        data class Playing(val match: OnlineMatch) : Page
        data class Songs(val challenge: SongChallenge) : Page
        data class Draw(val card: DrawCard, val sending: Boolean) : Page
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

    fun previewDraw(card: DrawCard) {
        error = null
        page = Page.Draw(card, sending = true)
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
            SongChallenge.parse(raw)?.let { page = Page.Songs(it); return }
            DrawCard.parse(raw)?.let { page = Page.Draw(it, sending = false); return }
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
                    val colors = rememberHigColors()
                    Text(
                        "Dazz Me!",
                        style = if (current == Page.Menu) HigType.title2 else MaterialTheme.typography.headlineSmall,
                        color = if (current == Page.Menu) colors.label else MaterialTheme.colorScheme.onSurface,
                    )
                    error?.let { Text(it) }
                    when (current) {
                        is Page.Stats -> PressingPanel(current.totals, current.sending)
                        is Page.Draw -> DrawPanel(current.card, current.sending)
                        is Page.Songs -> SongChallengePanel(current.challenge, ::dismiss)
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
                        is Page.Match -> MatchLobby(current.challenge, { page = Page.Online }, ::dismiss)
                        Page.Online -> OnlineLobby(
                            start = { entry, code -> page = Page.Playing(OnlineMatch(entry, code)) },
                            back = { page = Page.Match(null) },
                        )
                        is Page.Playing -> OnlineRound(current.match, scroll) { page = Page.Online }
                        is Page.Pairing -> if (Build.VERSION.SDK_INT >= 33) {
                            DevicePairPanel(current.pin, ::dismiss)
                        } else Text("Device pairing needs Android 13 or later.")
                        Page.Menu -> DazzMeMenu(onScan = ::receive, onOpen = { page = it })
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
                    if (current !is Page.Match && current !is Page.Pairing &&
                        current != Page.Online && current !is Page.Playing) {
                        HigButton(if (current == Page.Menu || current is Page.Stats || current is Page.Draw) "Close" else "Cancel", ::dismiss, style = HigButtonStyle.Tinted)
                    }
                }
            }
        }
    }

    private data class DazzMeEntry(
        val title: String,
        val icon: ImageVector,
        val best: String? = null,
        val onClick: () -> Unit,
    )

    private fun readDazzOffBest(context: Context): String? {
        val prefs = context.getSharedPreferences("iz_dazz_it_prefs", Context.MODE_PRIVATE)
        val grade = prefs.getString("best_grade", null)?.trim()?.takeIf { it.isNotEmpty() && it != "—" }
        if (grade != null) return "Best $grade"
        if (prefs.getBoolean("daily_best_completed", false)) {
            val score = prefs.getInt("daily_best_score", 0)
            if (score > 0) return "Best $score"
        }
        return null
    }

    @Composable
    private fun DazzMeMenu(
        onScan: (String) -> Unit,
        onOpen: (Page) -> Unit,
    ) {
        val context = LocalContext.current
        val colors = rememberHigColors()
        val dazzOffBest = remember(context) { readDazzOffBest(context) }
        val scanShape = remember { ContinuousRoundedShape(HigRadius.group) }
        val (scanBg, scanBorder) = rememberPopupCardSurface(fallback = colors.secondaryGroupedBackground)
        val hairline = higHairline()
        val entries = remember(dazzOffBest, onOpen) {
            buildList {
                add(DazzMeEntry("Presets", Icons.Outlined.Tune) { onOpen(Page.Presets(null)) })
                add(DazzMeEntry("Share appearance", Icons.Outlined.Palette) { onOpen(Page.Layout(null)) })
                add(DazzMeEntry("Share playlist", Icons.Outlined.QueueMusic) { onOpen(Page.Playlist(null)) })
                add(DazzMeEntry("Share EQ", Icons.Outlined.GraphicEq) { onOpen(Page.Eq(null)) })
                add(DazzMeEntry("Dazz Off!", Icons.Outlined.EmojiEvents, best = dazzOffBest) { onOpen(Page.Match(null)) })
                if (Build.VERSION.SDK_INT >= 33) {
                    add(DazzMeEntry("Pair a DACIt device", Icons.Outlined.Usb) { onOpen(Page.Pairing("")) })
                }
                add(DazzMeEntry("Share official release", Icons.Outlined.Share) { onOpen(Page.ShareRelease) })
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(scanShape)
                .background(color = scanBg, shape = scanShape)
                .then(if (scanBorder != null) Modifier.border(hairline, scanBorder, scanShape) else Modifier)
                .padding(HigSpacing.x1),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            ScanOffer(onScan)
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 360.dp) 2 else 1
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                entries.chunked(columns).forEach { rowEntries ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                    ) {
                        rowEntries.forEach { entry ->
                            DazzMeCard(
                                entry = entry,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun DazzMeCard(
        entry: DazzMeEntry,
        modifier: Modifier = Modifier,
    ) {
        val colors = rememberHigColors()
        val cardShape = remember { ContinuousRoundedShape(HigRadius.group) }
        val iconShape = remember { ContinuousRoundedShape(HigRadius.control) }
        val (cardBg, cardBorder) = rememberPopupCardSurface(fallback = colors.secondaryGroupedBackground)
        val hairline = higHairline()
        Row(
            modifier = modifier
                .heightIn(min = 64.dp)
                .clip(cardShape)
                .background(color = cardBg, shape = cardShape)
                .then(if (cardBorder != null) Modifier.border(hairline, cardBorder, cardShape) else Modifier)
                .higPressable(onClick = entry.onClick, role = Role.Button, pressedScale = 0.97f)
                .padding(horizontal = HigSpacing.x1 + HigSpacing.half, vertical = HigSpacing.x1 + HigSpacing.half),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1 + HigSpacing.half),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(iconShape)
                    .background(color = colors.accent.copy(alpha = 0.16f), shape = iconShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.title,
                    style = HigType.subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.best != null) {
                    Box(
                        modifier = Modifier
                            .clip(iconShape)
                            .background(color = colors.accent.copy(alpha = 0.16f), shape = iconShape)
                            .padding(horizontal = HigSpacing.x1, vertical = 2.dp),
                    ) {
                        Text(
                            text = entry.best,
                            style = HigType.caption1.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
