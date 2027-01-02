package app.dazzit.player.ui.components

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.animation.core.snap
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clipToBounds
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.core.AudioUiEnhancementPrefs
import app.dazzit.player.hardware.ArtworkAttempt
import app.dazzit.player.hardware.ClipFailure
import app.dazzit.player.hardware.VideoBarCache
import app.dazzit.player.hardware.VideoBarLimits
import app.dazzit.player.hardware.VideoBarSession
import app.dazzit.player.hardware.VideoBars
import app.dazzit.player.hardware.artworkScale
import app.dazzit.player.hardware.measureVideoBars
import app.dazzit.player.hardware.videoBarZoom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.hardware.ArtworkVideo
import app.dazzit.player.hardware.SongClock
import app.dazzit.player.hardware.VideoFollow
import app.dazzit.player.hardware.VideoNetwork
import app.dazzit.player.stream.MusicVideoSession
import app.dazzit.player.stream.PictureSource
import app.dazzit.player.stream.pictureHeight
import app.dazzit.player.hardware.animatedArtworkAllowed
import app.dazzit.player.hardware.followsSong
import app.dazzit.player.hardware.artworkVideoPlaybackAllowed
import app.dazzit.player.stream.spotify.SpotifyClient
import app.dazzit.player.ui.theme.LocalDazzitMotion
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private fun isAllowedCanvasVideoSource(url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return false
    val isLocal = trimmed.startsWith("content://", ignoreCase = true) ||
        trimmed.startsWith("file://", ignoreCase = true)
    return isLocal || SpotifyClient.isAllowedSpotifyCanvasUrl(trimmed)
}

/** The clip for the song that is playing. Players draw it over their own cover. */
data class PlayingArtworkVideo(
    val attempt: ArtworkAttempt? = null,
    val isPlaying: Boolean = false,
    val song: SongClock? = null,
    val fit: Boolean = false,
    val artworkEnabled: Boolean = false,
)

val LocalArtworkVideo = androidx.compose.runtime.compositionLocalOf { PlayingArtworkVideo() }

/** Covers the artwork underneath with its clip. Draws nothing until the first frame is ready. */
@Composable
fun ArtworkVideoLayer(
    modifier: Modifier = Modifier,
    circle: Boolean = false,
    opacity: Float = 1f,
    corner: Dp = 0.dp,
) {
    val video = LocalArtworkVideo.current
    val attempt = video.attempt ?: return
    val prefs by AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()
    // Keep all four corners inside a rounded cover when the ratios match.
    val inset = if (prefs.fitArtworkNoCrop && !circle) corner * 0.30f else 0.dp
    SpotifyCanvasBackdrop(
        canvasUrl = attempt.clip.url,
        attempt = attempt,
        circle = circle,
        isPlaying = video.isPlaying,
        opacity = opacity,
        enabled = true,
        modifier = modifier.fillMaxSize().padding(inset).testTag("artwork_video"),
        // A URL only exists when Track Artwork Video was explicitly enabled in Settings.
        allowOnWeakChipset = true,
        song = video.song,
        forceFit = video.fit,
    )
}

/**
 * Renders a muted, looping Spotify Canvas (`canvaz-cache`) OR local per-track `.mp4` video loop
 * as an ambient Player UI backdrop. Validates URLs strictly against [SpotifyClient.isAllowedSpotifyCanvasUrl]
 * or local `content://` / `file://` URIs, pauses automatically when playback pauses or animations are
 * disabled, and releases [MediaPlayer] cleanly when disposed or when the track changes.
 */
