package app.dazzit.player.core.stems

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.core.LocalOnnxRuntime
import app.dazzit.player.core.QuietWork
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
import uniffi.dazzit_core.StemPreparation
import uniffi.dazzit_core.StemRequest

internal enum class StemPause(val label: String) {
    Playback("Paused during playback"),
    Heat("Waiting to cool down"),
    Saver("Waiting for battery saver to turn off"),
    Charge("Waiting for power"),
}

internal fun stemPause(
    playing: Boolean, hot: Boolean, saver: Boolean, slow: Boolean, charging: Boolean, anyTime: Boolean,
): StemPause? = when {
    playing -> StemPause.Playback
    hot -> StemPause.Heat
    saver -> StemPause.Saver
    slow && !charging && !anyTime -> StemPause.Charge
    else -> null
}

internal data class StemProgress(
    val id: String,
    val percent: Int = 0,
    val pause: StemPause? = null,
    val error: Boolean = false,
    val running: Boolean = true,
)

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
        return stemPause(
            policy.playing, hot, power?.isPowerSaveMode == true, policy.weakChipset,
            context.getSystemService(BatteryManager::class.java)?.isCharging == true, anyTime(),
        )
    }

    fun cancel() {
        job?.cancel()
    }

    fun start(song: StemSong) {
        val model = approvedStemModels.firstOrNull() ?: return
        if (job?.isCompleted == false || !stemLocal(song.id, song.uri)) return
        mutable.value = StemProgress(song.id)
        job = scope.launch(QuietWork) {
            try {
                awaitPower()
                val key = song.key(context, model)
                val file = model.installed(context)
                val request = request(song, key, model)
                awaitPower()
                val fd = checkNotNull(context.contentResolver.openFileDescriptor(song.uri, "r"))
                fd.use { it.transferToRust { raw -> StemPreparation(raw, request) } }.use { prep ->
                    val playing = playingId()?.let { StemLibrary.lookup(context, it) }.orEmpty()
                    prep.reserve(1_000_000_000uL, stemRoot(context).usableSpace.toULong(), playing)
                    StemLibrary.remember(context, song.id, key, StemLibrary.levelsFor(context, key))
                    mutable.value = StemProgress(song.id, prep.progress().toInt())
                    var pending: ByteArray? = null
                    while (prep.progress() < 100u) {
                        awaitPower()
                        if (!prep.aligned()) continue
                        val task = currentCoroutineContext()
                        // Release graph memory if playback starts or a power condition changes.
                        LocalOnnxRuntime.withSession(context, file) { env, session ->
                            while (prep.progress() < 100u && pause() == null) {
                                task.ensureActive()
                                val input = pending ?: prep.input().also { pending = it }
                                task.ensureActive()
                                if (pause() != null) break
                                val output = model.inference.run(env, session, model.inputShape, input)
                                task.ensureActive()
                                prep.commit(output)
                                pending = null
                                mutable.value = StemProgress(song.id, prep.progress().toInt())
                            }
                        }.getOrThrow()
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                mutable.value = mutable.value?.copy(error = true)
            } catch (_: LinkageError) {
                mutable.value = mutable.value?.copy(error = true)
            } finally {
                mutable.value = mutable.value?.copy(running = false, pause = null)
            }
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
            return StemRequest(
                stemRoot(context).absolutePath, key, model.rate.toUInt(), model.window.toUInt(),
                model.overlap.toUInt(), model.fft.toUInt(), trim(MediaFormat.KEY_ENCODER_DELAY),
                trim(MediaFormat.KEY_ENCODER_PADDING), song.start.toULong(), song.end.toULong(),
                song.duration.toULong(),
            )
        } finally {
            extractor.release()
        }
    }
}
