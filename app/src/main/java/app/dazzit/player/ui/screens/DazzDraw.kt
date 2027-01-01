package app.dazzit.player.ui.screens

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.UnavailableTracksStore
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.sound.DrawSounds
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.localOnly
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.ui.components.systemMotionOff
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.theme.LocalDazzitMotion
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Composable
internal fun DazzDrawHost(draw: DazzDraw, vm: DazzitViewModel, library: List<LibraryTrack>) {
    if (!draw.open) return
    val context = LocalContext.current
    val bookmarks = remember { LibraryDrawSaved.get(context.applicationContext) }
    var readError by remember { mutableStateOf(false) }
    val selections = remember(bookmarks) {
        bookmarks.selections.catch {
            if (it !is IOException) throw it
            readError = true
        }
    }
    val saved: Set<String>? by selections.collectAsStateWithLifecycle(initialValue = null)
    val unavailable by UnavailableTracksStore.ids.collectAsStateWithLifecycle()
    val ratings by StarRatingsStore.ratings.collectAsStateWithLifecycle()
    val mode = remember(vm) { vm.uiState.map { it.localOnly }.distinctUntilChanged() }
    val localOnly by mode.collectAsStateWithLifecycle(initialValue = vm.uiState.value.localOnly)
    LaunchedEffect(library, unavailable, localOnly, ratings) { draw.recheck(vm) }
    val animate = LocalDazzitMotion.current.enabled && !systemMotionOff()
    val colors = rememberHigColors()
    val backdrop = remember(colors.accent, colors.groupedBackground) {
        Brush.radialGradient(listOf(colors.accent.copy(alpha = .14f), Color.Transparent))
    }
    val prefs = remember { context.applicationContext.getSharedPreferences("dazz_draw", Context.MODE_PRIVATE) }
    var sounds by remember { mutableStateOf(prefs.getBoolean("sounds", true)) }
    DrawSounds(vm, sounds, draw.page == DrawPage.Opening && !draw.closing, { draw.index }) {
        DrawEntry(draw, animate) {
            Column(Modifier.fillMaxSize().background(colors.groupedBackground).background(backdrop)
                .safeDrawingPadding().padding(horizontal = HigSpacing.x1),
                horizontalAlignment = Alignment.CenterHorizontally) {
                DrawHeader(draw, sounds) {
                    sounds = it
                    prefs.edit().putBoolean("sounds", it).apply()
                }
                when (draw.page) {
                    DrawPage.Banner, DrawPage.Ready, DrawPage.Loading -> {
                        val covers by produceState(emptyList<LibraryTrack>(), library, unavailable) {
                            value = withContext(Dispatchers.Default) {
                                localDrawCatalog(library, library.asSequence(), unavailable)
                                    .asSequence().distinctBy { it.album.ifBlank { it.id } }.take(5).toList()
                            }
                        }
                        Banner(draw, covers, animate, saved != null, readError, localOnly) { draw.release(vm, saved) }
                    }
                    DrawPage.Opening, DrawPage.Cards, DrawPage.Spotlight -> DrawReveal(draw, animate)
                    DrawPage.Detail, DrawPage.Summary -> {
                        val fade = remember { Animatable(if (animate) 1f else 0f) }
                        LaunchedEffect(fade) { fade.animateTo(1f, tween(110)) }
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }) {
                            if (draw.page == DrawPage.Detail) DrawDetails(draw, vm, bookmarks, saved)
                            else DrawSummary(draw, vm, animate)
                        }
                    }
                    DrawPage.Error -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                        Text(draw.error, style = HigType.headline, color = colors.label)
                        HigButton("Start over", draw::reset)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DrawIcon(
    icon: ImageVector, name: String, click: () -> Unit, modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface, enabled: Boolean = true,
) {
    Box(modifier.size(HigSpacing.x6).higPressable(click, enabled, Role.Button),
        contentAlignment = Alignment.Center) {
        Icon(icon, name, tint = if (enabled) tint else tint.copy(alpha = .4f))
    }
}

@Composable
private fun DrawHeader(draw: DazzDraw, sounds: Boolean, setSounds: (Boolean) -> Unit) {
    val page = draw.page
    val colors = rememberHigColors()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (page == DrawPage.Ready || (page == DrawPage.Detail && draw.picks.size > 1)) {
            DrawIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", draw::back)
        }
        val title = if (page == DrawPage.Cards) "${draw.index + 1} of ${draw.picks.size}" else "Dazz Draw"
        Text(title, Modifier.weight(1f).padding(start = 8.dp), style = HigType.headline,
            maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.label)
        when (page) {
            DrawPage.Banner -> {
                DrawIcon(if (sounds) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff,
                    "Sounds", { setSounds(!sounds) },
                    Modifier.semantics { stateDescription = if (sounds) "On" else "Off" },
                    tint = if (sounds) colors.label else colors.secondaryLabel)
                val active = draw.savedOnly || draw.likedOnly
                DrawIcon(Icons.Outlined.Tune, "Filters", { draw.filters = !draw.filters },
                    Modifier.semantics { stateDescription = if (active) "Filtered" else "All songs" },
                    tint = if (draw.filters || active) colors.accent else colors.label)
            }
            DrawPage.Loading, DrawPage.Opening, DrawPage.Cards, DrawPage.Spotlight ->
                HigButton("Skip", draw::skip, style = HigButtonStyle.Plain)
            else -> Unit
        }
        DrawIcon(Icons.Outlined.Close, "Close", draw::dismiss, Modifier.testTag("dazz_draw_cancel"))
    }
}

@Composable
private fun Banner(
    draw: DazzDraw, covers: List<LibraryTrack>, animate: Boolean, canSave: Boolean,
    readError: Boolean, localOnly: Boolean, release: () -> Unit,
) {
    val ready = draw.page == DrawPage.Ready
    val busy = draw.page == DrawPage.Loading
    val large = LocalDensity.current.fontScale > 1.45f
    val colors = rememberHigColors()
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f)) {
            LibraryDrawPull(covers, ready, busy, animate, release)
        }
        val scroll = rememberScrollState()
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().dapScroll(scroll).verticalScroll(scroll)
            .padding(horizontal = 8.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!localOnly && !ready && !busy) {
                Text("Sources", style = HigType.footnote, color = colors.secondaryLabel)
                val options = DrawCatalog.entries
                if (LocalDensity.current.fontScale > 1.15f || !animate) {
                    options.forEach { option ->
                        HigSelectRow(option.label, draw.catalog == option, { draw.catalog = option })
                    }
                } else {
                    HigSegmentedControl(options.map { it.label }, draw.catalog.ordinal,
                        { draw.catalog = options[it] }, Modifier.testTag("dazz_draw_sources"))
                }
            }
            if (draw.filters) {
                HigToggleRow("Saved picks", draw.savedOnly, { draw.savedOnly = it }, enabled = canSave || draw.savedOnly)
                HigToggleRow("Liked", draw.likedOnly, { draw.likedOnly = it }, showDivider = false)
                if (readError) Text("Saved picks unavailable", color = colors.label)
            }
            if (ready || busy) {
                HigButton(if (busy) "Drawing…" else "Release ${draw.count}", release,
                    Modifier.fillMaxWidth(), style = HigButtonStyle.Tinted, size = HigButtonSize.Large,
                    enabled = !busy && (!draw.savedOnly || canSave), leadingIcon = Icons.Outlined.KeyboardArrowDown)
            } else {
                val enabled = !draw.savedOnly || canSave
                @Composable fun pull(count: Int, modifier: Modifier) {
                    HigButton("Pull $count", { draw.arm(count) }, modifier.testTag("dazz_draw_pull_$count"),
                        style = if (count == 1) HigButtonStyle.Tinted else HigButtonStyle.Filled,
                        size = HigButtonSize.Large, enabled = enabled)
                }
                if (large) {
                    pull(1, Modifier.fillMaxWidth())
                    pull(10, Modifier.fillMaxWidth())
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pull(1, Modifier.weight(1f))
                    pull(10, Modifier.weight(1f))
                }
            }
        }
    }
}