@Composable
fun SpotifyCanvasBackdrop(
    canvasUrl: String?,
    isPlaying: Boolean,
    opacity: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    fadeBottom: Boolean = false,
    allowOnWeakChipset: Boolean = false,
    attempt: ArtworkAttempt? = null,
    circle: Boolean = false,
    song: SongClock? = null,
    forceFit: Boolean = false,
) {
    if (LocalDeckUnderArtwork.current) return
    // Do not open an ambient stream while artwork is resolving or permission
    // is denied. The artwork resolver owns the short-clip fallback in this mode.
    if (attempt == null && LocalArtworkVideo.current.artworkEnabled) return
    val motion = LocalDazzitMotion.current
    val systemOff = systemMotionOff()
    val deepPerf = LocalDeepPerformanceMode.current
    val context = LocalContext.current
    val weakChipset = remember(context) { LowEndChipsetProfile.detect(context).isWeakChipset }
    val lowRam = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true ||
            LowEndChipsetProfile.detect(context).totalRamMb in 1L..3200L
    }
    if (!enabled || !motion.enabled || systemMotionOff() || LocalDeepPerformanceMode.current || opacity <= 0f) return
    if (!animatedArtworkAllowed(true, true, weakChipset, allowOnWeakChipset)) return
    val validUrl = if (attempt?.clip?.picture != null) "" else
        remember(canvasUrl) { canvasUrl?.trim()?.takeIf(::isAllowedCanvasVideoSource) }
    if (validUrl == null) {
        LaunchedEffect(attempt) { attempt?.fail(ClipFailure.REJECTED) }
        return
    }
    // AndroidView.factory only runs once per instance. A new source needs a fresh view and fade.
    key(validUrl, attempt) {
        CanvasVideo(validUrl, isPlaying, opacity, fadeBottom, allowOnWeakChipset, modifier, attempt, circle, song, forceFit)
    }
}

internal enum class CanvasPhase {
    PREPARING, PREPARED, VISIBLE;

    fun onFrame(): CanvasPhase = if (this == PREPARED) VISIBLE else this
    fun targetAlpha(opacity: Float): Float = if (this == VISIBLE) opacity.coerceIn(0f, 1f) else 0f
}

@Composable
private fun rememberScreenInteractive(onHidden: () -> Unit): Boolean {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val power = remember(appContext) { appContext.getSystemService(PowerManager::class.java) }
    var interactive by remember(appContext) { mutableStateOf(power?.isInteractive ?: true) }
    DisposableEffect(appContext) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        interactive = false
                        onHidden()
                    }
                    Intent.ACTION_SCREEN_ON -> interactive = true
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        val registered = runCatching {
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        }.isSuccess
        interactive = power?.isInteractive ?: true
        onDispose {
            if (registered) runCatching { appContext.unregisterReceiver(receiver) }
        }
    }
    return interactive
}

@Composable
private fun rememberLifecycleStarted(lifecycle: Lifecycle, onHidden: () -> Unit): Boolean {
    var started by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (!started) onHidden()
        }
        lifecycle.addObserver(observer)
        started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return started
}

