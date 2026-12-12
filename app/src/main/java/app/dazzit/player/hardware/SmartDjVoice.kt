package app.dazzit.player.hardware

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/**
 * Local on-device spoken Smart DJ transition voice using Android TextToSpeech.
 * Gracefully degrades to silent visual cues if TTS is unavailable.
 */
class SmartDjVoice(context: Context) {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var pendingCue: String? = null
    private var pendingOnStart: (() -> Unit)? = null
    private var pendingOnDone: (() -> Unit)? = null

    fun speakTransition(
        text: String,
        onSpeechStart: () -> Unit,
        onSpeechDone: () -> Unit,
    ) {
        if (text.isBlank()) return
        val engine = tts
        if (engine == null) {
            pendingCue = text
            pendingOnStart = onSpeechStart
            pendingOnDone = onSpeechDone
            initEngine()
            return
        }
        if (!isReady) {
            pendingCue = text
            pendingOnStart = onSpeechStart
            pendingOnDone = onSpeechDone
            return
        }
        dispatchUtterance(engine, text, onSpeechStart, onSpeechDone)
    }

    fun stopSpeaking() {
        pendingCue = null
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    fun release() {
        pendingCue = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        isReady = false
    }

    private fun initEngine() {
        try {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    try {
                        tts?.language = Locale.US
                        tts?.setSpeechRate(1.02f)
                        tts?.setPitch(0.98f)
                        isReady = true
                        val cue = pendingCue
                        val startCb = pendingOnStart
                        val doneCb = pendingOnDone
                        pendingCue = null
                        pendingOnStart = null
                        pendingOnDone = null
                        if (cue != null && startCb != null && doneCb != null) {
                            tts?.let { dispatchUtterance(it, cue, startCb, doneCb) }
                        }
                    } catch (_: Exception) {
                        isReady = false
                    }
                }
            }
        } catch (_: Exception) {
            isReady = false
        }
    }

    private fun dispatchUtterance(
        engine: TextToSpeech,
        text: String,
        onSpeechStart: () -> Unit,
        onSpeechDone: () -> Unit,
    ) {
        val utteranceId = UUID.randomUUID().toString()
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                if (id == utteranceId) onSpeechStart()
            }

            override fun onDone(id: String?) {
                if (id == utteranceId) onSpeechDone()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId) onSpeechDone()
            }

            override fun onError(id: String?, errorCode: Int) {
                if (id == utteranceId) onSpeechDone()
            }
        })
        try {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        } catch (_: Exception) {
            onSpeechDone()
        }
    }
}
