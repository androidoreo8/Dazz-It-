package app.dazzit.player.ui.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.SmartLyricSyncCatalog
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.SongClock
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.*
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.wheel.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update

/** Remotes can send these to the focused activity instead of the system media session. */
internal fun DazzitViewModel.handleTvMediaKey(event: KeyEvent): Boolean {
    val perform = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
    when (event.keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY -> if (perform) sessionTransport.onPlayFromSession()
        KeyEvent.KEYCODE_MEDIA_PAUSE -> if (perform) sessionTransport.onPauseFromSession()
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (perform) {
            if (uiState.value.isPlaying) sessionTransport.onPauseFromSession() else sessionTransport.onPlayFromSession()
        }
        KeyEvent.KEYCODE_MEDIA_NEXT -> if (perform) sessionTransport.onSkipNextFromSession()
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (perform) sessionTransport.onSkipPreviousFromSession()
        else -> return false
    }
    return true
}

internal fun tvSeek(position: Long, duration: Long, forward: Boolean, repeats: Int): Long {
    val step = when {
        repeats >= 16 -> 30_000L
        repeats >= 5 -> 10_000L
        else -> 5_000L
    }
    return (position + if (forward) step else -step).coerceIn(0L, duration.coerceAtLeast(0L))
}

@Composable
internal fun TvPlayer(ui: DazzitUiState, vm: DazzitViewModel, page: WheelPage, host: WheelHost) {
    val state = host.state
    val track = ui.activeTrack
    if (track == null) {
        val choices = tvStartRows(ui, vm, host) + state.link(TvScreen.LIBRARY) + state.link(TvScreen.RECENT)
        TvList(page, choices) { row ->
            TvStartPanel(row, Modifier.fillMaxWidth(.45f).fillMaxHeight(), heading = page.title)
        }
        return
    }
    val position = vm.songPosition.collectAsStateWithLifecycle(vm.uiState.value.positionMs)
    var target by remember(track.id) { mutableStateOf<Long?>(null) }
    // Keep repeat bursts away from the decoder. Commit the last preview once.
    LaunchedEffect(track.id, target) {
        val at = target ?: return@LaunchedEffect
        delay(160)
        if (vm.uiState.value.activeTrack?.id == track.id) vm.seekTo(at)
        target = null
    }
    val settings = ui.settings
    val canAnimate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current && !systemMotionOff()
    var fullScreen by remember { mutableStateOf(false) }
    BackHandler(enabled = fullScreen) { fullScreen = false }
    if (fullScreen) {
        val requester = remember { FocusRequester() }
        val colors = rememberHigColors()
        RestoreTvFocus(requester)
        Column(
            Modifier.fillMaxSize()
                .focusRequester(requester)
                .onPreviewKeyEvent { event ->
                    val key = event.nativeKeyEvent
                    when (key.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                            if (key.action == KeyEvent.ACTION_UP && !key.isCanceled) fullScreen = false
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (key.action == KeyEvent.ACTION_DOWN && ui.durationMs > 0) {
                                target = tvSeek(target ?: position.value, ui.durationMs,
                                    key.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT, key.repeatCount)
                            }
                            true
                        }
                        else -> false
                    }
                }.focusable(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (ui.showLyrics) TvLyrics(ui, target ?: position.value)
                else Box(Modifier.aspectRatio(1f, matchHeightConstraintsFirst = true)) {
                    TvCover(track, Modifier.fillMaxSize(), 640)
                    if (canAnimate && settings.trackArtworkVideoEnabled) TvVideo(ui, vm)
                }
            }
            Text(tvLabel(track.title), style = HigType.title1, color = colors.label,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tvLabel(track.artist), style = HigType.title2, color = colors.secondaryLabel,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            TvProgress(target ?: position.value, ui.durationMs)
        }
        return
    }
    val rows = buildList {
        add(WheelRow("transport", if (ui.isPlaying) "Pause" else "Play", "Left and right to seek",
            menu = { state.push(WheelPage(WheelKind.ACTIONS, track.title, tracks = listOf(track))) },
            open = { vm.togglePlayPause(true) }))
        add(tvRow("Previous") { vm.skipPrevious(true) })
        add(tvRow("Next") { vm.skipNext(true) })
        add(tvRow("Queue") { state.push(WheelPage(WheelKind.QUEUE, "Queue")) })
        add(WheelRow("lyrics", if (ui.showLyrics) "Show cover" else "Lyrics") { vm.toggleLyrics() })
        add(WheelRow("fullscreen", "Full screen", "Back or OK to exit") { fullScreen = true })
        if (canAnimate) {
            val enabled = settings.trackArtworkVideoEnabled
            val preferVideo = settings.preferMusicVideo
            val mode = when {
                !enabled -> "Off"
                preferVideo -> "Music video"
                else -> "Canvas"
            }
            add(tvRow("Video mode", mode) {
                if (ui.showLyrics) vm.toggleLyrics()
                vm.setArtworkVideo(!enabled || !preferVideo, enabled && !preferVideo)
            })
        }
    }
    TvList(page, rows, horizontal = { row, right, repeats ->
        if (row.key == "transport" && ui.durationMs > 0) {
            target = tvSeek(target ?: position.value, ui.durationMs, right, repeats)
        }
    }) {
        val colors = rememberHigColors()
        Column(Modifier.fillMaxWidth(.48f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (ui.showLyrics) TvLyrics(ui, target ?: position.value)
                else Box(Modifier.aspectRatio(1f, matchHeightConstraintsFirst = true)) {
                    TvCover(track, Modifier.fillMaxSize(), 640)
                    if (canAnimate && settings.trackArtworkVideoEnabled) TvVideo(ui, vm)
                }
            }
            Text(tvLabel(track.title), style = HigType.title1, color = colors.label,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tvLabel(track.artist), style = HigType.title2, color = colors.secondaryLabel,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            TvProgress(target ?: position.value, ui.durationMs)
        }
    }
}

@Composable
private fun TvProgress(position: Long, duration: Long) {
    val colors = rememberHigColors()
    val fraction = (position.toFloat() / duration.coerceAtLeast(1L)).coerceIn(0f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(formatDurationMs(position), style = HigType.title2, color = colors.label)
        Box(Modifier.weight(1f).height(10.dp).background(colors.secondaryLabel.copy(alpha = .32f))) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.accent))
        }
        Text(formatDurationMs(duration), style = HigType.title2, color = colors.label)
    }
}

