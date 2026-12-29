package app.dazzit.player.core

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
data class SpeakerPeqBand(
    val freqHz: Float,
    val gainDb: Float,
    val q: Float,
)

@Serializable
data class SpeakerEqProfileState(
    val speakerProfileEnabled: Boolean = false,
    val speakerGeqBands: List<Float> = List(10) { 0f },
    val speakerPeqBands: List<SpeakerPeqBand> = defaultSpeakerPeqBands(),
    val lastMeasuredDb: List<Float> = emptyList(),
    val lastDisplayMeasuredDb: List<Float> = emptyList(),
    val lastMeasuredAtLabel: String = "",
    @Transient val isMeasuring: Boolean = false,
    @Transient val measureProgress: Float = 0f,
    @Transient val statusMessage: String = "Uncalibrated mic estimate — best for taming 60–500 Hz room modes.",
)

val SPEAKER_OCTAVE_BANDS_HZ = listOf(31.5f, 63f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)

// Extended 20 Hz – 20 kHz sweep for display only; auto-applied EQ corrections stay safely weighted to 40 Hz – 12 kHz.
val SPEAKER_DISPLAY_BANDS_HZ = listOf(20f, 31.5f, 63f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f, 20000f)

fun defaultSpeakerPeqBands(): List<SpeakerPeqBand> = listOf(
    SpeakerPeqBand(63f, 0f, 1.4f),
    SpeakerPeqBand(125f, 0f, 1.6f),
    SpeakerPeqBand(250f, 0f, 1.4f),
    SpeakerPeqBand(500f, 0f, 1.2f),
    SpeakerPeqBand(2000f, 0f, 1.0f),
    SpeakerPeqBand(6000f, 0f, 0.9f),
)

/**
 * Clean-room Speaker AutoEQ engine using the device's physical microphone (opt-in RECORD_AUDIO).
 * Plays a gentle log-sine sweep across octave bands, measures relative energy with Goertzel bins,
 * applies conservative smoothing (heavier >4 kHz for uncalibrated mics), and persists independent
 * Speaker PEQ & 10-band GEQ profiles separate from headphone/IEM presets.
 */
object SpeakerAutoEqEngine {
    private const val PREFS = "dazzit_speaker_eq_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_GEQ = "geq_bands"
    private const val KEY_PEQ = "peq_bands"
    private const val KEY_MEASURED = "measured_db"
    private const val KEY_DISPLAY_MEASURED = "display_measured_db"
    private const val KEY_LABEL = "measured_label"

