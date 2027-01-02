package app.dazzit.player.sound

import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.visualizerVisible
import app.dazzit.player.ui.drawSoundVolume
import kotlin.math.pow

// Ten pulls climb a pentatonic scale, in semitones from the recorded note.
private val CLIMB = intArrayOf(-10, -8, -5, -3, 0, 2, 4, 7, 9, 12)

internal fun cardRate(index: Int): Float = 2f.pow(CLIMB[index.coerceIn(0, CLIMB.lastIndex)] / 12f)

/**
 * Loaded only while Draw is open. Never asks for audio focus, so the song that is playing carries on.
 * [rising] is true while the opening runs: a skip has to cut its long build up short.
 */
@Composable
internal fun DrawSounds(vm: DazzitViewModel, on: Boolean, rising: Boolean, card: () -> Int, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val common = LocalInterfaceSound.current
    val active = on && visualizerVisible()
    val bank = remember(active) { Bank() }
    val index by rememberUpdatedState(card)
    DisposableEffect(bank) {
        if (active) runCatching {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            val pool = SoundPool.Builder().setMaxStreams(5).setAudioAttributes(attrs).build()
            bank.pool = pool
            pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) bank.loaded(id) }
            for (sound in InterfaceSound.entries) if (sound.clip != 0) {
                bank.ids[sound.ordinal] = pool.load(context, sound.clip, 1)
            }
        }
        onDispose { bank.pool?.release(); bank.pool = null }
    }
    LaunchedEffect(bank, rising) { if (!rising) bank.stopRise() }
    val play: (InterfaceSound) -> Unit = remember(bank, vm, common) {
        { sound: InterfaceSound ->
            if (sound.clip == 0) common(sound)
            else if (bank.pool != null) vm.drawSoundVolume()?.let { volume ->
                bank.play(sound, volume, if (sound == InterfaceSound.CARD) cardRate(index()) else sound.rate)
            }
            Unit
        }
    }
    CompositionLocalProvider(LocalInterfaceSound provides play, content = content)
}

private class Bank {
    var pool: SoundPool? = null
    val ids = IntArray(InterfaceSound.entries.size)
    private var rise = 0
    private var late: InterfaceSound? = null
    private var lateAt = 0L
    private var lateGain = 0f

    fun play(sound: InterfaceSound, gain: Float, rate: Float) {
        val stream = pool?.play(ids[sound.ordinal], gain, gain, 1, 0, rate) ?: return
        if (sound in RISES) rise = stream
        // The entry can be due before a slow phone has decoded it.
        if (stream == 0 && sound == InterfaceSound.ENTRY) {
            late = sound
            lateAt = SystemClock.elapsedRealtime()
            lateGain = gain
        }
    }

    fun loaded(id: Int) {
        val sound = late?.takeIf { ids[it.ordinal] == id } ?: return
        late = null
        if (SystemClock.elapsedRealtime() - lateAt < 250L) play(sound, lateGain, 1f)
    }

    fun stopRise() {
        if (rise != 0) pool?.stop(rise)
        rise = 0
    }

    private companion object {
        val RISES = setOf(InterfaceSound.RISE_INK, InterfaceSound.RISE_BLUE, InterfaceSound.RISE_VIOLET, InterfaceSound.RISE_GOLD)
    }
}
