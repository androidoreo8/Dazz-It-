package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.dazzit.player.core.dsp.AdvancedDsp
import app.dazzit.player.core.PeqPreset
import uniffi.dazzit_core.LocalSession
import uniffi.dazzit_core.Player
import java.util.concurrent.Executors

/** The original ViewModel owns queue, transitions, UI state and callbacks. */
class LocalAudioEngine(private val context: Context, audioManager: AudioManager) {
    init { DirectUsb.attach(context) }
    private val android = AndroidCodecEngine(context, audioManager)
    private val main = Handler(Looper.getMainLooper())
    private val native by lazy {
        Player().also { player ->
            player.setObserver(object : uniffi.dazzit_core.PlaybackObserver {
                override fun onStateChanged(state: uniffi.dazzit_core.PlaybackState) = Unit
                override fun onTrackEnded() = Unit
                override fun onOutputStatusChanged(status: uniffi.dazzit_core.OutputStatus) {
                    Log.d("DazzRust", "Native output: $status")
                }
                override fun onStreamStats(bufferMs: UInt, underruns: UInt) {
                    Log.d("DazzRust", "Underruns: $underruns")
                }
                override fun onError(message: String) = Unit
            })
        }
    }
    private data class Track(
        val uri:Uri, val direct: DirectUsb.Request?, val progress:(Long,Long)->Unit,
        val done:()->Unit, val error:(String)->Unit
    )
    private var track:Track?=null
    private var token:LocalSession?=null
    private var paused=false
    private var volume=0.68f
    private var duck=1f
    @Volatile private var generation=0L
    private var preset:PeqPreset?=null
    private val gain get()=volume*duck

    fun inspectUri(uri:Uri):LoadedTrackInfo = android.inspectUri(uri)

    private fun applyPreset() = AdvancedDsp.apply(native, preset)

    fun setEqPreset(preset: PeqPreset?) {
        this.preset = preset
        android.setEqPreset(preset)
        val active = track ?: return
        val session = token ?: return
        val tuned = preset?.tuned432 == true
        if (session.isTuned() == tuned) {
            applyPreset()
        } else {
            val position = session.cursor().positionMs.toLong()
            start(active, if (tuned) position * 55 / 54 else position * 54 / 55, 10)
        }
    }
    fun setVolume(volume01:Float) {
        volume=volume01.coerceIn(0f,1f)
        android.setVolume(volume)
        token?.setMixerGain(gain)
    }
    fun setDuckGain(gain01:Float) {
        duck=gain01.coerceIn(.15f,1f)
        android.setDuckGain(duck)
        token?.setMixerGain(gain)
    }
    fun pause() {
        paused=true
        token?.setPaused(true) ?: android.pause()
    }
    fun resume() {
        paused=false
        token?.setPaused(false) ?: android.resume()
    }
    fun seekTo(positionMs:Long) {
        val active=track ?: return android.seekTo(positionMs)
        val duration=token?.cursor()?.durationMs?.toLong() ?: 0L
        if(duration>0) start(active,positionMs.coerceIn(0,duration-1),0)
    }
    fun stop() {
        generation++
        main.removeCallbacks(poll)
        token?.stop()
        token=null
        track=null
        paused=false
        android.stop()
    }

    fun playUri(uri:Uri, fadeInMs:Long=0L, onPosition:(Long,Long)->Unit,
                onCompleted:()->Unit, onError:(String)->Unit) {
        stop()
        val next=Track(uri,DirectUsb.selected,onPosition,onCompleted,onError)
        start(next,0,fadeInMs)
    }

    private val poll=object:Runnable {
        override fun run() {
            val session=token ?: return
            val cursor=session.cursor()
            if(!paused && cursor.durationMs>0uL) track?.progress?.invoke(cursor.positionMs.toLong(),cursor.durationMs.toLong())
            if(session===token) main.postDelayed(this,100)
        }
    }

    private fun start(next:Track,offset:Long,fade:Long) {
        main.removeCallbacks(poll)
        token?.stop()
        val epoch=++generation
        val session=LocalSession.playbackSession(offset.toULong(), gain, fade.coerceIn(0L,10000L).toUInt(), preset?.tuned432 == true)
        token=session
        track=next
        session.setPaused(paused)
        applyPreset()
        main.post(poll)
        worker.execute {
            if (epoch != generation) {
                main.post { session.close() }
                return@execute
            }
            var fallback=false
            val result=runCatching {
                checkNotNull(context.contentResolver.openFileDescriptor(next.uri,"r")).use { fd ->
                    fallback=offset==0L && !uniffi.dazzit_core.supportsLocalDocument(fd.fd)
                }
                check(!fallback || next.direct == null) { "Direct TP65 requires stereo PCM WAV, FLAC or ALAC. Clear the request for Android playback." }
                if(!fallback && epoch == generation) {
                    checkNotNull(context.contentResolver.openFileDescriptor(next.uri,"r")).use { fd ->
                        if (next.direct != null) {
                            DirectUsb.play(context, next.direct) { usbFd, raw ->
                                native.playDirect(listOf(fd.fd), usbFd, raw, session)
                            }
                        } else {
                            Log.d("DazzRust","Starting Rust mixer session")
                            native.playLocal(listOf(fd.fd),session)
                        }
                    }
                }
            }
            if (epoch == generation && result.isFailure && next.direct != null) {
                Log.w("DazzRust", "Direct USB failed: ${result.exceptionOrNull()?.message}")
            }
            main.post {
                if(epoch==generation) {
                    main.removeCallbacks(poll)
                    track=null
                    token=null
                }
                session.close()
                if(epoch!=generation) return@post
                when {
                    result.isFailure -> next.error(result.exceptionOrNull()?.message ?: "Playback failed")
                    fallback -> {
                        Log.d("DazzRust","Android codec fallback")
                        android.playUri(next.uri,fade,
                            {p,d->main.post {if(epoch==generation && !paused) next.progress(p,d)}},
                            {main.post {if(epoch==generation) next.done()}},
                            {msg->main.post {if(epoch==generation) next.error(msg)}})
                        if(paused) android.pause()
                    }
                    else -> next.done()
                }
            }
        }
    }

    private companion object {
        // A replacement cannot start before the previous sink has drained and closed.
        val worker=Executors.newSingleThreadExecutor()
    }
}