    private val _state = MutableStateFlow(SpeakerEqProfileState())
    val state: StateFlow<SpeakerEqProfileState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val enabled = prefs.getBoolean(KEY_ENABLED, false)
            val geq = parseFloatArray(prefs.getString(KEY_GEQ, null), 10) ?: List(10) { 0f }
            val peq = parsePeqArray(prefs.getString(KEY_PEQ, null)) ?: defaultSpeakerPeqBands()
            val measured = parseFloatArray(prefs.getString(KEY_MEASURED, null), 10) ?: emptyList()
            val displayMeasured = parseFloatArray(prefs.getString(KEY_DISPLAY_MEASURED, null), 12) ?: emptyList()
            val label = prefs.getString(KEY_LABEL, "").orEmpty()
            _state.value = SpeakerEqProfileState(
                speakerProfileEnabled = enabled,
                speakerGeqBands = geq,
                speakerPeqBands = peq,
                lastMeasuredDb = measured,
                lastDisplayMeasuredDb = displayMeasured,
                lastMeasuredAtLabel = label,
            )
            loaded = true
        }
    }

    internal fun restore(context: Context, next: SpeakerEqProfileState) {
        check(!_state.value.isMeasuring)
        require(next.speakerGeqBands.size == 10 && next.speakerGeqBands.all { it in -12f..12f })
        require(next.speakerPeqBands.size == defaultSpeakerPeqBands().size && next.speakerPeqBands.all {
            it.freqHz in 25f..16000f && it.gainDb in -12f..12f && it.q in 0.3f..8f
        })
        require(next.lastMeasuredDb.size in setOf(0, 10) && next.lastDisplayMeasuredDb.size in setOf(0, 12))
        persist(context, next, sync = true)
        _state.value = next
        loaded = true
    }

    private fun persist(context: Context, s: SpeakerEqProfileState, sync: Boolean = false) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val peqArr = JSONArray().apply {
            s.speakerPeqBands.forEach { b ->
                put(
                    JSONObject().apply {
                        put("f", b.freqHz.toDouble())
                        put("g", b.gainDb.toDouble())
                        put("q", b.q.toDouble())
                    },
                )
            }
        }
        val edit = prefs.edit()
            .putBoolean(KEY_ENABLED, s.speakerProfileEnabled)
            .putString(KEY_GEQ, JSONArray(s.speakerGeqBands.map { it.toDouble() }).toString())
            .putString(KEY_PEQ, peqArr.toString())
            .putString(KEY_MEASURED, JSONArray(s.lastMeasuredDb.map { it.toDouble() }).toString())
            .putString(KEY_DISPLAY_MEASURED, JSONArray(s.lastDisplayMeasuredDb.map { it.toDouble() }).toString())
            .putString(KEY_LABEL, s.lastMeasuredAtLabel)
        if (sync) check(edit.commit()) else edit.apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        val next = _state.value.copy(speakerProfileEnabled = enabled)
        _state.value = next
        persist(context, next)
    }

    fun updateGeqBand(context: Context, index: Int, gainDb: Float) {
        ensureLoaded(context)
        if (index !in 0..9) return
        val clamped = gainDb.coerceIn(-12f, 12f)
        val updated = _state.value.speakerGeqBands.toMutableList().apply { this[index] = clamped }
        val next = _state.value.copy(speakerGeqBands = updated)
        _state.value = next
        persist(context, next)
    }

    fun updatePeqBand(context: Context, index: Int, freqHz: Float, gainDb: Float, q: Float) {
        ensureLoaded(context)
        val cur = _state.value.speakerPeqBands
        if (index !in cur.indices) return
        val updated = cur.toMutableList().apply {
            this[index] = SpeakerPeqBand(
                freqHz = freqHz.coerceIn(25f, 16000f),
                gainDb = gainDb.coerceIn(-12f, 12f),
                q = q.coerceIn(0.3f, 8.0f),
            )
        }
        val next = _state.value.copy(speakerPeqBands = updated)
        _state.value = next
        persist(context, next)
    }

    fun resetProfile(context: Context) {
        ensureLoaded(context)
        val next = SpeakerEqProfileState(
            speakerProfileEnabled = false,
            speakerGeqBands = List(10) { 0f },
            speakerPeqBands = defaultSpeakerPeqBands(),
            lastMeasuredDb = emptyList(),
            lastDisplayMeasuredDb = emptyList(),
            lastMeasuredAtLabel = "",
            statusMessage = "Speaker profile reset to flat.",
        )
        _state.value = next
        persist(context, next)
    }

    /**
     * Converts a 10-band measured relative SPL curve (dB) into conservative Speaker EQ corrections.
     * Heavier damping above 4 kHz prevents uncalibrated phone/tablet mics from boosting harsh treble.
     */
    fun computeCorrections(measuredDb: List<Float>): List<Float> {
        if (measuredDb.size != 10) return List(10) { 0f }
        // Reference level anchored around midrange (250–2000 Hz)
        val midRef = measuredDb.subList(3, 7).average().toFloat()
        val rawDeltas = measuredDb.mapIndexed { idx, level ->
            val diff = midRef - level
            val weight = when {
                idx in 1..4 -> 0.85f // 63–500 Hz room modes (strongest confidence)
                idx in 5..6 -> 0.65f // 1–2 kHz
                idx == 0 -> 0.35f    // sub-bass rolloff safety
                else -> 0.25f        // >4 kHz uncalibrated mic caution
            }
            (diff * weight).coerceIn(-8.0f, 4.5f)
        }
        // 3-tap light smoothing so adjacent filters stay natural
        return rawDeltas.mapIndexed { i, v ->
            val left = rawDeltas.getOrElse(i - 1) { v }
            val right = rawDeltas.getOrElse(i + 1) { v }
            ((left * 0.2f + v * 0.6f + right * 0.2f) * 10f).toInt() / 10f
        }
    }

    fun applyMeasuredCorrections(context: Context) {
        ensureLoaded(context)
        val measured = _state.value.lastMeasuredDb
        if (measured.size != 10) return
        val corrGeq = computeCorrections(measured)
        val peqFreqIndices = listOf(1, 2, 3, 4, 6, 8) // 63, 125, 250, 500, 2k, 8k
        val peqBands = peqFreqIndices.mapIndexed { idx, octIdx ->
            val q = if (octIdx in 1..4) 1.5f else 0.9f
            SpeakerPeqBand(
                freqHz = SPEAKER_OCTAVE_BANDS_HZ[octIdx],
                gainDb = corrGeq[octIdx].coerceIn(-8f, 4.5f),
                q = q,
            )
        }
        val next = _state.value.copy(
            speakerProfileEnabled = true,
            speakerGeqBands = corrGeq,
            speakerPeqBands = peqBands,
            statusMessage = "Applied conservative Speaker AutoEQ (uncalibrated estimate).",
        )
        _state.value = next
        persist(context, next)
    }

    @SuppressLint("MissingPermission")
    suspend fun runMicSweepMeasurement(context: Context) {
        ensureLoaded(context)
        if (_state.value.isMeasuring) return
        _state.value = _state.value.copy(
            isMeasuring = true,
            measureProgress = 0f,
            statusMessage = "Measuring room tones — keep device still…",
        )
        val result = withContext(Dispatchers.Default) {
            val sampleRate = 44100
            val toneSec = 0.28
            val toneSamples = (sampleRate * toneSec).toInt()
            val minRecBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(toneSamples * 2)
            val minPlayBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(toneSamples * 2)

            var recorder: AudioRecord? = null
            var player: AudioTrack? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.UNPROCESSED,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minRecBuf,
                ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
                    ?: AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minRecBuf,
                    )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    return@withContext Result.failure<List<Float>>(IllegalStateException("Microphone unavailable"))
                }
                player = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(minPlayBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                val measuredDisplayDb = MutableList(SPEAKER_DISPLAY_BANDS_HZ.size) { 0f }
                val playBuf = ShortArray(toneSamples)
                val recBuf = ShortArray(toneSamples)
                recorder.startRecording()
                player.play()

                for ((idx, freq) in SPEAKER_DISPLAY_BANDS_HZ.withIndex()) {
                    _state.value = _state.value.copy(
                        measureProgress = idx.toFloat() / SPEAKER_DISPLAY_BANDS_HZ.size.toFloat(),
                        statusMessage = "Sweeping ${if (freq >= 1000f) "${(freq / 1000f).toInt()} kHz" else "${freq.toInt()} Hz"}…",
                    )
                    val safeAmp = if (freq < 100f) 0.42 else 0.30
                    for (i in 0 until toneSamples) {
                        val env = when {
                            i < 400 -> i / 400.0
                            i > toneSamples - 400 -> (toneSamples - i) / 400.0
                            else -> 1.0
                        }
                        val v = sin(2.0 * PI * freq * i / sampleRate) * safeAmp * env
                        playBuf[i] = (v * Short.MAX_VALUE).toInt().toShort()
                    }
                    player.write(playBuf, 0, playBuf.size)
                    var readTotal = 0
                    while (readTotal < recBuf.size) {
                        val n = recorder.read(recBuf, readTotal, recBuf.size - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    val mag = goertzelMagnitude(recBuf, readTotal, sampleRate, freq)
                    measuredDisplayDb[idx] = (20.0 * log10(mag.coerceAtLeast(1e-5))).toFloat()
                }
                // Reference midrange (indices 4..7 = 250–2000 Hz in 12-point sweep)
                val midRef = measuredDisplayDb.subList(4, 8).average().toFloat()
                val normalizedDisplay = measuredDisplayDb.map { ((it - midRef) * 10f).toInt() / 10f }
                Result.success(normalizedDisplay)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                runCatching { player?.stop() }
                runCatching { player?.release() }
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
            }
        }

        result.fold(
            onSuccess = { displayCurve ->
                val stamp = java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.US).format(java.util.Date())
                // Slice middle 10 octave bands (31.5 Hz – 16 kHz) for safe AutoEQ computation.
                val eqCurve = if (displayCurve.size == 12) displayCurve.subList(1, 11) else displayCurve
                val next = _state.value.copy(
                    isMeasuring = false,
                    measureProgress = 1f,
                    lastMeasuredDb = eqCurve,
                    lastDisplayMeasuredDb = displayCurve,
                    lastMeasuredAtLabel = "Measured $stamp",
                    statusMessage = "20 Hz–20 kHz sweep complete (display full range; AutoEQ weighted safely to 40 Hz–12 kHz).",
                )
                _state.value = next
                persist(context, next)
            },
            onFailure = { err ->
                _state.value = _state.value.copy(
                    isMeasuring = false,
                    measureProgress = 0f,
                    statusMessage = "Measurement failed: ${err.message ?: "unknown error"}",
                )
            },
        )
    }

    private fun goertzelMagnitude(samples: ShortArray, count: Int, sampleRate: Int, targetFreqHz: Float): Double {
        if (count <= 0) return 0.0
        val omega = 2.0 * PI * targetFreqHz / sampleRate
        val coeff = 2.0 * cos(omega)
        var s0 = 0.0
        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until count) {
            val x = samples[i] / 32768.0
            s0 = x + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        val power = s1 * s1 + s2 * s2 - coeff * s1 * s2
        return sqrt(abs(power)) / count.toDouble()
    }

    private fun parseFloatArray(raw: String?, expectedSize: Int): List<Float>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONArray(raw)
            if (arr.length() != expectedSize) return null
            List(expectedSize) { arr.getDouble(it).toFloat() }
        }.getOrNull()
    }

    private fun parsePeqArray(raw: String?): List<SpeakerPeqBand>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONArray(raw)
            if (arr.length() == 0) return null
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                SpeakerPeqBand(
                    freqHz = obj.getDouble("f").toFloat(),
                    gainDb = obj.getDouble("g").toFloat(),
                    q = obj.getDouble("q").toFloat(),
                )
            }
        }.getOrNull()
    }
}
