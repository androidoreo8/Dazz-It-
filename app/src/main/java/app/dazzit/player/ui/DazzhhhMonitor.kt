package app.dazzit.player.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.dsp.DazzhhhLive
import app.dazzit.player.stream.dacit.ReceiverPath
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.DazzhhhReading
import uniffi.dazzit_core.DazzhhhSession

internal enum class NoiseStatus(val message: String) {
    PAUSED("Paused"),
    LISTENING("Listening"),
    PERMISSION("Allow microphone access to listen."),
    BUSY("Microphone in use."),
    POWER("Paused by Battery Saver."),
    UNAVAILABLE("Phone microphone unavailable."),
    ROUTE("Waiting for headphone playback."),
    LEAK("Stopped because the microphone mostly heard your music."),
}

/** Called only by a resumed activity. No microphone service, files or network. */
internal class DazzhhhMonitor(private val vm: DazzitViewModel) {
    val status = MutableStateFlow(NoiseStatus.PAUSED)
    val bands = MutableStateFlow<DazzhhhReading?>(null)
    private val owner = Mutex()
    private val app get() = vm.getApplication<Application>()
    private val audio get() = vm.audioManager
    private val power by lazy { app.getSystemService(PowerManager::class.java)!! }
    private var leakKey: String? = null

    fun retry(key: String) {
        if (leakKey == key) leakKey = null
    }

    suspend fun observe() = owner.withLock {
        vm.uiState.map { it.noiseRoute() }.distinctUntilChanged().collectLatest { key ->
            status.value = NoiseStatus.PAUSED
            if (key == null) return@collectLatest
            if (key == leakKey) {
                status.value = NoiseStatus.LEAK
                return@collectLatest
            }
            while (true) {
                val result = try {
                    val blocked = withContext(Dispatchers.IO) { blocked(key, null) }
                    blocked ?: start(key)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    NoiseStatus.UNAVAILABLE
                } catch (_: LinkageError) {
                    NoiseStatus.UNAVAILABLE
                }
                status.value = result
                if (result == NoiseStatus.LEAK) leakKey = key
                if (result != NoiseStatus.BUSY && result != NoiseStatus.POWER) break
                delay(1500)
            }
        }
    }

    private fun publish(live: DazzhhhLive?) {
        vm._uiState.update { it.copy(noiseSession = live) }
        vm.syncDspChain()
        vm.syncMediaSession(force = true)
    }

    private suspend fun start(key: String): NoiseStatus {
        val session = DazzhhhSession()
        val live = DazzhhhLive(key, session)
        try {
            publish(live)
            return withContext(Dispatchers.IO) {
                // A bitstream, an idle decoder or a missing native PCM path must
                // never open a microphone merely because a switch was saved.
                val deadline = SystemClock.elapsedRealtime() + 2000
                while (!session.playing()) {
                    if (SystemClock.elapsedRealtime() >= deadline) return@withContext NoiseStatus.ROUTE
                    delay(50)
                }
                blocked(key, null) ?: capture(key, session)
            }
        } finally {
            bands.value = null
            status.value = NoiseStatus.PAUSED
            live.close()
            // The output fades the help away before its stage is removed.
            withContext(NonCancellable) { delay(250) }
            publish(null)
        }
    }

    private fun blocked(key: String, record: AudioRecord?): NoiseStatus? {
        val state = vm.uiState.value
        if (state.noiseRoute() != key || !power.isInteractive) return NoiseStatus.PAUSED
        if (power.isPowerSaveMode) return NoiseStatus.POWER
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return NoiseStatus.PERMISSION
        }
        if (audio.mode != AudioManager.MODE_NORMAL || audio.isMicrophoneMute) return NoiseStatus.BUSY
        val rx = vm.dacItRx.get()
        val path = rx?.options?.preferences?.path ?: ReceiverPath.AUTO
        if (rx?.exclusive == true || (path != ReceiverPath.AUTO && path != ReceiverPath.SYSTEM)) {
            return NoiseStatus.ROUTE
        }
        // Inventory alone cannot prove that a connected headset is playing.
        val output = state.outputFacts ?: return NoiseStatus.ROUTE
        if (output.deviceType != OutputDeviceType.USB_DAC || vm.directUsbId() == null) {
            val port = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).singleOrNull { it.id == output.deviceId }
            when (port?.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE -> Unit
                else -> return NoiseStatus.ROUTE
            }
            if (rx == null && state.activeTrack?.id?.startsWith("peer:") != true &&
                vm.androidMainPorts().singleOrNull() != output.deviceId
            ) return NoiseStatus.ROUTE
        }
        val clients = audio.activeRecordingConfigurations
        if (record == null) return if (clients.isEmpty()) null else NoiseStatus.BUSY
        if (clients.size != 1 || (Build.VERSION.SDK_INT >= 29 && clients.single().isClientSilenced)) {
            return NoiseStatus.BUSY
        }
        if (record.routedDevice?.type != AudioDeviceInfo.TYPE_BUILTIN_MIC) return NoiseStatus.UNAVAILABLE
        return null
    }

    @SuppressLint("MissingPermission") // Checked immediately before creation and for every frame.
    private suspend fun capture(key: String, session: DazzhhhSession): NoiseStatus {
        val phone = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC } ?: return NoiseStatus.UNAVAILABLE
        val channel = AudioFormat.CHANNEL_IN_MONO
        val pcm = AudioFormat.ENCODING_PCM_16BIT
        val min = AudioRecord.getMinBufferSize(16000, channel, pcm)
        if (min <= 0) return NoiseStatus.UNAVAILABLE
        val frame = ByteArray(1600)
        val input = ByteBuffer.allocateDirect(frame.size)
        val recorder = AudioRecord(MediaRecorder.AudioSource.MIC, 16000, channel, pcm, maxOf(min, frame.size * 4))
        try {
            // Never request SCO, communication mode or a headset microphone.
            if (recorder.state != AudioRecord.STATE_INITIALIZED || !recorder.setPreferredDevice(phone)) {
                return NoiseStatus.UNAVAILABLE
            }
            currentCoroutineContext().ensureActive()
            blocked(key, null)?.let { return it }
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) return NoiseStatus.UNAVAILABLE
            status.value = NoiseStatus.LISTENING
            var nextMeter = 0L
            var count = 0
            var lastFrame = SystemClock.elapsedRealtime()
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = recorder.read(input, frame.size - count, AudioRecord.READ_NON_BLOCKING)
                if (n < 0) return NoiseStatus.UNAVAILABLE
                input.rewind()
                input.get(frame, count, n)
                count += n
                val now = SystemClock.elapsedRealtime()
                if (now - lastFrame > 500) return NoiseStatus.UNAVAILABLE
                if (count < frame.size) {
                    delay(10)
                    continue
                }
                lastFrame = now
                blocked(key, recorder)?.let { return it }
                if (!session.playing()) return NoiseStatus.ROUTE
                val state = vm.uiState.value
                val fit = state.settings.headphoneRooms[key]
                val reading = session.listen(
                    frame, fit.compensation.strength, fit.ears.seal.isolationDb, fit.ears.shadow, state.volume,
                )
                frame.fill(0)
                input.rewind()
                input.put(frame)
                count = 0
                if (reading.leakage) return NoiseStatus.LEAK
                if (now >= nextMeter) {
                    bands.value = reading
                    nextMeter = now + 200
                }
            }
        } finally {
            frame.fill(0)
            input.rewind()
            input.put(frame)
            runCatching { recorder.stop() }
            recorder.release()
        }
    }
}
