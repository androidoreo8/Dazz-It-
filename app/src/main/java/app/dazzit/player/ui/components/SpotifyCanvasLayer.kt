package app.dazzit.player.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.PowerManager
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import app.dazzit.player.hardware.animatedArtworkAllowed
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
    val isYoutubeFallback = runCatching {
        val parsed = java.net.URL(trimmed)
        parsed.protocol == "https" && parsed.host.endsWith(".googlevideo.com")
    }.getOrDefault(false)
    return isLocal || isYoutubeFallback || ArtworkVideo.isAppleClip(trimmed) || SpotifyClient.isAllowedSpotifyCanvasUrl(trimmed)
}

/** The clip for the song that is playing. Players draw it over their own cover. */
data class PlayingArtworkVideo(val url: String? = null, val isPlaying: Boolean = false)

val LocalArtworkVideo = androidx.compose.runtime.compositionLocalOf { PlayingArtworkVideo() }

/** Covers the artwork underneath with its clip. Draws nothing until the first frame is ready. */
@Composable
fun ArtworkVideoLayer(modifier: Modifier = Modifier) {
    val video = LocalArtworkVideo.current
    SpotifyCanvasBackdrop(
        canvasUrl = video.url,
        isPlaying = video.isPlaying,
        opacity = 1f,
        enabled = video.url != null,
        modifier = modifier.testTag("artwork_video"),
        // A URL only exists when Track Artwork Video was explicitly enabled in Settings.
        allowOnWeakChipset = true,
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
) {
    val motion = LocalDazzitMotion.current
    val context = LocalContext.current
    val weakChipset = remember(context) { LowEndChipsetProfile.detect(context).isWeakChipset }
    if (!enabled || !motion.enabled || LocalDeepPerformanceMode.current || opacity <= 0f) return
    if (!animatedArtworkAllowed(true, true, weakChipset, allowOnWeakChipset)) return
    val validUrl = remember(canvasUrl) { canvasUrl?.trim()?.takeIf(::isAllowedCanvasVideoSource) } ?: return
    // AndroidView.factory only runs once per instance. A new source needs a fresh view and fade.
    key(validUrl) {
        CanvasVideo(validUrl, isPlaying, opacity, fadeBottom, allowOnWeakChipset, modifier)
    }
}

internal enum class CanvasPhase {
    PREPARING, PREPARED, VISIBLE;

    fun onFrame(): CanvasPhase = if (this == PREPARED) VISIBLE else this
    fun targetAlpha(opacity: Float): Float = if (this == VISIBLE) opacity.coerceIn(0f, 1f) else 0f
}

@Composable
private fun rememberScreenInteractive(): Boolean {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val power = remember(appContext) { appContext.getSystemService(PowerManager::class.java) }
    var interactive by remember(appContext) { mutableStateOf(power?.isInteractive ?: true) }
    DisposableEffect(appContext) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> interactive = false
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
private fun rememberLifecycleStarted(lifecycle: Lifecycle): Boolean {
    var started by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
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
) {
    val motion = LocalDazzitMotion.current
    val context = LocalContext.current
    val weakChipset = remember(context) { LowEndChipsetProfile.detect(context).isWeakChipset }
    val screenInteractive = rememberScreenInteractive()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleStarted = rememberLifecycleStarted(lifecycle)
    val shouldRun = artworkVideoPlaybackAllowed(
        enabled = true,
        isPlaying = isPlaying,
        screenInteractive = screenInteractive,
        lifecycleStarted = lifecycleStarted,
        weakChipset = weakChipset,
        explicitOptIn = allowOnWeakChipset,
    )

    var phase by remember { mutableStateOf(CanvasPhase.PREPARING) }
    var surfaceTexture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var texture by remember { mutableStateOf<TextureView?>(null) }
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }
    val decoderRef = remember { AtomicReference<CanvasDecoder?>(null) }
    CastVideoLight(texture, visible = phase == CanvasPhase.VISIBLE && shouldRun, isPlaying = shouldRun)

    val animatedAlpha by animateFloatAsState(
        targetValue = if (shouldRun) phase.targetAlpha(opacity) else 0f,
        animationSpec = motion.tweenSpec(420),
        label = "spotifyCanvasFade",
    )

    DisposableEffect(validUrl, surfaceTexture, shouldRun) {
        val st = surfaceTexture
        if (!shouldRun || st == null) {
            phase = CanvasPhase.PREPARING
            onDispose {}
        } else {
            val decoder = runCatching {
                CanvasDecoder(
                    context = context.applicationContext,
                    url = validUrl,
                    surfaceTexture = st,
                    onVideoSize = { width, height ->
                        videoWidth = width
                        videoHeight = height
                        texture?.let { tv -> applyCenterCropTransform(tv, tv.width, tv.height, width, height) }
                    },
                    onPrepared = { player, width, height ->
                        videoWidth = width
                        videoHeight = height
                        phase = CanvasPhase.PREPARED
                        texture?.let { tv -> applyCenterCropTransform(tv, tv.width, tv.height, width, height) }
                        runCatching { player.start() }
                    },
                    onFrame = {
                        if (phase == CanvasPhase.PREPARED) phase = phase.onFrame()
                    },
                    onError = {
                        phase = CanvasPhase.PREPARING
                    },
                )
            }.getOrNull()
            if (decoder == null) {
                phase = CanvasPhase.PREPARING
                onDispose {}
            } else {
                decoderRef.set(decoder)
                phase = CanvasPhase.PREPARING
                decoder.start()
                onDispose {
                    decoderRef.compareAndSet(decoder, null)
                    decoder.release()
                    phase = CanvasPhase.PREPARING
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { decoderRef.getAndSet(null)?.release() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = animatedAlpha.coerceIn(0f, 1f)
                if (fadeBottom) compositingStrategy = CompositingStrategy.Offscreen
            }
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
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                            if (phase == CanvasPhase.PREPARING) return
                            applyCenterCropTransform(tv, width, height, videoWidth, videoHeight)
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            decoderRef.getAndSet(null)?.release()
                            if (surfaceTexture === st) surfaceTexture = null
                            if (texture === tv) texture = null
                            phase = CanvasPhase.PREPARING
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                            if (phase == CanvasPhase.PREPARED) phase = phase.onFrame()
                        }
                    }
                }
            },
        )
    }
}

