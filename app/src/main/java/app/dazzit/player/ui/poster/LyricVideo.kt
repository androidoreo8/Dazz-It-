package app.dazzit.player.ui.poster

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.GLUtils
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Draws the timed card frame by frame into an MP4, with the chosen parts of the song when asked. */
internal object LyricVideo {
    private const val FPS = 30

    // Some older chips refuse a tall 1080p encoder.
    private val SIZES = listOf(1080 to 1920, 720 to 1280)

    suspend fun write(
        context: Context,
        file: File,
        spec: PosterSpec,
        segments: List<ClipSegment>,
        audio: Uri?,
        onProgress: (Float) -> Unit,
    ) {
        val sound = audio?.let { LyricAac.load(context, it, LyricPosterLogic.audioRanges(segments)) }
        val job = currentCoroutineContext()
        var failure: Exception? = null
        for ((width, height) in SIZES) {
            try {
                return encode(job, file, spec, segments, sound, width, height, onProgress)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error
            }
        }
        throw checkNotNull(failure)
    }

    /** Never suspends: the drawing context belongs to the thread that made it. */
    private fun encode(
        job: CoroutineContext,
        file: File,
        spec: PosterSpec,
        segments: List<ClipSegment>,
        sound: LyricAac?,
        width: Int,
        height: Int,
        onProgress: (Float) -> Unit,
    ) {
        val card = LyricPosterRenderer.card(spec, width / 1080f, segments)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_BIT_RATE, width * height * 3)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var surface: Surface? = null
        var gl: EncoderGl? = null
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()
            gl = EncoderGl(surface)
            val info = MediaCodec.BufferInfo()
            var track = -1
            var soundTrack = -1

            fun drain(ending: Boolean) {
                var idle = 0
                while (true) {
                    val output = codec.dequeueOutputBuffer(info, if (ending) 10_000L else 0L)
                    if (output == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!ending) return
                        job.ensureActive()
                        check(++idle < 500) { "Video encoder stalled" }
                    } else if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = muxer.addTrack(codec.outputFormat)
                        if (sound != null) soundTrack = muxer.addTrack(sound.format)
                        muxer.start()
                    } else if (output >= 0) {
                        idle = 0
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            // Keep both tracks close together, so the file starts playing at once.
                            sound?.write(muxer, soundTrack, info.presentationTimeUs)
                            muxer.writeSampleData(track, checkNotNull(codec.getOutputBuffer(output)), info)
                        }
                        codec.releaseOutputBuffer(output, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }

            sound?.rewind()
            val frames = (LyricPosterLogic.totalMs(segments) * FPS / 1000).toInt().coerceAtLeast(1)
            for (frame in 0 until frames) {
                job.ensureActive()
                drain(ending = false)
                canvas.drawBitmap(card.background, 0f, 0f, null)
                card.drawAt(canvas, frame * 1000L / FPS)
                gl.draw(bitmap, frame * 1_000_000_000L / FPS)
                onProgress((frame + 1f) / frames)
            }
            codec.signalEndOfInputStream()
            drain(ending = true)
            sound?.write(muxer, soundTrack, Long.MAX_VALUE)
            muxer.stop()
        } finally {
            gl?.release()
            codec.release()
            surface?.release()
            muxer.release()
            bitmap.recycle()
            card.background.recycle()
        }
    }
}

/** Hands finished pictures to a video encoder, each with its exact time. */
private class EncoderGl(surface: Surface) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private var context = EGL14.EGL_NO_CONTEXT
    private var window = EGL14.EGL_NO_SURFACE
    private var sized = false

    init {
        try {
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) { "No EGL" }
            val configs = arrayOfNulls<EGLConfig>(1)
            val found = IntArray(1)
            val wanted = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
            )
            check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, found, 0) && found[0] > 0) { "No EGL config" }
            context = EGL14.eglCreateContext(
                display, configs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
            )
            window = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(EGL14.eglMakeCurrent(display, window, window, context)) { "No EGL surface" }

            val program = GLES20.glCreateProgram()
            for ((type, code) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, code)
                GLES20.glCompileShader(shader)
                GLES20.glAttachShader(program, shader)
            }
            GLES20.glLinkProgram(program)
            val linked = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
            check(linked[0] == GLES20.GL_TRUE) { "No GL program" }
            GLES20.glUseProgram(program)
            val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
            corners.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
            val at = GLES20.glGetAttribLocation(program, "at")
            GLES20.glEnableVertexAttribArray(at)
            GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, corners)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0])
            for (filter in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) {
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, filter, GLES20.GL_LINEAR)
            }
            for (wrap in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) {
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, wrap, GLES20.GL_CLAMP_TO_EDGE)
            }
        } catch (error: Throwable) {
            release()
            throw error
        }
    }

    fun draw(bitmap: Bitmap, timeNs: Long) {
        if (sized) GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        else GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        if (!sized) GLES20.glViewport(0, 0, bitmap.width, bitmap.height)
        sized = true
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(display, window, timeNs)
        check(EGL14.eglSwapBuffers(display, window)) { "Video encoder stopped" }
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        window = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
        // The display is shared with the app's own drawing, so it is never terminated.
        EGL14.eglReleaseThread()
    }

    private companion object {
        const val VERTEX = "attribute vec2 at; varying vec2 uv;" +
            "void main() { uv = vec2(at.x + 1.0, 1.0 - at.y) * 0.5; gl_Position = vec4(at, 0.0, 1.0); }"
        const val FRAGMENT = "precision mediump float; varying highp vec2 uv; uniform sampler2D art;" +
            "void main() { gl_FragColor = vec4(texture2D(art, uv).rgb, 1.0); }"
    }
}
