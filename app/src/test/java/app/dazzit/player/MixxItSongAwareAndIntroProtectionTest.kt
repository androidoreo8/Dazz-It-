package app.dazzit.player

import app.dazzit.player.core.AutomixDeckFilter
import app.dazzit.player.core.AutomixStatus
import app.dazzit.player.core.CamelotKey
import app.dazzit.player.core.MixKeyDetector
import app.dazzit.player.hardware.AutomixBridge
import app.dazzit.player.hardware.MixInput
import app.dazzit.player.hardware.MixLiveProcessor
import app.dazzit.player.hardware.MixPlan
import uniffi.dazzit_core.MixEnvelope
import app.dazzit.player.core.MixStyleSelector
import app.dazzit.player.core.TrackMixProfile
import app.dazzit.player.core.allowsGradualIntro
import app.dazzit.player.core.matchingBpm
import app.dazzit.player.core.resolveAutomixPhaseLabel
import app.dazzit.player.data.DixxitBandMutes
import app.dazzit.player.data.DixxitMixConfig
import app.dazzit.player.data.DixxitMixStore
import app.dazzit.player.data.DixxitPreset
import app.dazzit.player.data.DixxitTempoMode
import app.dazzit.player.hardware.IntroGuard
import app.dazzit.player.hardware.bassTrade
import app.dazzit.player.hardware.isQuietTail
import app.dazzit.player.hardware.managedBufferBytes
import app.dazzit.player.hardware.planTransition
import app.dazzit.player.hardware.quietTailReady
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MixxItSongAwareAndIntroProtectionTest {
    private val groove = TrackMixProfile(
        140f, CamelotKey(3, 'B'), trimStartMs = 110, introSilenceVerified = true,
        introRhythmDensity = 0.7f, outroRhythmDensity = 0.6f, introBassRatio = 0.6f, outroBassRatio = 0.6f,
        introRmsDb = -15f, outroRmsDb = -17f, bpmConfidence = 0.8f, keyConfidence = 0.8f,
    )
    private val immediate = groove.copy(trimStartMs = 0, introImmediate = true)
    private val pair = DixxitMixConfig("a", "b")

    @Test fun unknownIntroRetainsRealStereoPrerollAcrossBlocksAfterPtsTrim() {
        val guard = IntroGuard(8000, 2)
        val quiet = FloatArray(640) { 0.0001f }
        quiet[0] = 0.9f
        assertNull(guard.accept(quiet, 2))
        assertNull(guard.accept(FloatArray(400) { 0.0002f }, 0))
        val attack = guard.accept(floatArrayOf(0f, -0.002f, 0.7f, -0.8f), 0)!!
        assertEquals(804, attack.size)
        assertEquals(119L, guard.skippedFrames)
        assertEquals(0.0001f, attack[0], 0f)
        assertEquals(0.0002f, attack[799], 0f)
        assertEquals(-0.002f, attack[801], 0f)
        assertEquals(0.7f, attack[802], 0f)
    }

    @Test fun unknownTrimIsBoundedAndStopsAtFirstSoftSound() {
        val guard = IntroGuard(8000, 1)
        assertEquals(8400, guard.accept(FloatArray(20000), 0)!!.size)
        assertEquals(11600L, guard.skippedFrames)
        val attack = floatArrayOf(0.003f, 0.1f)
        assertSame(attack, IntroGuard(44100, 1).accept(attack, 0))
    }

    @Test fun longFadeNeedsVerifiedGrooveOrSustainedPad() {
        assertTrue(groove.allowsGradualIntro())
        assertTrue(groove.copy(introSustained = true, introRhythmDensity = 0f).allowsGradualIntro())
        for (intro in listOf(null, immediate, groove.copy(trimStartMs = 0), groove.copy(introSilenceVerified = false),
            groove.copy(introAttackSharpness = 0.9f), groove.copy(introVocalDensity = 0.8f),
            groove.copy(bpmConfidence = 0.1f), groove.copy(introRhythmDensity = 0f))) {
            assertFalse(intro.allowsGradualIntro())
            for (style in DixxitPreset.entries.filterNot { it == DixxitPreset.CUSTOM }) {
                val cfg = planTransition("a", "b", 180000, 180000, groove, intro, style, null, false, true, true)
                assertTrue(cfg.entryMs > cfg.mixStartMs)
                assertEquals(0f, cfg.incomingGain(cfg.entryMs - 1), 0f)
                assertTrue(cfg.incomingGain(cfg.entryMs) >= 0.90f)
                assertTrue(cfg.outgoingGain(cfg.entryMs) < 0.22f)
                assertEquals(1f, cfg.incomingGain(cfg.entryMs + 100), 0f)
                assertEquals(1f, cfg.nextStartSpeed, 0f)
                assertTrue(resolveAutomixPhaseLabel(style, 0.5f).isNotBlank())
            }
        }
    }

    @Test fun dropWaitsForImpactAndCleanGlideIsShort() {
        val drop = pair.withPreset(DixxitPreset.ECHO_DROP, true)
        assertTrue(drop.clampedEntryOffsetMs.toFloat() / drop.mixDurationMs in 0.55f..0.70f)
        assertFalse(drop.evaluateAtSong1Ms(drop.entryMs - 1).song2Active)
        assertEquals(1f, drop.evaluateAtSong1Ms(drop.entryMs).song2Gain, 0f)
        assertEquals(1f, pair.withPreset(DixxitPreset.ENERGY_LIFT).run { incomingGain(entryMs) }, 0f)
        assertTrue(pair.withPreset(DixxitPreset.CLEAN_HANDOFF).mixDurationMs in 120L..350L)
    }

    @Test fun autoChoiceUsesBothEdgesAndCompatibleHalfTime() {
        val styles = MixStyleSelector()
        assertEquals(70f, matchingBpm(70f, 140f), 0f)
        assertEquals(140f, matchingBpm(140f, 70f), 0f)
        assertEquals(DixxitPreset.CLUB_BASS_SWAP, styles.choose(groove.copy(bpm = 70f), groove))
        assertEquals(DixxitPreset.HARMONIC_BLEND, styles.choose(groove.copy(outroBassRatio = 0.1f), groove))
        assertEquals(DixxitPreset.TAIL_GLIDE, styles.choose(groove.copy(outroFadeSlope = 0.9f), immediate))
        assertEquals(DixxitPreset.ECHO_DROP, styles.choose(groove.copy(bpm = 100f), immediate))
        assertEquals(DixxitPreset.ENERGY_LIFT, styles.choose(groove, immediate.copy(introAttackSharpness = 0.92f)))
        assertEquals(DixxitPreset.VOCAL_POCKET, styles.choose(groove.copy(outroVocalDensity = 0.7f),
            immediate.copy(introVocalDensity = 0.8f)))
        assertEquals(DixxitPreset.CLEAN_HANDOFF, styles.choose(groove, null))
        assertEquals(DixxitPreset.CLEAN_HANDOFF, styles.choose(groove, immediate))
    }

    @Test fun previewsAreStableAndOnlyPlayedStylesAffectCloseChoices() {
        val styles = MixStyleSelector()
        val a = groove.copy(outroBassRatio = 0f, keyConfidence = 0f, outroBrightness = 0.75f)
        repeat(3) { assertEquals(DixxitPreset.SMOOTH_BLEND, styles.choose(a, groove)) }
        styles.played(DixxitPreset.SMOOTH_BLEND)
        assertEquals(DixxitPreset.FILTER_RIDE, styles.choose(a, groove))
        styles.played(DixxitPreset.CLEAN_HANDOFF)
        assertEquals(DixxitPreset.FILTER_RIDE, styles.choose(a, groove))
        assertEquals(DixxitPreset.CLEAN_HANDOFF, styles.choose(a, immediate))
        styles.played(DixxitPreset.CLEAN_HANDOFF)
        assertEquals(DixxitPreset.SMOOTH_BLEND, styles.choose(a, groove))
    }

    @Test fun explicitCustomCurveOffsetAndMutesSurvivePlaybackPlanning() {
        val custom = pair.copy(preset = DixxitPreset.CUSTOM, song2EntryOffsetMs = 500,
            song2Mutes = DixxitBandMutes(lows = true), song2Bpm = 140f, song1Bpm = 140f)
        val saved = DixxitMixStore.decode(DixxitMixStore.encode(custom))!!
        val cfg = planTransition("a", "b", 180000, 180000, groove, immediate, custom.preset, saved, false, false, true)
        assertEquals(custom, cfg)
        assertEquals(0f, cfg.incomingGain(cfg.entryMs), 0f)
        assertTrue(cfg.evaluateAtSong1Ms(cfg.entryMs + 500).song2Mutes.lows)
    }

    @Test fun lightModeKeepsActualSpeedAndBeatPhaseAtUnity() {
        val a = groove.copy(bpm = 135f)
        val b = groove.copy(firstBeatOffsetMs = 70L)
        val saved = pair.copy(tempoMode = DixxitTempoMode.LOCK_SONG_1)
        val plan = planTransition("a", "b", 180000, 180000, a, b, saved.preset, saved, true, false, true)
        assertEquals(1f, plan.nextStartSpeed, 0f)
        assertEquals(1f, plan.incomingTempo(0.4f), 0f)
        assertEquals(40L, plan.clampedEntryOffsetMs)
    }

    @Test fun bassTradeIsContinuousAndNeverCreatesUserMutes() {
        val plan = pair.withPreset(DixxitPreset.CLUB_BASS_SWAP, true)
        assertFalse(plan.song1Mutes.anyMuted())
        assertFalse(plan.song2Mutes.anyMuted())
        assertEquals(0f, bassTrade(0f), 0f)
        assertEquals(1f, bassTrade(1f), 0f)
        for (i in 0..100) {
            val p = i / 100f
            assertEquals(1f, bassTrade(p) + bassTrade(1f - p), 0.00001f)
            assertTrue(abs(bassTrade(p) - bassTrade(p + 0.001f)) < 0.004f)
        }
        val filter = AutomixDeckFilter()
        var last = 1f
        for (cut in listOf(0f, -12f, -6f, 0f)) {
            val block = FloatArray(2048) { 1f }
            filter.process(block, block.size, 2, 48000, DixxitBandMutes(), lowShelfDb = cut)
            for (sample in block) {
                assertTrue(abs(sample - last) < 0.002f)
                last = sample
            }
            if (cut == -12f) assertEquals(0.251f, last, 0.002f)
        }
        assertEquals(1f, last, 0.00001f)
    }

    @Test fun dramaticPauseIsNotAnEnding() {
        assertFalse(quietTailReady(5000, 650f))
        assertFalse(quietTailReady(14000, 1199f))
        assertTrue(quietTailReady(14000, 1200f))
        assertFalse(quietTailReady(20000, 1700f))
        assertTrue(quietTailReady(24000, 1800f))
        assertFalse(quietTailReady(24001, 9999f))
        assertFalse(isQuietTail(FloatArray(500) { 0.001f }))
        assertFalse(isQuietTail(floatArrayOf(0f, -0.002f)))
    }

    @Test fun managedBufferCoversHighRateFloatAndPlatformMinimum() {
        assertEquals(145920, managedBufferBytes(96000, 2, 4, 16384))
        assertEquals(32768, managedBufferBytes(44100, 1, 2, 16384))
        assertEquals(512 * 1024, managedBufferBytes(768000, 2, 4, 16384))
    }

    @Test fun camelotUsesRelativeMajorAndMinorAndRejectsFlatSpectra() {
        val major = doubleArrayOf(6.35,2.23,3.48,2.33,4.38,4.09,2.52,5.19,2.39,3.66,2.29,2.88)
        val minor = doubleArrayOf(6.33,2.68,3.52,5.38,2.60,3.53,2.54,4.75,3.98,2.69,3.34,3.17)
        val c = MixKeyDetector.detect(major)
        val a = MixKeyDetector.detect(DoubleArray(12) { minor[(it + 3) % 12] })
        assertEquals(CamelotKey(8, 'B'), c.first)
        assertEquals(CamelotKey(8, 'A'), a.first)
        assertTrue(c.second >= 0.15f && a.second >= 0.15f)
        assertEquals(null to 0f, MixKeyDetector.detect(DoubleArray(12) { 1.0 }))
    }

    @Test fun echoSpendsNoFramesBeforeDropEvenAcrossACodecBlock() {
        val cfg = pair.withPreset(DixxitPreset.ECHO_DROP).copy(autoPicked = true)
        val plan = MixPlan(cfg, "8A", "8B", 0.5f, light = true, verifiedEnd = true)
        var spent = 0
        var commits = 0
        val deck = object : MixInput {
            override val outputRate = 48000
            override val outputChannels = 2
            override val queuedFrames = 48000
            override fun incoming(frames: Int, tempo: Float): FloatArray {
                assertEquals(1f, tempo, 0f)
                spent += frames
                return FloatArray(frames * 2).also { it[0] = 0.8f }
            }
            override fun blend(a: FloatArray, start: Int, b: FloatArray, envelope: MixEnvelope) {
                assertEquals(480, start)
                assertEquals(1f, envelope.gainB, 0f)
                assertEquals(1f, envelope.matchGain, 0f)
                assertEquals(0.8f, b[0], 0f)
                assertFalse(envelope.equalPower)
            }
        }
        val bridge = object : AutomixBridge {
            override fun isEnabled() = true
            override fun getMixPlan(song1Id: String, song2Id: String, song1DurationMs: Long, song2DurationMs: Long) =
                error("Playback must use the prepared plan")
            override fun readyStem(trackId: String) = error("Light mode must not access stems")
            override fun onStylePlayed(preset: DixxitPreset) { commits++ }
            override fun onStatus(status: AutomixStatus) {
                assertEquals("8A", status.keyFrom)
                assertEquals("8B", status.keyTo)
                assertEquals(1f, status.nextSpeed!!, 0f)
            }
        }
        val mix = MixLiveProcessor(plan)
        val pcm = FloatArray(960)
        mix.process(pcm, deck, cfg, cfg.entryMs - 15, 0, bridge)
        assertEquals(0, spent)
        assertEquals(0, commits)
        mix.process(pcm, deck, cfg, cfg.entryMs - 5, 0, bridge)
        assertEquals(240, spent)
        assertEquals(1, commits)
    }

    @Test fun legacyBassCutIsRemovedButExplicitCustomMutesSurvive() {
        val config = pair.withPreset(DixxitPreset.CLUB_BASS_SWAP, true).copy(song2Mutes = DixxitBandMutes(lows = true))
        val old = DixxitMixStore.encode(config)
        old.remove("manualBands")
        assertFalse(DixxitMixStore.decode(old)!!.song2Mutes.lows)
        val manual = config.withPreset(DixxitPreset.CUSTOM)
        assertTrue(DixxitMixStore.decode(DixxitMixStore.encode(manual))!!.song2Mutes.lows)
    }

    @Test fun immediateSong2StartsAudibleAtEntryFrameZeroWithoutFadingIntro() {
        val cfg = planTransition(
            "a", "b", 180_000, 180_000, groove, immediate,
            DixxitPreset.SMOOTH_BLEND, null, light = false, auto = true, skipSilence = true,
        )
        assertFalse(cfg.gradualIntro)
        assertEquals(0.90f, cfg.incomingGain(cfg.entryMs), 0.0001f)
        assertEquals(1f, cfg.incomingGain(cfg.entryMs + 65L), 0.0001f)
        val plan = MixPlan(cfg, "3B", "3B", 0.4f, light = false, verifiedEnd = true)
        var capturedStart = -1
        var capturedGainB = -1f
        var capturedEndGainB = -1f
        var capturedMatchGain = -1f
        var capturedFirstOut = -1f
        val deck = object : MixInput {
            override val outputRate = 48_000
            override val outputChannels = 2
            override val queuedFrames = 48_000
            override fun incoming(frames: Int, tempo: Float): FloatArray =
                FloatArray(frames * 2) { 0.6f }
            override fun blend(a: FloatArray, start: Int, b: FloatArray, envelope: MixEnvelope) {
                capturedStart = start
                capturedGainB = envelope.gainB
                capturedEndGainB = envelope.endGainB
                capturedMatchGain = envelope.matchGain
                capturedFirstOut = b[0] * envelope.gainB * envelope.matchGain
                assertFalse(envelope.equalPower)
            }
        }
        val bridge = object : AutomixBridge {
            override fun isEnabled() = true
            override fun getMixPlan(song1Id: String, song2Id: String, song1DurationMs: Long, song2DurationMs: Long) =
                error("unused")
            override fun onStatus(status: AutomixStatus) {}
        }
        val mix = MixLiveProcessor(plan)
        val pcm = FloatArray(960)
        // Entry at exact frame 0 of this block.
        mix.process(pcm, deck, cfg, cfg.entryMs, 0, bridge)
        assertEquals(0, capturedStart)
        assertEquals(0.90f, capturedGainB, 0.0001f)
        assertTrue(capturedEndGainB > capturedGainB && capturedEndGainB <= 1f)
        assertEquals(1f, capturedMatchGain, 0f)
        assertEquals(0.54f, capturedFirstOut, 0.0001f)
    }

    @Test fun echoDropDelaysEntryToDropBeatAtFullPunchAcrossBlockBoundary() {
        val cfg = planTransition(
            "a", "b", 180_000, 180_000, groove, groove,
            DixxitPreset.ECHO_DROP, null, light = false, auto = true, skipSilence = true,
        )
        assertTrue(cfg.entryMs > cfg.mixStartMs)
        val plan = MixPlan(cfg, "3B", "3B", 0.35f, light = false, verifiedEnd = true)
        val calls = mutableListOf<Triple<Int, Int, Float>>()
        var consumedFrames = 0
        val deck = object : MixInput {
            override val outputRate = 48_000
            override val outputChannels = 2
            override val queuedFrames = 48_000
            override fun incoming(frames: Int, tempo: Float): FloatArray {
                consumedFrames += frames
                return FloatArray(frames * 2) { 0.75f }
            }
            override fun blend(a: FloatArray, start: Int, b: FloatArray, envelope: MixEnvelope) {
                calls.add(Triple(start, b.size / 2, envelope.gainB))
                assertEquals(1f, envelope.endGainB, 0f)
                assertEquals(1f, envelope.matchGain, 0f)
                assertFalse(envelope.equalPower)
            }
        }
        val bridge = object : AutomixBridge {
            override fun isEnabled() = true
            override fun getMixPlan(song1Id: String, song2Id: String, song1DurationMs: Long, song2DurationMs: Long) =
                error("unused")
            override fun onStatus(status: AutomixStatus) {}
        }
        val mix = MixLiveProcessor(plan)
        val block = FloatArray(480 * 2) // 10 ms at 48 kHz
        // Block ends right before entryMs -> zero Song 2 frames spent.
        mix.process(block, deck, cfg, cfg.entryMs - 10L, 0, bridge)
        assertEquals(0, consumedFrames)
        assertTrue(calls.isEmpty())
        // Block straddles entryMs by 4 ms (192 frames of Song 1, 288 frames of Song 2).
        mix.process(block, deck, cfg, cfg.entryMs - 4L, 0, bridge)
        assertEquals(288, consumedFrames)
        assertEquals(listOf(Triple(192 * 2, 288, 1f)), calls)
    }

    @Test fun clubBassSwapTradesLowsAndRestoresSong2BassCleanlyAfterMidpoint() {
        val cfg = planTransition(
            "a", "b", 180_000, 180_000, groove, groove,
            DixxitPreset.CLUB_BASS_SWAP, null, light = false, auto = true, skipSilence = true,
        )
        assertTrue(cfg.gradualIntro)
        assertEquals(DixxitPreset.CLUB_BASS_SWAP, cfg.preset)
        val plan = MixPlan(cfg, "3B", "3B", 1f, light = false, verifiedEnd = true)
        val rate = 48_000
        val framesPerBlock = 480 // 10 ms
        var phase = 0.0
        val freq = 60.0
        val outputLeft = mutableListOf<Float>()
        val earlyRms = mutableListOf<Double>()
        val lateRms = mutableListOf<Double>()
        var currentProgress = 0f
        val deck = object : MixInput {
            override val outputRate = rate
            override val outputChannels = 2
            override val queuedFrames = rate * 10
            override fun incoming(frames: Int, tempo: Float): FloatArray {
                val out = FloatArray(frames * 2)
                for (f in 0 until frames) {
                    val s = kotlin.math.sin(phase).toFloat() * 0.5f
                    phase += 2.0 * kotlin.math.PI * freq / rate
                    out[f * 2] = s
                    out[f * 2 + 1] = s
                }
                return out
            }
            override fun blend(a: FloatArray, start: Int, b: FloatArray, envelope: MixEnvelope) {
                var sumSq = 0.0
                for (i in b.indices step 2) {
                    val s = b[i]
                    outputLeft.add(s)
                    sumSq += (s * s).toDouble()
                }
                val rms = kotlin.math.sqrt(sumSq / (b.size / 2))
                if (currentProgress in 0.08f..0.24f) earlyRms.add(rms)
                if (currentProgress in 0.78f..0.98f) lateRms.add(rms)
            }
        }
        val bridge = object : AutomixBridge {
            override fun isEnabled() = true
            override fun getMixPlan(song1Id: String, song2Id: String, song1DurationMs: Long, song2DurationMs: Long) =
                error("unused")
            override fun onStatus(status: AutomixStatus) {}
        }
        val mix = MixLiveProcessor(plan)
        var now = cfg.entryMs
        var finished = false
        while (now <= cfg.mixEndMs + 10L && !finished) {
            currentProgress = cfg.progressAt(now + 10L)
            val aBlock = FloatArray(framesPerBlock * 2)
            finished = mix.process(aBlock, deck, cfg, now, 0, bridge)
            now += 10L
        }
        assertTrue(finished)
        assertTrue(earlyRms.isNotEmpty() && lateRms.isNotEmpty())
        val earlyAvg = earlyRms.average()
        val lateAvg = lateRms.average()
        val refRms = 0.5 / kotlin.math.sqrt(2.0) // ~0.3536
        assertTrue("Expected attenuated Song 2 bass before midpoint, got $earlyAvg", earlyAvg < refRms * 0.45)
        assertTrue("Expected restored Song 2 bass after midpoint, got $lateAvg", lateAvg > refRms * 0.90)
        // Verify zero discontinuity across the entire incoming bass restoration trajectory.
        var maxDelta = 0f
        for (i in 1 until outputLeft.size) {
            val d = abs(outputLeft[i] - outputLeft[i - 1])
            if (d > maxDelta) maxDelta = d
        }
        // Theoretical max sample step for 0.5 * sin(2*pi*60/48000) is ~0.00393; allow generous margin for filter transition.
        assertTrue("Expected continuous bass swap with no click/jump, maxDelta=$maxDelta", maxDelta < 0.04f)
    }
}