private class CanvasDecoder(
    private val context: Context,
    private val url: String,
    surfaceTexture: SurfaceTexture,
    private val onVideoSize: (Int, Int) -> Unit,
    private val onPrepared: (MediaPlayer, Int, Int) -> Unit,
    private val onFrame: () -> Unit,
    private val onError: () -> Unit,
) {
    private val released = AtomicBoolean(false)
    private val player = MediaPlayer()
    private val surface = Surface(surfaceTexture)

    fun start() {
        runCatching {
            player.setSurface(surface)
            player.setVolume(0f, 0f)
            player.isLooping = true
            if (url.startsWith("content://", ignoreCase = true)) {
                player.setDataSource(context, android.net.Uri.parse(url))
            } else {
                player.setDataSource(url)
            }
            player.setOnVideoSizeChangedListener { _, width, height ->
                if (!released.get()) onVideoSize(width, height)
            }
            player.setOnPreparedListener { ready ->
                if (!released.get()) onPrepared(ready, ready.videoWidth, ready.videoHeight)
            }
            player.setOnInfoListener { _, what, _ ->
                if (!released.get() && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) onFrame()
                false
            }
            player.setOnErrorListener { _, _, _ ->
                if (!released.get()) onError()
                release()
                true
            }
            player.prepareAsync()
        }.onFailure { release() }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        runCatching { player.release() }
        runCatching { surface.release() }
    }
}

private fun applyCenterCropTransform(
    textureView: TextureView,
    viewWidth: Int,
    viewHeight: Int,
    videoWidth: Int,
    videoHeight: Int,
) {
    if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return
    val viewRatio = viewWidth.toFloat() / viewHeight.toFloat()
    val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()
    val scaleX: Float
    val scaleY: Float
    if (videoRatio > viewRatio) {
        scaleX = videoRatio / viewRatio
        scaleY = 1f
    } else {
        scaleX = 1f
        scaleY = viewRatio / videoRatio
    }
    val matrix = Matrix()
    matrix.setScale(scaleX, scaleY, viewWidth * 0.5f, viewHeight * 0.5f)
    textureView.setTransform(matrix)
}
