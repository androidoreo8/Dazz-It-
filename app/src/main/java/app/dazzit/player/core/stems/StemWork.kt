package app.dazzit.player.core.stems

import ai.onnxruntime.OrtException
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.core.QuietWork
import app.dazzit.player.hardware.PlaybackDiagnosticsLog
import app.dazzit.player.hardware.transferToRust
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.dazzit_core.PlayerException
import uniffi.dazzit_core.StemPreparation
import uniffi.dazzit_core.StemRequest

internal enum class StemPause(val label: String) {
    Playback("Paused during playback"),
    Memory("Waiting for free memory"),
    Heat("Waiting to cool down"),
    Saver("Waiting for battery saver to turn off"),
    Charge("Waiting for power"),
}

internal fun stemPause(
    playing: Boolean, hot: Boolean, saver: Boolean, slow: Boolean, charging: Boolean, anyTime: Boolean,
    lowMemory: Boolean = false,
): StemPause? = when {
    playing -> StemPause.Playback
    lowMemory -> StemPause.Memory
    hot -> StemPause.Heat
    saver -> StemPause.Saver
    slow && !charging && !anyTime -> StemPause.Charge
    else -> null
}

internal data class StemProgress(
    val id: String,
    val percent: Int = 0,
    val pause: StemPause? = null,
    val error: String? = null,
    val running: Boolean = true,
)

// Only accept the fixed Rust commit diagnostics. Arbitrary decoder messages
// and stacks can include media addresses and private model paths.
private val commitDetail = Regex("(nonfinite|length|state|range) stem=(all|vocals|drums|bass|other) count=[0-9]{1,10}")

internal data class StemFailure(val log: String, val message: String)

internal const val MIN_PREP_MEMORY_CLASS_MB = 128
internal const val MIN_PREP_TOTAL_RAM_MB = 1800L
internal const val MIN_PREP_AVAIL_MB = 384L
internal const val MIN_PREP_PAUSE_AVAIL_MB = 280L

internal data class StemDeviceFacts(
    val lowRamDevice: Boolean,
    val memoryClassMb: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val thresholdMb: Long,
    val freeStorageBytes: Long,
    val neededStorageBytes: Long,
)

internal fun stemRefusal(facts: StemDeviceFacts): String? = when {
    facts.lowRamDevice -> "This device does not have enough memory for Mixxit+."
    facts.memoryClassMb in 1 until MIN_PREP_MEMORY_CLASS_MB ->
        "This device does not have enough memory for Mixxit+."
    facts.totalRamMb in 1 until MIN_PREP_TOTAL_RAM_MB ->
        "This device does not have enough memory for Mixxit+."
    facts.availableRamMb > 0L && facts.availableRamMb < facts.thresholdMb + MIN_PREP_AVAIL_MB ->
        "Close other apps to free memory for Mixxit+."
    facts.neededStorageBytes > 0L && facts.freeStorageBytes < facts.neededStorageBytes ->
        "Not enough free storage to prepare this song."
    else -> null
}

internal fun stemDeviceFacts(context: Context, neededStorageBytes: Long = 0L): StemDeviceFacts {
    val am = context.getSystemService(ActivityManager::class.java)
    val memory = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(memory)
    return StemDeviceFacts(
        lowRamDevice = am?.isLowRamDevice == true,
        memoryClassMb = am?.memoryClass ?: 0,
        totalRamMb = memory.totalMem shr 20,
        availableRamMb = memory.availMem shr 20,
        thresholdMb = memory.threshold shr 20,
        freeStorageBytes = stemRoot(context).usableSpace,
        neededStorageBytes = neededStorageBytes,
    )
}

internal fun stemFailure(stage: String, error: Throwable): StemFailure {
    if (error is PlayerException.Io && error.msg == "storage") {
        return StemFailure(
            "stage=$stage error=storage",
            "Not enough free storage to prepare this song.",
        )
    }
    val detail = (error as? PlayerException.Decode)?.msg?.takeIf { stage == "commit" && commitDetail.matches(it) }
    val nonfinite = detail?.startsWith("nonfinite ") == true
    val log = buildString {
        append("stage=${if (nonfinite) "nonfinite" else stage} error=${error.javaClass.name}")
        if (error is OrtException) append(" code=${error.code.name}")
        if (detail != null) append(" $detail")
    }
    return StemFailure(log, if (nonfinite) "The model produced invalid audio." else "Couldn't prepare this song.")
}