@Composable
private fun CanvasVideo(
    validUrl: String,
    isPlaying: Boolean,
    opacity: Float,
    fadeBottom: Boolean,
    allowOnWeakChipset: Boolean,
    modifier: Modifier,
    attempt: ArtworkAttempt?,
    circle: Boolean,
    song: SongClock?,
    forceFit: Boolean,
) {
    val motion = LocalDazzitMotion.current
    val systemOff = systemMotionOff()
    val deepPerf = LocalDeepPerformanceMode.current
    val context = LocalContext.current
    val weakChipset = remember(context) { LowEndChipsetProfile.detect(context).isWeakChipset }
    val lowRam = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true ||
            LowEndChipsetProfile.detect(context).totalRamMb in 1L..3200L
    }
    val decoderRef = remember { AtomicReference<CanvasDecoder?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    // The frame clock can stop before Compose disposes effects. Tear down on
    // the event itself and reopen even if stop and start coalesce into one frame.
    fun hide() {
        decoderRef.getAndSet(null)?.let {
            it.release()
            generation++
        }
    }
    val screenInteractive = rememberScreenInteractive(::hide)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleStarted = rememberLifecycleStarted(lifecycle, ::hide)
    // Seeking pauses the song for a moment. Hold the picture instead of opening the clip again.
    var held by remember { mutableStateOf(isPlaying) }
    LaunchedEffect(isPlaying, screenInteractive, lifecycleStarted) {
        if (!isPlaying && held && screenInteractive && lifecycleStarted) delay(PAUSE_HOLD_MS)
        held = isPlaying
    }
    val eligible = artworkVideoPlaybackAllowed(
        enabled = true,
        isPlaying = isPlaying || held,
        screenInteractive = screenInteractive,
        lifecycleStarted = lifecycleStarted,
        weakChipset = weakChipset,
        explicitOptIn = allowOnWeakChipset,
    )

    remember(context) { AudioUiEnhancementPrefs.ensureLoaded(context) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()
    val fit by rememberUpdatedState(forceFit || prefs.fitArtworkNoCrop)
    var phase by remember { mutableStateOf(CanvasPhase.PREPARING) }
    var surfaceTexture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var texture by remember { mutableStateOf<TextureView?>(null) }
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }
    var viewWidth by remember { mutableIntStateOf(0) }
    var viewHeight by remember { mutableIntStateOf(0) }
    val cacheKey = remember(validUrl, attempt) {
        attempt?.clip?.picture?.videoId?.takeIf { it.isNotBlank() }?.let { "mv:$it" }
            ?: validUrl.takeIf { it.isNotEmpty() }
            ?: attempt?.trackId?.takeIf { it.isNotBlank() }?.let { "track:$it" }
    }
    val cachedBars = remember(cacheKey) { cacheKey?.let(VideoBarCache.shared::get) }
    var detectedBars by remember(cacheKey) { mutableStateOf(cachedBars ?: VideoBars.NONE) }
    var barDetectDone by remember(cacheKey) { mutableStateOf(cachedBars != null) }
    var animateBarZoom by remember(cacheKey) { mutableStateOf(false) }
    val transformMatrix = remember { Matrix() }
    // Artwork wins over an ambient Canvas. During transitions only the front
    // surface can own the decoder, and the previous surface resumes on return.
    val slot = remember { CanvasSlot(attempt != null) }
    DisposableEffect(slot, eligible, surfaceTexture) {
        if (eligible && surfaceTexture != null) canvasSlots.add(slot)
        onDispose { canvasSlots.remove(slot) }
    }
    val shouldRun = eligible && (canvasSlots.lastOrNull { it.artwork } ?: canvasSlots.lastOrNull()) === slot
    val currentShouldRun by rememberUpdatedState(shouldRun)
    val currentIsPlaying by rememberUpdatedState(isPlaying)
    CastVideoLight(texture, visible = phase == CanvasPhase.VISIBLE && shouldRun, isPlaying = shouldRun && isPlaying)

    val animatedAlpha by animateFloatAsState(
        targetValue = if (shouldRun) phase.targetAlpha(opacity) else 0f,
        animationSpec = motion.tweenSpec(420),
        label = "spotifyCanvasFade",
    )
    val targetZoom = videoBarZoom(viewWidth, viewHeight, videoWidth, videoHeight, detectedBars, fit, circle)
    val animatedZoom by animateFloatAsState(
        targetValue = targetZoom,
        animationSpec = if (animateBarZoom && motion.enabled && !systemOff) motion.smoothSpringSpec() else snap(),
        label = "videoBarZoom",
    )
    val currentZoom by rememberUpdatedState(animatedZoom)

    fun transform(tv: TextureView) {
        val scale = artworkScale(tv.width, tv.height, videoWidth, videoHeight, fit, circle) ?: return
        val zoom = currentZoom
        transformMatrix.setScale(scale.x * zoom, scale.y * zoom, tv.width * 0.5f, tv.height * 0.5f)
        tv.setTransform(transformMatrix)
    }

    val skipBarDetect = deepPerf || lowRam || fit || circle || cacheKey == null || barDetectDone
    LaunchedEffect(cacheKey, texture, phase, skipBarDetect, lifecycle) {
        if (skipBarDetect || phase != CanvasPhase.VISIBLE) return@LaunchedEffect
        val tv = texture ?: return@LaunchedEffect
        val size = VideoBarLimits.SAMPLE_SIZE
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val session = VideoBarSession()
        try {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                if (session.done) return@repeatOnLifecycle
                delay(400L)
                while (!session.done) {
                    if (!currentShouldRun || !currentIsPlaying) {
                        snapshotFlow { currentShouldRun && currentIsPlaying }.first { it }
                        continue
                    }
                    if (tv.isAvailable && tv.width > 0 && tv.height > 0) {
                        val copied = runCatching { tv.getBitmap(bitmap) != null }.getOrDefault(false)
                        if (copied) {
                            bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
                            val sample = withContext(Dispatchers.Default) {
                                measureVideoBars(pixels, size, size)
                            }
                            session.offer(sample)?.let { decided ->
                                VideoBarCache.shared.put(cacheKey, decided)
                                if (!decided.isEmpty) {
                                    animateBarZoom = true
                                    detectedBars = decided
                                }
                                barDetectDone = true
                                return@repeatOnLifecycle
                            }
                        }
                    }
                    delay(700L)
                }
            }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    LaunchedEffect(fit, circle, texture) { texture?.let(::transform) }
    LaunchedEffect(surfaceTexture, shouldRun, phase, isPlaying, generation) {
        if (!shouldRun || !isPlaying || phase == CanvasPhase.VISIBLE) return@LaunchedEffect
        delay(if (phase == CanvasPhase.PREPARING) 12_000L else 6_000L)
        decoderRef.getAndSet(null)?.release()
        attempt?.fail(if (phase == CanvasPhase.PREPARING) ClipFailure.PREPARE else ClipFailure.NO_FRAME)
    }

    DisposableEffect(validUrl, surfaceTexture, shouldRun, generation) {
        val st = surfaceTexture
        phase = CanvasPhase.PREPARING
        videoWidth = 0
        videoHeight = 0
        if (!shouldRun || st == null) {
            onDispose {}
        } else {
            val decoder = runCatching {
                CanvasDecoder(context.applicationContext, validUrl, st, isPlaying, song,
                    picture = attempt?.clip?.picture,
                    shortSide = minOf(texture?.width ?: 0, texture?.height ?: 0),
                    constrained = weakChipset || !android.os.Process.is64Bit(),
                    onSize = { width, height, prepared ->
                        if (width > 0 && height > 0) {
                            videoWidth = width
                            videoHeight = height
                            texture?.let(::transform)
                        }
                        if (prepared) phase = CanvasPhase.PREPARED
                    },
                    onError = { reason ->
                        phase = CanvasPhase.PREPARING
                        attempt?.fail(reason)
                    },
                )
            }.getOrNull()
            if (decoder == null) {
                attempt?.fail(ClipFailure.PREPARE)
                onDispose {}
            } else {
                decoderRef.set(decoder)
                decoder.start()
                onDispose {
                    decoderRef.compareAndSet(decoder, null)
                    decoder.release()
                }
            }
        }
    }

    LaunchedEffect(isPlaying) { decoderRef.get()?.play(isPlaying) }

    DisposableEffect(Unit) {
        onDispose { decoderRef.getAndSet(null)?.release() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer {
                // Keep the transparent TextureView drawing until it actually posts a frame.
                alpha = if (shouldRun && phase != CanvasPhase.VISIBLE) 0.001f else animatedAlpha.coerceIn(0f, 1f)
                if (fadeBottom) compositingStrategy = CompositingStrategy.Offscreen
            }
            .then(if (forceFit) Modifier.background(Color.Black) else Modifier)
            .then(if (fadeBottom) Modifier.drawWithCache {
                val mask = Brush.verticalGradient(
                    0.52f to Color.Black,
                    0.72f to Color.Black.copy(alpha = 0.68f),
                    0.88f to Color.Black.copy(alpha = 0.22f),
                    1f to Color.Transparent,
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            } else Modifier)
            .testTag("spotify_canvas_backdrop"),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).apply {
                    val tv = this
                    isOpaque = false
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                            texture = tv
                            surfaceTexture = st
                            viewWidth = width
                            viewHeight = height
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                            viewWidth = width
                            viewHeight = height
                            if (phase == CanvasPhase.PREPARING) return
                            transform(tv)
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            decoderRef.getAndSet(null)?.release()
                            if (surfaceTexture === st) surfaceTexture = null
                            if (texture === tv) {
                                texture = null
                                viewWidth = 0
                                viewHeight = 0
                            }
                            phase = CanvasPhase.PREPARING
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                            if (surfaceTexture === st && videoWidth > 0 && videoHeight > 0 &&
                                phase == CanvasPhase.PREPARED && decoderRef.get() != null
                            ) phase = phase.onFrame()
                        }
                    }
                }
            },
            update = { tv ->
                if (phase != CanvasPhase.PREPARING && videoWidth > 0 && videoHeight > 0) {
                    transform(tv)
                }
            },
        )
    }
}

