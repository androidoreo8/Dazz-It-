package app.dazzit.player.ui.screens

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dazzit.player.core.UnavailableTracksStore
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.sound.DrawSounds
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.PlaylistNameDialog
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.runVisualizerFrames
import app.dazzit.player.ui.components.spotlightAnchorBounds
import app.dazzit.player.ui.components.systemMotionOff
import app.dazzit.player.ui.components.visualizerVisible
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Ten songs picked for you. Keep the ones you like, swap the rest, then save the tape. */
@Composable
internal fun MixtapeStage(
    vm: DazzitViewModel,
    category: LibraryCategory,
    library: List<LibraryTrack>,
    visible: List<LibraryTrack>,
    playing: LibraryTrack?,
    isPlaying: Boolean,
    bottom: Dp,
    onPlay: (List<LibraryTrack>, Int) -> Unit,
    onSave: (String, List<LibraryTrack>) -> Unit,
    onMenu: (LibraryTrack) -> Unit,
) {
    val context = LocalContext.current
    val sounds = remember {
        context.applicationContext.getSharedPreferences("dazz_draw", Context.MODE_PRIVATE).getBoolean("sounds", true)
    }
    DrawSounds(vm, sounds, rising = false, card = { 4 }) {
        val tape = viewModel<Mixtape>(key = "mixtape_${category.name}")
        val sound = LocalInterfaceSound.current
        var naming by remember { mutableStateOf(false) }
        val unavailable by UnavailableTracksStore.ids.collectAsStateWithLifecycle()
        val catalog by produceState<List<LibraryTrack>?>(null, library, visible, unavailable) {
            value = withContext(Dispatchers.Default) { localDrawCatalog(library, visible.asSequence(), unavailable) }
        }
        val eligible = catalog ?: return@DrawSounds
        LaunchedEffect(eligible) { tape.refresh(vm, eligible) }
        val live = vm.uiState.value
        val moods by produceState(listOf(TapeMood.Mix), eligible, live.settings.likedTrackIds, live.playCountsById) {
            value = withContext(Dispatchers.Default) {
                TapeMood.entries.filter {
                    it == TapeMood.Mix || it.pool(eligible, live.playCountsById, live.settings.likedTrackIds).size >= TAPE_LENGTH
                }
            }
        }
        val spinning = tape.busy || (isPlaying && tape.songs.any { it.id == playing?.id })
        val actions: @Composable () -> Unit = {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 320.dp
            val size = if (compact) HigButtonSize.Medium else HigButtonSize.Large
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                HigButton("Play", { onPlay(tape.songs, 0) }, Modifier.weight(1f), enabled = tape.songs.isNotEmpty(),
                    size = size, leadingIcon = if (compact) null else Icons.Outlined.PlayArrow)
                val left = tape.songs.size - tape.kept.size
                HigButton(if (tape.kept.isEmpty()) "New tape" else "Swap $left", {
                    sound(InterfaceSound.DEAL)
                    tape.fill(vm, eligible)
                }, Modifier.weight(if (compact) 1.35f else 1f).testTag("mixtape_new"), style = HigButtonStyle.Tinted, size = size,
                    enabled = left > 0 && !tape.busy)
                DrawIcon(if (tape.saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                    if (tape.saved) "Saved" else "Save tape", { naming = true }, Modifier.testTag("mixtape_save"),
                    tint = if (tape.saved) rememberHigColors().accent else rememberHigColors().label,
                    enabled = tape.songs.isNotEmpty() && !tape.saved && !tape.busy)
            }
            }
        }
        val rows: LazyListScope.() -> Unit = {
            items(tape.songs.size) { at ->
                TapeRow(tape, at, playing?.id, { onPlay(tape.songs, at) }, onMenu) { track ->
                    sound(InterfaceSound.CARD)
                    tape.fill(vm, eligible, only = track.id)
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().testTag("mixtape_stage")) {
            if (tape.empty) {
                Text("Add songs to this device to make a tape", Modifier.align(Alignment.Center).padding(24.dp),
                    style = HigType.body, color = rememberHigColors().secondaryLabel)
            } else if (maxWidth > maxHeight && maxWidth >= 560.dp) {
                // A phone held sideways only has room for one of them, and Play matters more.
                val short = maxHeight < 320.dp
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    val side = rememberScrollState()
                    Column(Modifier.weight(.46f).dapScroll(side).verticalScroll(side).padding(bottom = bottom),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Moods(tape, moods) { tape.choose(vm, it, eligible) }
                        if (short) actions()
                        Cassette(tape, spinning, Modifier.fillMaxWidth())
                        if (!short) actions()
                    }
                    val list = rememberLazyListState()
                    LazyColumn(Modifier.weight(.54f).fillMaxHeight().dapScroll(list, bottom), list,
                        contentPadding = PaddingValues(bottom = bottom + 8.dp), content = rows)
                }
            } else {
                val list = rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().dapScroll(list, bottom), list,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    item { Moods(tape, moods) { tape.choose(vm, it, eligible) } }
                    item {
                        Cassette(tape, spinning, Modifier.padding(vertical = 12.dp).widthIn(max = 460.dp).fillMaxWidth())
                    }
                    item { Box(Modifier.widthIn(max = 560.dp).padding(bottom = 8.dp)) { actions() } }
                    rows()
                }
            }
        }
        if (naming) PlaylistNameDialog("Save tape", tape.title, "Save", { name ->
            naming = false
            tape.save(name, onSave)
        }, { naming = false })
    }
}

