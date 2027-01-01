package app.dazzit.player.sound

import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.hardware.UiSoundEngine
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.visualizerVisible
import app.dazzit.player.ui.interfaceSoundSettings
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Keep the nine samples out of the permanent deck pools. No focus requests or delayed playback. */
@Composable
internal fun DrawSounds(vm: DazzitViewModel, closing: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val channel by remember(vm) {
        vm.uiState.map { state ->
            state.settings.libraryUiSoundChannel.takeIf {
                state.settings.uiSoundVolume > 0f && state.settings.interfaceSoundsEnabled &&
                    !(state.settings.muteUiSoundsWhilePlaying && state.isPlaying)
            }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val output = if (visualizerVisible() && !closing) channel else null
    val common = LocalInterfaceSound.current
    val bank = remember(output) { Bank() }
    DisposableEffect(bank) {
        if (output != null) runCatching {
            val attrs = AudioAttributes.Builder().setUsage(UiSoundEngine.audioUsageForChannel(output))
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attrs).build()
            bank.pool = pool
            for (sound in InterfaceSound.entries) if (sound.clip != 0) {
                bank.ids[sound.ordinal] = pool.load(context, sound.clip, 1)
            }
        }
        onDispose { bank.pool?.release(); bank.pool = null }
    }
    val play: (InterfaceSound) -> Unit = remember(bank, vm, common) {
        { sound: InterfaceSound ->
            if (sound.clip == 0) common(sound)
            else bank.pool?.let { pool ->
                val settings = vm.interfaceSoundSettings()
                if (settings != null && settings.libraryUiSoundChannel == output) {
                    val gain = settings.uiSoundVolume.coerceIn(0f, 1f) * 0.25f
                    pool.play(bank.ids[sound.ordinal], gain, gain, 1, 0, sound.rate)
                }
            }
            Unit
        }
    }
    CompositionLocalProvider(LocalInterfaceSound provides play, content = content)
}

private class Bank {
    var pool: SoundPool? = null
    val ids = IntArray(InterfaceSound.entries.size)
}