private const val PAUSE_HOLD_MS = 10_000L
private const val FOLLOW_STEP_MS = 500L

private class CanvasSlot(val artwork: Boolean)
private val canvasSlots = androidx.compose.runtime.mutableStateListOf<CanvasSlot>()
// A single queue also serializes asynchronous release before the next open.
private val canvasWorker by lazy { Handler(HandlerThread("ArtworkDecoder").apply { start() }.looper) }
// Worker-only. Different windows may commit their Compose effects in either order.
private var activeDecoder: CanvasDecoder? = null

private class CanvasDecoder(
    private val context: Context,
    private val url: String,
    surfaceTexture: SurfaceTexture,
    playing: Boolean,
    private val song: SongClock?,
    private val picture: MusicVideoSession?,
    private val shortSide: Int,
    private val constrained: Boolean,
    private val onSize: (Int, Int, Boolean) -> Unit,
    private val onError: (ClipFailure) -> Unit,
) {
    private val released = AtomicBoolean(false)
    private val reads = kotlinx.coroutines.Job()
    private val main = Handler(Looper.getMainLooper())
    private val surface = Surface(surfaceTexture)
    private val worker = canvasWorker
    private var source: PictureSource? = null
    private var player: MediaPlayer? = null

    // Only the worker thread touches these.
    private var wanted = playing
    private var ready = false
    private var running = false
    private var completedAt: Long? = null
    private val follow = VideoFollow()
    private var rate = 1f
    private var rejectedRate: Float? = null
    private var following = false
    private val keepUp = object : Runnable {
        override fun run() {
            val mp = player ?: return
            if (released.get() || !wanted) return
            runCatching { advance(mp) }.onFailure { fail(ClipFailure.DECODE) }
                .onSuccess { worker.postDelayed(this, FOLLOW_STEP_MS) }
        }
    }

    // Setting nonzero playback params also starts a prepared player. Only do
    // this while wanted, and never chase drift at a rate the decoder refused.
    private fun matchRate(mp: MediaPlayer, speed: Float): Boolean {
        if (speed == rate) return true
        if (speed !in 0.75f..1.25f || speed == rejectedRate) return false
        return runCatching {
            mp.playbackParams = mp.playbackParams.setSpeed(speed)
            running = true
            check(kotlin.math.abs(mp.playbackParams.speed - speed) < 0.001f)
            rate = speed
            rejectedRate = null
            true
        }.getOrElse { rejectedRate = speed; false }
    }

    private fun advance(mp: MediaPlayer) {
        val clock = song
        val duration = mp.duration.toLong()
        if (clock == null) return
        val position = clock.position()
        completedAt?.let { end ->
            // Hold the final frame until repeat or a seek returns to the song.
            if (position >= end - 300L) return
            completedAt = null
            follow.reset()
        }
        val matches = followsSong(duration, clock.durationMs(), fullVideo = picture != null)
        val ending = follow.holdEnding(position, duration.takeIf { matches }) { lastFrame ->
            if (mp.isLooping) mp.isLooping = false
            pause(mp)
            mp.seekTo(lastFrame, MediaPlayer.SEEK_CLOSEST)
        }
        if (ending) return
        val speed = if (matches) clock.speed() else 1f
        val changed = rate != speed
        val follows = matchRate(mp, speed) && matches
        if (matches && !follows && picture != null) {
            fail(ClipFailure.START)
            return
        }
        if (follows != following || changed) follow.reset()
        following = follows
        if (mp.isLooping == follows) mp.isLooping = !follows
        if (follows) {
            follow.target(SystemClock.elapsedRealtime(), position, mp.currentPosition.toLong(), speed)
                ?.let { mp.seekTo(it.coerceIn(0L, (duration - 500L).coerceAtLeast(0L)), MediaPlayer.SEEK_CLOSEST) }
            if (picture != null && follow.stalled) {
                fail(ClipFailure.NO_FRAME)
                return
            }
        }
        // isPlaying can go false during buffering. Never repeatedly issue start()
        // while a slow source is fetching the next range.
        if (!running) {
            mp.start()
            running = true
        }
    }

    private fun pause(mp: MediaPlayer) {
        if (running) mp.pause()
        running = false
        follow.reset()
    }

    private fun resume(mp: MediaPlayer) {
        if (!wanted) return
        if (song != null && (picture != null || mp.duration > 45_000)) keepUp.run()
        else {
            mp.start()
            running = true
        }
    }

    fun play(on: Boolean) {
        if (released.get()) return
        worker.post {
            if (wanted == on) return@post
            wanted = on
            follow.reset()
            val mp = player
            if (!released.get() && ready && mp != null) runCatching {
                worker.removeCallbacks(keepUp)
                if (on) resume(mp) else pause(mp)
            }.onFailure { fail(ClipFailure.DECODE) }
        }
    }

    private fun fail(reason: ClipFailure) {
        main.post {
            if (!released.get()) {
                release()
                onError(reason)
            }
        }
    }

    // Opening a content provider or network data source can block. Keep all
    // player operations, including disposal, serialized away from audio and UI.
    fun start() {
        worker.post {
            if (released.get()) return@post
            runCatching {
                activeDecoder?.closeOnWorker()
                activeDecoder = this@CanvasDecoder
                val mp = MediaPlayer()
                player = mp
                mp.setSurface(surface)
                mp.setVolume(0f, 0f)
                mp.isLooping = true
                if (picture != null) {
                    val height = pictureHeight(shortSide, constrained, ArtworkVideo.network(context) != VideoNetwork.WIFI)
                    val data = PictureSource(picture, height, reads) { fail(ClipFailure.DECODE) }
                    source = data
                    if (!released.get()) mp.setDataSource(data)
                } else if (url.startsWith("content:", true) || url.startsWith("file:", true)) {
                    mp.setDataSource(context, android.net.Uri.parse(url))
                } else mp.setDataSource(url)
                if (released.get()) return@post
                mp.setOnVideoSizeChangedListener { _, w, h ->
                    main.post { if (!released.get()) onSize(w, h, false) }
                }
                mp.setOnPreparedListener { opened ->
                    if (!released.get()) runCatching {
                        val w = opened.videoWidth
                        val h = opened.videoHeight
                        main.post { if (!released.get()) onSize(w, h, true) }
                        ready = true
                        resume(opened)
                    }.onFailure { fail(ClipFailure.START) }
                }
                mp.setOnCompletionListener {
                    if (!released.get() && following) {
                        running = false
                        completedAt = song?.position()
                    }
                }
                mp.setOnErrorListener { _, _, extra ->
                    fail(if (extra == MediaPlayer.MEDIA_ERROR_MALFORMED) ClipFailure.MALFORMED else ClipFailure.DECODE)
                    true
                }
                mp.prepareAsync()
            }.onFailure { fail(ClipFailure.PREPARE) }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        // A pending range or renewal may be holding up the worker or a binder thread.
        reads.cancel()
        worker.post { closeOnWorker() }
    }

    private var closed = false
    private fun closeOnWorker() {
        if (closed) return
        closed = true
        released.set(true)
        reads.cancel()
        worker.removeCallbacks(keepUp)
        runCatching { player?.release() }
        player = null
        surface.release()
        source?.close()
        source = null
        if (activeDecoder === this) activeDecoder = null
    }
}