@Composable
private fun Moods(tape: Mixtape, moods: List<TapeMood>, choose: (TapeMood) -> Unit) {
    if (moods.size < 2) return
    val colors = rememberHigColors()
    val scroll = rememberScrollState()
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        moods.forEach { mood ->
            val on = mood == tape.mood
            Box(Modifier.heightIn(min = HigSpacing.minTouch).higPressable({ choose(mood) }, role = Role.Tab)
                .semantics { selected = on }, contentAlignment = Alignment.Center) {
                Text(mood.title, Modifier.clip(CircleShape)
                    .background(if (on) colors.accent.copy(alpha = .22f) else colors.label.copy(alpha = .07f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                    style = HigType.subheadline, color = if (on) colors.accent else colors.label, maxLines = 1)
            }
        }
    }
}

@Composable
private fun TapeRow(
    tape: Mixtape, at: Int, playing: String?, play: () -> Unit, menu: (LibraryTrack) -> Unit, swap: (LibraryTrack) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !systemMotionOff() && !LocalDeepPerformanceMode.current
    val colors = rememberHigColors()
    val whole = tape.kept.isEmpty()
    AnimatedContent(
        targetState = tape.songs.getOrNull(at),
        contentKey = { it?.id },
        transitionSpec = {
            if (!animate) EnterTransition.None togetherWith ExitTransition.None
            else {
                val wait = if (whole) at * 35 else 0
                (fadeIn(motion.tweenSpec(260, wait)) + slideInVertically(motion.tweenSpec(300, wait)) { it / 2 }) togetherWith
                    fadeOut(motion.tweenSpec(140))
            }
        },
        label = "tapeRow",
    ) { track ->
        val current = track != null && track.id == tape.songs.getOrNull(at)?.id
        if (track != null) Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).spotlightAnchorBounds(track.id)
                .higPressable(play, enabled = current, role = Role.Button, pressedScale = .985f, onLongClickLabel = "Show options",
                    onLongClick = { menu(track) }),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StitchTrackArtwork(uri = track.uri, coverUrl = track.coverUrl, contentDescription = null,
                modifier = Modifier.size(46.dp).clip(ContinuousRoundedShape(8.dp)), maxDimPx = 160, fillFrame = true)
            Column(Modifier.weight(1f)) {
                Text(track.title, style = HigType.body, color = if (track.id == playing) colors.accent else colors.label,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (track.artist.isNotBlank()) Text(track.artist, style = HigType.footnote, color = colors.secondaryLabel,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val kept = track.id in tape.kept
            Row {
                DrawIcon(Icons.Outlined.PushPin, "Keep", { tape.keep(track.id) },
                    Modifier.semantics { stateDescription = if (kept) "On" else "Off" },
                    tint = if (kept) colors.accent else colors.secondaryLabel.copy(alpha = .6f), enabled = current && !tape.busy)
                DrawIcon(Icons.Outlined.Refresh, "Swap", { swap(track) }, tint = colors.secondaryLabel, enabled = current && !kept && !tape.busy)
            }
        }
    }
}

/** The tape itself. A new one drops out of the slot above it. */
@Composable
private fun Cassette(tape: Mixtape, spinning: Boolean, modifier: Modifier) {
    val motion = LocalDazzitMotion.current
    val deep = LocalDeepPerformanceMode.current
    val sound by rememberUpdatedState(LocalInterfaceSound.current)
    val colors = rememberHigColors()
    val animate = motion.enabled && !deep && !systemMotionOff()
    val drop = remember { Animatable(if (animate && tape.shown != tape.cut) 0f else 1f) }
    LaunchedEffect(tape.cut) {
        if (tape.shown == tape.cut) return@LaunchedEffect
        tape.shown = tape.cut
        if (!animate) return@LaunchedEffect
        drop.snapTo(0f)
        sound(InterfaceSound.FLIP)
        drop.animateTo(1f, motion.momentumSpringSpec(.78f, .6f))
    }
    var turn by remember { mutableFloatStateOf(0f) }
    if (spinning && animate && visualizerVisible()) LaunchedEffect(Unit) {
        var last = 0L
        runVisualizerFrames { now ->
            if (last != 0L) turn = (turn + (now - last) * 1.1e-7f) % 360f
            last = now
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(.94f).height(4.dp).clip(CircleShape).background(colors.label.copy(alpha = .22f)))
        Box(Modifier.fillMaxWidth().clipToBounds(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.padding(top = 10.dp).fillMaxWidth(.86f).aspectRatio(1.62f)
                .graphicsLayer {
                    val p = drop.value
                    translationY = (p - 1f) * size.height * 1.15f
                    rotationZ = (1f - p) * 2.5f
                }
                .clip(ContinuousRoundedShape(14.dp)).background(Color(0xFF1B1B20)).border(1.dp, Color.White.copy(alpha = .14f), ContinuousRoundedShape(14.dp))) {
                Label(tape, Modifier.padding(start = 12.dp, end = 12.dp, top = 11.dp).fillMaxWidth().fillMaxHeight(.74f))
                Canvas(Modifier.fillMaxSize()) { shell(turn, colors.accent) }
            }
        }
    }
}

@Composable
private fun Label(tape: Mixtape, modifier: Modifier) {
    Box(modifier.clip(ContinuousRoundedShape(8.dp)).background(Color(0xFF2A2A31))) {
        Row(Modifier.fillMaxSize()) {
            tape.songs.distinctBy { it.album.ifBlank { it.id } }.take(5).forEach { track ->
                StitchTrackArtwork(uri = track.uri, coverUrl = track.coverUrl, contentDescription = null,
                    modifier = Modifier.weight(1f).fillMaxHeight(), maxDimPx = 320, fillFrame = true)
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = .88f), .16f to Color.Black.copy(alpha = .78f), .38f to Color.Black.copy(alpha = .1f), 1f to Color.Black.copy(alpha = .35f))))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tape.title, Modifier.weight(1f), style = HigType.headline, color = Color.White, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            val minutes = (tape.songs.sumOf { it.durationMs } / 60_000L).toInt()
            if (minutes > 0) Text("$minutes min", style = HigType.footnote, color = Color.White.copy(alpha = .8f), maxLines = 1)
        }
    }
}

