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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import app.dazzit.player.stream.spotify.SpotifyClient
import app.dazzit.player.ui.theme.LocalDazzitMotion

private fun isAllowedCanvasVideoSource(url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return false
    val isLocal = trimmed.startsWith("content://", ignoreCase = true) ||
        trimmed.startsWith("file://", ignoreCase = true)
    val isYoutubeFallback = trimmed.startsWith("https://", ignoreCase = true) &&
        (trimmed.contains(".googlevideo.com/", ignoreCase = true) ||
            trimmed.contains("youtube.com/", ignoreCase = true))
    return isLocal || isYoutubeFallback || SpotifyClient.isAllowedSpotifyCanvasUrl(trimmed)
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
) {
    val motion = LocalDazzitMotion.current
    val validUrl = remember(canvasUrl, enabled) {
        if (enabled && !canvasUrl.isNullOrBlank() && isAllowedCanvasVideoSource(canvasUrl)) {
            canvasUrl
        } else {
            null
        }
    }
    if (validUrl == null) return

    var mediaPlayer by remember(validUrl) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(validUrl) { mutableStateOf(false) }
    var activeSurface by remember(validUrl) { mutableStateOf<Surface?>(null) }

    val targetAlpha = if (isPrepared) opacity.coerceIn(0f, 1f) else 0f
    val animatedAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = motion.tweenSpec(420),
        label = "spotifyCanvasFade",
    )

    val deepPerf = LocalDeepPerformanceMode.current
    LaunchedEffect(mediaPlayer, isPrepared, isPlaying, motion.enabled, deepPerf) {
        val mp = mediaPlayer ?: return@LaunchedEffect
        if (!isPrepared) return@LaunchedEffect
        runCatching {
            if (isPlaying && motion.enabled && !deepPerf) {
                if (!mp.isPlaying) mp.start()
            } else {
                if (mp.isPlaying) mp.pause()
            }
        }
    }

    DisposableEffect(validUrl) {
        onDispose {
            runCatching {
                mediaPlayer?.apply {
                    if (isPlaying) stop()
                    reset()
                    release()
                }
            }
            mediaPlayer = null
            isPrepared = false
            runCatching { activeSurface?.release() }
            activeSurface = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = animatedAlpha }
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
                            runCatching {
                                val mp = MediaPlayer().apply {
                                    setSurface(surface)
                                    setVolume(0f, 0f)
                                    isLooping = true
                                    if (validUrl.startsWith("content://", ignoreCase = true)) {
                                        setDataSource(ctx, android.net.Uri.parse(validUrl))
                                    } else {
                                        setDataSource(validUrl)
                                    }
                                    setOnVideoSizeChangedListener { _, vw, vh ->
                                        applyCenterCropTransform(tv, tv.width.coerceAtLeast(width), tv.height.coerceAtLeast(height), vw, vh)
                                    }
                                    setOnPreparedListener { readyPlayer ->
                                        isPrepared = true
                                        applyCenterCropTransform(
                                            tv,
                                            tv.width.coerceAtLeast(width),
                                            tv.height.coerceAtLeast(height),
                                            readyPlayer.videoWidth,
                                            readyPlayer.videoHeight,
                                        )
                                        if (isPlaying && motion.enabled) {
                                            readyPlayer.start()
                                        }
                                    }
                                    setOnErrorListener { _, _, _ ->
                                        isPrepared = false
                                        true
                                    }
                                    prepareAsync()
                                }
                                mediaPlayer = mp
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                            val mp = mediaPlayer ?: return
                            applyCenterCropTransform(tv, width, height, mp.videoWidth, mp.videoHeight)
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            runCatching {
                                mediaPlayer?.apply {
                                    reset()
                                    release()
                                }
                            }
                            mediaPlayer = null
                            isPrepared = false
                            runCatching { activeSurface?.release() }
                            activeSurface = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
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
