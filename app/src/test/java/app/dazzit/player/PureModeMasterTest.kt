package app.dazzit.player

import app.dazzit.player.core.AutomixStatus
import app.dazzit.player.core.EasyEqCompressorMode
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.CrossfeedLevel
import app.dazzit.player.core.dsp.Dazzmosphere
import app.dazzit.player.core.dsp.DitherBitDepth
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.HeadphoneRooms
import app.dazzit.player.core.dsp.Iso226LoudnessSettings
import app.dazzit.player.core.dsp.LookaheadLimiterSettings
import app.dazzit.player.core.dsp.PcmEffects
import app.dazzit.player.core.dsp.PureModeGate
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.ReplayGainMode
import app.dazzit.player.core.dsp.ReplayGainProcessor
import app.dazzit.player.core.dsp.ReplayGainSettings
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.core.stems.StemLibrary
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.RustDspSnapshot
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.audible
import app.dazzit.player.ui.components.mixNotice
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PureModeMasterTest {

    @After
    fun resetGlobals() {
        PureModeGate.setActive(false)
        PcmEffects.globalChannelBalance = 0f
        PcmEffects.globalCompressorMode = EasyEqCompressorMode.OFF
        PcmEffects.globalOutputLimiter = false
        PcmEffects.globalCrossfeed = CrossfeedLevel.OFF
        PcmEffects.globalDazzmosphere = Dazzmosphere.Off
        PcmEffects.globalDazzhhh = null
        PcmEffects.globalImpulse = null
        PcmEffects.globalIso226Loudness = Iso226LoudnessSettings()
        PcmEffects.globalLookaheadLimiter = LookaheadLimiterSettings()
    }

    @Test
    fun everyEffectEnabledPlusPureModeGivesUntouchedPath() {
        PcmEffects.globalChannelBalance = 0.6f
        PcmEffects.globalCompressorMode = EasyEqCompressorMode.NIGHT
        PcmEffects.globalOutputLimiter = true
        PcmEffects.globalCrossfeed = CrossfeedLevel.STRONG
        PcmEffects.globalDazzmosphere = Dazzmosphere(enabled = true)
        PcmEffects.globalIso226Loudness = Iso226LoudnessSettings(enabled = true, attenuationDb = -18f, strength = 0.8f)
        PcmEffects.globalLookaheadLimiter = LookaheadLimiterSettings(enabled = true, ceilingDb = -1f)

        val eq = PeqPreset("Boost", 2f, listOf(PeqBand(true, FilterKind.PEAKING, 1000f, 6f, 1f)))
        val tube = TubeAmpSettings(enabled = true, wetMix = 1f)
        val r2r = R2rDacSettings(enabled = true, wetMix = 1f)
        val tuning = Tuning432Settings(enabled = true, speedChangeEnabled = true, referenceHz = 432.0)
        val replay = ReplayGainProcessor().apply { configure(enabled = true, gainDb = 6f) }
        val extras = DspToneAndGraphicState(
            graphicEqEnabled = true,
            toneEnabled = true,
            bassDb = 5f,
            trebleDb = 4f,
            ditherMode = DitherMode.TPDF_16BIT,
            ditherSettings = DitherSettings(enabled = true, bitDepth = DitherBitDepth.BIT_16),
            tuning432 = tuning,
            tubeAmp = tube,
            r2rDac = r2r,
            replayGain = ReplayGainSettings(mode = ReplayGainMode.TRACK),
            crossfeed = CrossfeedLevel.STRONG,
            impulseActive = true,
            dazzmosphere = Dazzmosphere(enabled = true),
            iso226Loudness = PcmEffects.globalIso226Loudness,
            lookaheadLimiter = PcmEffects.globalLookaheadLimiter,
        )

        val effects = PcmEffects(replay)
        try {
            // Active before Pure Mode turns on.
            PureModeGate.setActive(false)
            assertTrue(PcmEffects.anyGlobalActive())
            assertTrue(replay.isActive())
            assertTrue(DspChainComposer.changesAudio(true, eq, extras))

            // Pure Mode blocks every path through the single shared gate.
            PureModeGate.setActive(true)
            assertFalse(PureModeGate.allowsProcessing)
            assertFalse(PcmEffects.anyGlobalActive())
            assertFalse(replay.isActive())
            assertEquals(ReplayGainProcessor.Target.OFF, replay.target)
            assertFalse(DspChainComposer.nonEqActive(extras))
            assertFalse(DspChainComposer.changesAudio(true, eq, extras))
            assertNull(StemLibrary.active("any-song-key"))
            assertEquals(RustDspSnapshot(), RustDspSnapshot.current(eq, tube, r2r, replay.target))
            assertFalse(effects.update(48_000, 2, eq, tube, r2r, tuning))

            val original = FloatArray(128) { i -> ((i % 17) - 8) / 16f }
            val processed = original.copyOf()
            effects.process(processed)
            replay.processInPlace(processed)
            assertArrayEquals(original, processed, 0f)
            assertNull(effects.takeTail())
        } finally {
            effects.close()
        }
    }

    @Test
    fun settingsSurvivePureModeRoundTrip() {
        val tube = TubeAmpSettings(enabled = true, drive = 0.7f, wetMix = 0.8f)
        val r2r = R2rDacSettings(enabled = true, analogWarmth = 0.5f, wetMix = 0.6f)
        val tuning = Tuning432Settings(enabled = true, speedChangeEnabled = false, referenceHz = 432.0, tempo = 1.05f)
        val dither = DitherSettings(enabled = true, bitDepth = DitherBitDepth.BIT_16)
        val rooms = HeadphoneRooms(outputs = mapOf("wired" to Dazzmosphere(enabled = true)))
        val saved = UserSettings(
            pureMode = false,
            graphicEqEnabled = true,
            toneEnabled = true,
            channelBalance = -0.35f,
            ditherMode = DitherMode.TPDF_16BIT,
            ditherSettings = dither,
            tuning432 = tuning,
            tubeAmp = tube,
            r2rDac = r2r,
            replayGainMode = ReplayGainMode.ALBUM.name,
            crossfeed = CrossfeedLevel.MEDIUM,
            headphoneRooms = rooms,
            impulseEnabled = true,
            impulseName = "hd600.wav",
        )

        val whilePure = DazzitUiState(settings = saved.copy(pureMode = true), eqEnabled = true).audible()
        assertFalse(whilePure.eqEnabled)
        assertFalse(whilePure.settings.graphicEqEnabled)
        assertFalse(whilePure.settings.toneEnabled)
        assertEquals(0f, whilePure.settings.channelBalance, 0f)
        assertEquals(DitherMode.OFF, whilePure.settings.ditherMode)
        assertFalse(whilePure.settings.ditherSettings.enabled)
        assertFalse(whilePure.settings.tuning432.enabled)
        assertFalse(whilePure.settings.tubeAmp.enabled)
        assertFalse(whilePure.settings.r2rDac.enabled)
        assertEquals(ReplayGainMode.OFF.name, whilePure.settings.replayGainMode)
        assertEquals(CrossfeedLevel.OFF, whilePure.settings.crossfeed)
        assertTrue(whilePure.settings.headphoneRooms.outputs.isEmpty())
        assertFalse(whilePure.settings.impulseEnabled)

        val restored = DazzitUiState(settings = saved.copy(pureMode = false), eqEnabled = true).audible()
        assertTrue(restored.eqEnabled)
        assertEquals(saved, restored.settings)
    }

    @Test
    fun noBlendIsArmedWhilePureModeOnAndWaitingLineIsHidden() {
        PureModeGate.setActive(true)
        assertFalse(PureModeGate.shouldKeepMixRunning(automixEnabled = false, blendInProgress = false))
        assertFalse(PureModeGate.mixHandoffAllowed(gaplessEnabled = false, automixEnabled = false, mixDeck2Started = false))
        assertTrue(PureModeGate.mixHandoffAllowed(gaplessEnabled = true, automixEnabled = false, mixDeck2Started = false))

        val waiting = AutomixStatus(enabled = true, bpmFrom = 122f)
        assertNull(waiting.mixNotice(positionMs = 10_000L, pureMode = true))
        assertEquals("MixxIt! 122 BPM, waiting for next", waiting.mixNotice(positionMs = 10_000L, pureMode = false))
    }

    @Test
    fun toggleDuringBlendLetsItFinishThenStaysPure() {
        // Pure Mode flips ON while a blend is already active.
        PureModeGate.setActive(true)
        assertTrue(PureModeGate.shouldKeepMixRunning(automixEnabled = false, blendInProgress = true))
        assertTrue(PureModeGate.mixHandoffAllowed(gaplessEnabled = false, automixEnabled = false, mixDeck2Started = true))
        val finishing = AutomixStatus(enabled = true, inMix = true, mixLengthMs = 8_000L, progress = 0.5f)
        assertNotNull(finishing.mixNotice(pureMode = true))

        // Once the blend hands over and ends, nothing new runs and Pure Mode stays engaged.
        assertFalse(PureModeGate.shouldKeepMixRunning(automixEnabled = false, blendInProgress = false))
        assertFalse(PureModeGate.mixHandoffAllowed(gaplessEnabled = false, automixEnabled = false, mixDeck2Started = false))
        assertNull(AutomixStatus(enabled = true, inMix = false, bpmFrom = 128f).mixNotice(pureMode = true))
    }
}