/** The window with both reels, and the edge the heads reach through. */
private fun DrawScope.shell(turn: Float, accent: Color) {
    val window = Size(size.width * .5f, size.height * .25f)
    val corner = Offset((size.width - window.width) / 2f, size.height * .38f)
    val round = androidx.compose.ui.geometry.CornerRadius(window.height / 2f)
    drawRoundRect(Color(0xF0101014), corner, window, round)
    val radius = window.height * .36f
    for (side in 0..1) {
        val hub = Offset(corner.x + window.height / 2f + side * (window.width - window.height), corner.y + window.height / 2f)
        // One reel is fuller than the other, as on any tape part of the way through.
        drawCircle(accent, radius * (if (side == 0) 1.32f else 1.08f), hub, alpha = .28f)
        drawCircle(Color(0xFFE9E9EE), radius, hub, style = Stroke(radius * .3f))
        rotate(turn + side * 20f, hub) {
            for (i in 0..5) rotate(i * 60f, hub) {
                drawLine(Color(0xFFE9E9EE), hub + Offset(0f, -radius * .9f), hub + Offset(0f, -radius * .5f), radius * .2f, StrokeCap.Round)
            }
        }
    }
    val y = size.height * .9f
    for (i in 0..3) {
        val x = size.width * (.35f + .1f * i)
        drawCircle(Color.Black, size.height * if (i == 0 || i == 3) .022f else .03f, Offset(x, y), alpha = .6f)
    }
}

@Composable
internal fun MixtapePreview(index: Int) {
    val accent = rememberHigColors().accent
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxHeight(.7f).aspectRatio(1.62f).clip(ContinuousRoundedShape(12.dp)).background(Color(0xFF1B1B20)).border(1.dp, Color.White.copy(alpha = .14f), ContinuousRoundedShape(12.dp))) {
            Box(Modifier.padding(8.dp).fillMaxWidth().fillMaxHeight(.74f).clip(ContinuousRoundedShape(7.dp))
                .background(accent.copy(alpha = .5f)))
            Canvas(Modifier.fillMaxSize()) { shell(index * 24f, accent) }
        }
    }
}
