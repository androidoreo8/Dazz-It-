package app.dazzit.player.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.hardware.UiSoundEngine
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Plays the soft set through a [SoundPool], like the other interface sounds: no audio focus,
 * no route or device choice. Callers check [interfaceSoundAllowed] first.
 */
object InterfaceSoundPlayer {

    private class Bank(val pool: SoundPool) {
        val ids = ConcurrentHashMap<InterfaceSound, Int>()
        val ready: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    }

    private class Pending(val channel: UiSoundOutputChannel, val sound: InterfaceSound, val volume: Float)

    private val limiter = InterfaceSoundLimiter()
    private val banks = ConcurrentHashMap<UiSoundOutputChannel, Bank>()
    private val loading: MutableSet<UiSoundOutputChannel> = ConcurrentHashMap.newKeySet()

    /** A settings preview asked for before its sound finished loading. */
    @Volatile
    private var pending: Pending? = null

    /** Makes the sounds once, off the main thread. */
    fun prepare(context: Context, channel: UiSoundOutputChannel) {
        if (banks.containsKey(channel) || !loading.add(channel)) return
        val app = context.applicationContext ?: context
        kotlin.concurrent.thread(start = true, isDaemon = true, name = "dazzit-interface-sounds") {
            runCatching { load(app, channel) }
            loading.remove(channel)
        }
    }

    private fun load(context: Context, channel: UiSoundOutputChannel) {
        val directory = File(context.cacheDir, "interface_sounds").apply { mkdirs() }
        val attributes = AudioAttributes.Builder()
            .setUsage(UiSoundEngine.audioUsageForChannel(channel))
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val bank = Bank(SoundPool.Builder().setMaxStreams(3).setAudioAttributes(attributes).build())
        bank.pool.setOnLoadCompleteListener { _, id, status ->
            if (status != 0) return@setOnLoadCompleteListener
            bank.ready.add(id)
            val waiting = pending
            if (waiting != null && waiting.channel == channel && bank.ids[waiting.sound] == id) {
                pending = null
                start(bank, id, waiting.volume, 1f)
            }
        }
        InterfaceSound.entries.forEach { sound ->
            val file = File(directory, "${channel.name}_${sound.name}.wav")
            file.writeBytes(InterfaceSoundSynth.wav(InterfaceSoundSynth.render(sound)))
            val id = bank.pool.load(file.absolutePath, 1)
            if (id > 0) bank.ids[sound] = id
        }
        banks[channel] = bank
    }

    fun play(
        context: Context,
        sound: InterfaceSound,
        channel: UiSoundOutputChannel,
        volume: Float,
        rate: Float = 1f,
    ) {
        val bank = banks[channel] ?: return prepare(context, channel)
        val id = bank.ids[sound]?.takeIf { it in bank.ready } ?: return
        if (!limiter.tryAcquire(sound, SystemClock.elapsedRealtime())) return
        start(bank, id, volume, rate)
    }

    /** Lets the user hear the set when they pick it, even on the very first load. */
    fun preview(context: Context, channel: UiSoundOutputChannel, volume: Float) {
        val sound = InterfaceSound.CONFIRM
        val bank = banks[channel]
        val id = bank?.ids?.get(sound)?.takeIf { it in bank.ready }
        if (bank != null && id != null) {
            start(bank, id, volume, 1f)
        } else {
            pending = Pending(channel, sound, volume)
            prepare(context, channel)
        }
    }

    private fun start(bank: Bank, id: Int, volume: Float, rate: Float) {
        val level = volume.coerceIn(0.05f, 1f)
        runCatching { bank.pool.play(id, level, level, 1, 0, rate.coerceIn(0.85f, 1.25f)) }
    }

    fun release() {
        pending = null
        banks.values.forEach { bank -> runCatching { bank.pool.release() } }
        banks.clear()
    }
}
