package app.dazzit.player.sound

import androidx.compose.runtime.staticCompositionLocalOf
import app.dazzit.player.R
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.stream.cast.CastUiState
import app.dazzit.player.ui.DazzitUiState

/** Ordinary controls pitch the bundled tick. Draw loads its one-shots only while open. */
internal enum class InterfaceSound(val rate: Float = 1f, val clip: Int = 0) {
    TOGGLE_ON(1.12f), TOGGLE_OFF(0.90f), SELECT(1f), CONFIRM(1.05f),
    ENTRY(clip = R.raw.draw_entry), DETENT(clip = R.raw.draw_tick), FLIP(clip = R.raw.draw_flip),
    RISE_INK(clip = R.raw.draw_rise_0), RISE_BLUE(clip = R.raw.draw_rise_1),
    RISE_VIOLET(clip = R.raw.draw_rise_2), RISE_GOLD(clip = R.raw.draw_rise_3),
    INK(clip = R.raw.draw_ink), BLUE(clip = R.raw.draw_blue), VIOLET(clip = R.raw.draw_violet),
    GOLD(clip = R.raw.draw_gold), HIT(clip = R.raw.draw_hit), SLAM(clip = R.raw.draw_slam),
    CARD(clip = R.raw.draw_card), DEAL(clip = R.raw.draw_deal), LEAVE(clip = R.raw.draw_close),
}

internal val LocalInterfaceSound = staticCompositionLocalOf<(InterfaceSound) -> Unit> { {} }

internal fun toggleSound(checked: Boolean) =
    if (checked) InterfaceSound.TOGGLE_ON else InterfaceSound.TOGGLE_OFF

/** Discovery alone is harmless. Google Cast can be connecting before a session is active. */
internal fun CastUiState.blocksUiSounds(): Boolean = connecting != null || target != null

/** Read the live route even for previews and paused sessions. */
internal fun interfaceSoundsBlockedByOutput(
    state: DazzitUiState,
    casting: Boolean,
    peerSession: Boolean,
    dapDirect: Boolean,
    usbConnected: Boolean,
): Boolean {
    if (casting || peerSession || dapDirect || state.dacItSending || state.sendingTrack != null ||
        state.receiverSnapshot.listening || state.receiverSnapshot.connectedPeerName != null
    ) return true
    if (state.outputStatus == OutputStatus.BIT_PERFECT ||
        state.playbackState is PlaybackState.RenegotiatingHardware ||
        state.playbackState is PlaybackState.Buffering || state.activeTrack?.isReferenceTone == true
    ) return true
    val granted = state.outputFacts?.mixerBehaviorGranted
    if (granted == MixerBehavior.BIT_PERFECT || granted == MixerBehavior.EXCLUSIVE_DIRECT) return true
    if (state.usbLockedRateHz != null || state.usbTakeoverEnabled || state.nativePrompt) return true
    if (state.settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW && state.activeTrack?.codec?.isDsd() == true) return true
    val usb = usbConnected || state.usbDacName != null || state.activeOutputDeviceType == OutputDeviceType.USB_DAC ||
        state.outputFacts?.deviceType == OutputDeviceType.USB_DAC || state.usbDacInfo != null
    return usb && (state.settings.tierBUsbExclusiveEnabled ||
        (state.settings.tierABitPerfectEnabled && state.isPlaying && granted != MixerBehavior.DEFAULT))
}

internal inline fun interfaceSoundAllowed(state: DazzitUiState, outputBlocked: () -> Boolean): Boolean =
    state.settings.interfaceSoundsEnabled &&
        !(state.settings.muteUiSoundsWhilePlaying && state.isPlaying) && !outputBlocked()

/** Drops rapid repeats instead of deferring a sound until the route might have changed. */
internal class InterfaceSoundLimiter {
    private var lastMs: Long? = null

    fun tryAcquire(nowMs: Long): Boolean {
        if (lastMs?.let { nowMs - it < 100L } == true) return false
        lastMs = nowMs
        return true
    }
}