@Composable
private fun TvLyrics(ui: DazzitUiState, position: Long) {
    val lyrics = ui.activeLyrics
    if (lyrics == null || lyrics.lines.isEmpty()) {
        TvHeading(if (ui.isLoadingLyrics) "Loading lyrics" else "No lyrics")
        return
    }
    val time = (position + ui.settings.lyricsOffsetMs + ui.activeTrackLyricsOffsetMs).coerceAtLeast(0)
    val intro = remember(ui.durationMs) { SmartLyricSyncCatalog.vocalIntroGuardMs(ui.durationMs) }
    val index = if (lyrics.isSynced) LyricsResolver.activeLineIndex(lyrics, time)
        else unsyncedLyricIndex(time, intro, ui.durationMs, lyrics.lines.size)
    val colors = rememberHigColors()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (i in index - 1..index + 1) {
            val line = lyrics.lines.getOrNull(i) ?: continue
            Text(tvLabel(line.text), color = if (i == index) colors.accent else colors.secondaryLabel,
                style = if (i == index) HigType.title1 else HigType.title2,
                maxLines = if (i == index) 3 else 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TvVideo(ui: DazzitUiState, vm: DazzitViewModel) {
    LifecycleStartEffect(vm) {
        val host = Any()
        vm.artworkHosts.update { it + host }
        onStopOrDispose { vm.artworkHosts.update { it - host } }
    }
    val clock = remember(vm) {
        SongClock(
            position = { vm.uiState.value.positionMs },
            durationMs = { vm.uiState.value.durationMs },
            speed = { vm.uiState.value.dspExtras().tuning432.playbackRatio.toFloat() },
        )
    }
    val attempt = ui.artworkVideo?.takeIf { it.trackId == ui.activeTrack?.id } ?: return
    if (ui.isPlaying && attempt.clip.picture != null) {
        val view = LocalView.current
        LifecycleStartEffect(view) {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            onStopOrDispose { view.keepScreenOn = previous }
        }
    }
    CompositionLocalProvider(LocalArtworkVideo provides PlayingArtworkVideo(
        attempt, ui.isPlaying, clock, artworkEnabled = true,
    )) { ArtworkVideoLayer() }
}
