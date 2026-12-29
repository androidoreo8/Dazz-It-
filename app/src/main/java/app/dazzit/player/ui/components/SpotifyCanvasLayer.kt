package app.dazzit.player.ui.components

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.hardware.ArtworkVideo
import app.dazzit.player.stream.spotify.SpotifyClient
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.awaitCancellation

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
) {
    val motion = LocalDazzitMotion.current
    if (!enabled || !motion.enabled || LocalDeepPerformanceMode.current || opacity <= 0f) return
    val validUrl = remember(canvasUrl) { canvasUrl?.trim()?.takeIf(::isAllowedCanvasVideoSource) } ?: return
    // AndroidView.factory only runs once per instance. A new source needs a fresh view and fade.
    key(validUrl) {
        CanvasVideo(validUrl, isPlaying, opacity, fadeBottom, modifier)
    }
}

internal enum class CanvasPhase {
    PREPARING, PREPARED, VISIBLE;

    fun onFrame(): CanvasPhase = if (this == PREPARED) VISIBLE else this
    fun targetAlpha(opacity: Float): Float = if (this == VISIBLE) opacity.coerceIn(0f, 1f) else 0f
}

@Composable
private fun CanvasVideo(validUrl: String, isPlaying: Boolean, opacity: Float, fadeBottom: Boolean, modifier: Modifier) {
    val motion = LocalDazzitMotion.current
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var phase by remember { mutableStateOf(CanvasPhase.PREPARING) }
    val isPrepared = phase != CanvasPhase.PREPARING
    var activeSurface by remember { mutableStateOf<Surface?>(null) }
    var texture by remember { mutableStateOf<TextureView?>(null) }
    CastVideoLight(texture, visible = phase == CanvasPhase.VISIBLE, isPlaying = isPlaying)

    val animatedAlpha by animateFloatAsState(
        targetValue = phase.targetAlpha(opacity),
        animationSpec = motion.tweenSpec(420),
        label = "spotifyCanvasFade",
    )

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(mediaPlayer, isPrepared, isPlaying, lifecycle) {
        val mp = mediaPlayer ?: return@LaunchedEffect
        if (!isPrepared || !isPlaying) return@LaunchedEffect
        // The song plays on with the screen off. The clip must not.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                runCatching { mp.start() }
                awaitCancellation()
            } finally {
                runCatching { mp.pause() }
            }
        }
    }

    fun releaseVideo() {
        val player = mediaPlayer
        mediaPlayer = null
        phase = CanvasPhase.PREPARING
        runCatching { player?.release() }
        runCatching { activeSurface?.release() }
        activeSurface = null
    }

    DisposableEffect(Unit) {
        onDispose { releaseVideo() }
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
                            val surface = Surface(st)
                            activeSurface = surface
                            texture = tv
                            runCatching {
                                val mp = MediaPlayer()
                                mediaPlayer = mp
                                mp.apply {
                                    setSurface(surface)
                                    setVolume(0f, 0f)
                                    isLooping = true
                                    if (validUrl.startsWith("content://", ignoreCase = true)) {
                                        setDataSource(ctx, android.net.Uri.parse(validUrl))
                                    } else {
                                        setDataSource(validUrl)
                                    }
                                    setOnVideoSizeChangedListener { player, vw, vh ->
                                        if (player === mediaPlayer) applyCenterCropTransform(tv, tv.width, tv.height, vw, vh)
                                    }
                                    setOnPreparedListener { readyPlayer ->
                                        if (readyPlayer !== mediaPlayer) return@setOnPreparedListener
                                        phase = CanvasPhase.PREPARED
                                        applyCenterCropTransform(
                                            tv,
                                            tv.width,
                                            tv.height,
                                            readyPlayer.videoWidth,
                                            readyPlayer.videoHeight,
                                        )
                                    }
                                    setOnInfoListener { player, what, _ ->
                                        if (player === mediaPlayer && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                                            phase = phase.onFrame()
                                        }
                                        false
                                    }
                                    setOnErrorListener { player, _, _ ->
                                        if (player === mediaPlayer) releaseVideo()
                                        true
                                    }
                                    prepareAsync()
                                }
                            }.onFailure { releaseVideo() }
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                            if (phase == CanvasPhase.PREPARING) return
                            val mp = mediaPlayer ?: return
                            applyCenterCropTransform(tv, width, height, mp.videoWidth, mp.videoHeight)
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            releaseVideo()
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
