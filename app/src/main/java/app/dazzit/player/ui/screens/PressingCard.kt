package app.dazzit.player.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.data.JournalRange
import app.dazzit.player.share.DazzMeHub
import app.dazzit.player.share.PressingStats
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.ShareStatCardExporter
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.higPressable
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PressingCard(
    range: JournalRange,
    summary: DazzWazzItSummary,
    queue: List<LibraryTrack>,
    devices: List<String>,
    periods: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val today = remember(range) { LocalDate.now() }
    val period = range.pressPeriod(today)
    var hidden by rememberSaveable { mutableStateOf(false) }
    var face by rememberSaveable(period) { mutableStateOf<CardFace?>(null) }
    val sharing = face != null
    BackHandler(sharing) { face = null }
    val showNames = !sharing || !hidden
    val copy = remember(summary, period, showNames, devices) {
        listeningPressing(summary, range, today, showNames, devices)
    }
    val totals = remember(range, summary) {
        PressingStats.from(range, summary.totalPlays, summary.totalListeningMs)
    }
    val prefs = remember { context.getSharedPreferences("pressings", Context.MODE_PRIVATE) }
    val touch = key(period) {
        var opened by remember { mutableStateOf(prefs.getString(range.name, null) == period) }
        rememberPressingTouch(opened) {
            opened = it
            prefs.edit().putString(range.name, if (it) period else null).apply()
        }
    }

    // A new key clears both the visible proof and export immediately, before the next
    // worker runs. Never recycle a bitmap still held by Compose or an in-flight encoder.
    val sources = remember(summary) { summary.topTracks.map { it.id } + summary.topAlbum }
    var art by remember(copy, sources, queue) { mutableStateOf<PressingArt?>(null) }
    LaunchedEffect(copy, sources, queue) {
        art = withContext(Dispatchers.IO) {
            val covers = if (copy.withCovers) pressingCovers(context, summary, queue) else emptyList()
            printPressing(context, copy, covers)
        }
    }
    val print = art
    val choice = face
    var preview by remember(print, choice) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(print, choice) {
        if (print != null && choice != null) preview = withContext(Dispatchers.Default) { print.picture(choice) }
    }
    PressingLayout(sharing, periods, picture = {
        if (choice == null) {
            if (print != null) PressingView(print, copy, touch)
        } else {
            preview?.let { bitmap ->
                val label = when (choice) {
                    CardFace.RECORD -> "Record and sleeve"
                    CardFace.FRONT -> "Front cover"
                    CardFace.BACK -> (listOf("Back cover") + copy.tracks + copy.artists).joinToString(", ")
                }
                Image(remember(bitmap) { bitmap.asImageBitmap() }, label, Modifier.fillMaxSize())
            }
        }
    }) {
        if (choice == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                if (!touch.wrapped) {
                    Action(Icons.Outlined.Flip, "Turn sleeve", active = touch.target == Pose.BACK, click = touch::flip)
                }
                Action(if (touch.wrapped) Icons.Outlined.LockOpen else Icons.Outlined.Album,
                    touch.target.action, enabled = print != null, active = touch.target == Pose.OUT,
                    seal = if (!touch.wrapped && touch.target == Pose.FRONT) touch::seal else null, click = touch::tap)
                if (totals != null) {
                    Action(Icons.Outlined.QrCode, "Share totals", Modifier.testTag("pressing_totals")) {
                        DazzMeHub.previewStats(totals)
                    }
                }
                Action(Icons.Outlined.Share, "Preview image", Modifier.testTag("pressing_share"), enabled = print != null) {
                    face = CardFace.RECORD
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                Action(Icons.Outlined.Image, "Front cover", active = choice == CardFace.FRONT) { face = CardFace.FRONT }
                Action(Icons.Outlined.Album, "Record and sleeve", active = choice == CardFace.RECORD) { face = CardFace.RECORD }
                Action(Icons.Outlined.QueueMusic, "Back cover", active = choice == CardFace.BACK) { face = CardFace.BACK }
            }
            ExportActions(preview, hidden, { hidden = !hidden }, { face = null })
        }
    }
}

@Composable
private fun PressingLayout(
    sharing: Boolean,
    periods: @Composable () -> Unit,
    picture: @Composable () -> Unit,
    controls: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    val stack = Modifier.dapScroll(scroll).verticalScroll(scroll)
    val spacing = Arrangement.spacedBy(HigSpacing.x1, Alignment.CenterVertically)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (maxWidth >= 456.dp && maxWidth > maxHeight) {
            val side = minOf(maxHeight, maxWidth - 264.dp, 500.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2)) {
                Box(Modifier.size(side)) { picture() }
                Column(Modifier.widthIn(max = 320.dp).then(stack), spacing, Alignment.CenterHorizontally) {
                    periods()
                    controls()
                }
            }
        } else {
            val side = (maxHeight - if (sharing) 168.dp else 112.dp).coerceIn(224.dp, 500.dp)
            Column(Modifier.widthIn(max = 500.dp).then(stack), spacing, Alignment.CenterHorizontally) {
                periods()
                Box(Modifier.widthIn(max = side).fillMaxWidth().aspectRatio(1f)) { picture() }
                controls()
            }
        }
    }
}

@Composable
private fun ExportActions(bitmap: Bitmap?, hidden: Boolean, toggle: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun export(save: Boolean) {
        val image = bitmap ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                if (save) {
                    val ok = withContext(Dispatchers.IO) {
                        ShareStatCardExporter.savePageBitmapToGallery(context, image, "record")
                    }
                    Toast.makeText(context, if (ok) "Saved" else "Could not save image", Toast.LENGTH_SHORT).show()
                } else ShareStatCardExporter.sharePressing(context, image)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                Toast.makeText(context, "Could not export image", Toast.LENGTH_SHORT).show()
            } finally {
                busy = false
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
        Action(Icons.Outlined.Close, "Close preview", click = close)
        Action(if (hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            if (hidden) "Show names and covers" else "Hide names and covers", enabled = !busy, click = toggle)
        Action(Icons.Outlined.Download, "Save image", enabled = bitmap != null && !busy) { export(true) }
        Action(Icons.Outlined.Share, "Share image", Modifier.testTag("journal_share_png_button"),
            enabled = bitmap != null && !busy) { export(false) }
    }
}

@Composable
private fun Action(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean? = null,
    seal: (() -> Unit)? = null,
    click: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    Box(modifier.size(HigSpacing.x6)
        .semantics { if (active != null) selected = active }
        .higPressable(onClick = click, enabled = enabled, role = Role.Button,
            onLongClick = seal, onLongClickLabel = if (seal != null) "Seal again" else null),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = when {
            !enabled -> colours.onSurface.copy(alpha = .35f)
            active == true -> colours.primary
            else -> colours.onSurface
        })
    }
}