internal class StemWork(
    private val context: Context,
    private val scope: CoroutineScope,
    private val anyTime: () -> Boolean,
    private val playingId: () -> String?,
) {
    private val mutable = MutableStateFlow<StemProgress?>(null)
    val state = mutable.asStateFlow()
    private var job: Job? = null

    private fun pause(): StemPause? {
        val policy = AppPowerPolicy.state.value
        val power = context.getSystemService(PowerManager::class.java)
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val hot = temp >= 400 || (Build.VERSION.SDK_INT >= 29 && power != null &&
            power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE)
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
        return stemPause(
            policy.playing, hot, power?.isPowerSaveMode == true, policy.weakChipset,
            context.getSystemService(BatteryManager::class.java)?.isCharging == true, anyTime(),
            memory.lowMemory || (memory.totalMem > 0 && memory.availMem < memory.threshold + (MIN_PREP_PAUSE_AVAIL_MB shl 20)),
        )
    }

    fun cancel() {
        job?.cancel()
    }

    fun start(song: StemSong) {
        val model = StemPacks.state.value.model ?: return
        if (job?.isCompleted == false || !stemLocal(song.id, song.uri)) return
        val refusal = stemRefusal(stemDeviceFacts(context))
        if (refusal != null) {
            mutable.value = StemProgress(song.id, error = refusal, running = false)
            return
        }
        mutable.value = StemProgress(song.id)
        job = scope.launch(QuietWork) {
            var stage = "power"
            fun failed(error: Throwable) {
                val detail = stemFailure(stage, error)
                Log.w("Mixxit+", detail.log)
                PlaybackDiagnosticsLog.record("Mixxit+ preparation failed", detail.log)
                mutable.value = mutable.value?.copy(error = detail.message)
            }
            try {
                awaitPower()
                stage = "hash"
                val key = song.key(context, model)
                val root = StemPacks.directory(context)
                stage = "verify model"
                model.verify(root)
                stage = "media format"
                val request = request(song, key, model)
                awaitPower()
                stage = "descriptor"
                val fd = checkNotNull(context.contentResolver.openFileDescriptor(song.uri, "r"))
                stage = "decoder open"
                fd.use { it.transferToRust { raw -> StemPreparation(raw, request) } }.use { prep ->
                    stage = "reserve"
                    val playing = playingId()?.let { StemLibrary.lookup(context, it) }.orEmpty()
                    prep.reserve(1_000_000_000uL, stemRoot(context).usableSpace.toULong(), playing)
                    stage = "cache"
                    StemLibrary.remember(context, song.id, key, StemLibrary.levelsFor(context, key))
                    while (true) {
                        stage = "progress"
                        val percent = prep.progress().toInt()
                        mutable.value = StemProgress(song.id, percent)
                        if (percent >= 100) break
                        awaitPower()
                        stage = "align"
                        if (!prep.aligned()) continue
                        stage = "input"
                        val input = prep.input()
                        model.infer(context, root, input, ::awaitPower, { stage = it }) { index, bytes ->
                            awaitPower()
                            stage = "commit"
                            prep.commitStem(index.toUByte(), bytes)
                        }
                    }
                    stage = "close"
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                failed(error)
            } catch (error: LinkageError) {
                failed(error)
            }
        }.also { task ->
            task.invokeOnCompletion { mutable.value = mutable.value?.copy(running = false, pause = null) }
        }
    }

    private suspend fun awaitPower() {
        while (true) {
            currentCoroutineContext().ensureActive()
            val blocked = pause()
            if (mutable.value?.pause != blocked) mutable.value = mutable.value?.copy(pause = blocked)
            if (blocked == null) return
            delay(1500)
        }
    }

    // Read framework facts only. The Rust decoder owns trimming, CUE bounds and PCM.
    private fun request(song: StemSong, key: String, model: StemModel): StemRequest {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, song.uri, null)
            val format = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .first { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            check(extractor.drmInitData == null)
            fun trim(name: String) = if (format.containsKey(name)) format.getInteger(name).toUInt() else 0u
            // MediaStore may have rounded or stale timing. A whole FLAC's extractor
            // duration comes from the same STREAMINFO sample count Rust checks.
            val duration = if (song.start == 0L && song.end == 0L &&
                format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_FLAC &&
                format.containsKey(MediaFormat.KEY_DURATION)
            ) {
                (format.getLong(MediaFormat.KEY_DURATION) / 1000).takeIf { it > 0 } ?: song.duration
            } else song.duration
            return StemRequest(
                stemRoot(context).absolutePath, key, model.rate.toUInt(), model.window.toUInt(),
                model.overlap.toUInt(), model.fft.toUInt(), trim(MediaFormat.KEY_ENCODER_DELAY),
                trim(MediaFormat.KEY_ENCODER_PADDING), song.start.toULong(), song.end.toULong(),
                duration.toULong(),
            )
        } finally {
            extractor.release()
        }
    }
}
