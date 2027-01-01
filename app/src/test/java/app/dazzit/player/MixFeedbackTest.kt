package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AutomixStatus
import app.dazzit.player.core.CamelotKey
import app.dazzit.player.core.MixCueCache
import app.dazzit.player.core.TrackMixProfile
import app.dazzit.player.data.DixxitMixConfig
import app.dazzit.player.data.DixxitPreset
import app.dazzit.player.data.DixxitTempoMode
import app.dazzit.player.ui.components.mixNotice
import app.dazzit.player.ui.screens.cuePosition
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MixFeedbackTest {
    @Test fun cueCacheTracksLocalRevisions() {
        val context = RuntimeEnvironment.getApplication()
        val file = File.createTempFile("cue", ".test", context.cacheDir)
        val uri = Uri.fromFile(file)
        val profile = TrackMixProfile(128f, CamelotKey(11, 'B'), -13f, 240L, 510L, 171000L,
            introSilenceVerified = true, introAttackSharpness = 0.6f, introBassRatio = 0.4f, outroBassRatio = 0.3f,
            introVocalDensity = 0.15f, outroVocalDensity = 0.95f, introRhythmDensity = 0.5f, outroRhythmDensity = 0.7f,
            introBrightness = 0.1f, outroBrightness = 0.2f, outroFadeSlope = 0.8f, introRmsDb = -15f, outroRmsDb = -19f,
            introSustained = true, keyConfidence = 0.88f, bpmConfidence = 0.75f,
        )
        MixCueCache.save(context, uri, 120000, TrackMixProfile(90.9f, rmsDb = -36f))
        assertNull(MixCueCache.load(context, uri, 120000))
        val measured = profile.copy(bpm = 90.9f)
        MixCueCache.save(context, uri, 120000, measured)
        assertEquals(measured, MixCueCache.load(context, uri, 120000))
        MixCueCache.save(context, uri, 120000, profile)
        assertEquals(profile, MixCueCache.load(context, uri, 120000))
        assertNull(MixCueCache.load(context, uri, 60000))
        assertTrue(file.setLastModified(file.lastModified() + 60000))
        assertNull(MixCueCache.load(context, uri, 120000))
        file.delete()
    }

    @Test fun noticesFollowEngineReadiness() {
        val idle = AutomixStatus(enabled = true)
        assertNull(idle.mixNotice())
        assertNull(AutomixStatus(bpmFrom = 131f).mixNotice())
        assertEquals("MixxIt! · 131 BPM · next: waiting", idle.copy(bpmFrom = 131f).mixNotice())
        assertEquals("MixxIt! · 119 BPM · next: analyzing…", idle.copy(bpmFrom = 119f, nextAnalyzing = true).mixNotice())
        assertEquals("MixxIt! · next: loading…", idle.copy(buffering = true).mixNotice())
        assertEquals("MixxIt! · ready · 115 → 131 BPM", idle.copy(bpmFrom = 115f, bpmTo = 131f).mixNotice())
        assertNull(idle.copy(inMix = true, handedOver = true).mixNotice())
    }

    @Test fun theMixCountsDownToItsCue() {
        val plan = AutomixStatus(
            enabled = true, ready = true, bpmFrom = 120f, bpmTo = 109.3f, outroCueMs = 160_000L,
            preset = DixxitPreset.SMOOTH_BLEND, nextSpeed = 1.098f, mixLengthMs = 8_000L,
        )
        assertEquals("MixxIt! · mixing in 128 s · next at 1.098×", plan.mixNotice(32_000L))
        assertEquals("MixxIt! · mixing in 9 s · 120 → 109 BPM", plan.mixNotice(151_500L))
        assertEquals("MixxIt! · filter mix in 128 s · 4 bars", plan.copy(preset = DixxitPreset.FILTER_RIDE, nextSpeed = 1f).mixNotice(32_000L))
        assertEquals("MixxIt! · crossfading · 6 s left", plan.copy(inMix = true, progress = 0.25f).mixNotice(162_000L))
    }

    @Test fun everyPresetHasACountdownAndLiveLabel() {
        for (preset in DixxitPreset.entries) {
            val plan = AutomixStatus(enabled = true, preset = preset, outroCueMs = 3000L)
            assertTrue(plan.mixNotice()!!.endsWith(" in 3 s"))
            assertTrue(plan.copy(inMix = true).mixNotice()!!.substringAfter(" · ").isNotBlank())
        }
    }

    @Test fun nextSongSpeedMatchesTheMixPlan() {
        val plan = DixxitMixConfig(song1Id = "a", song2Id = "b", song1Bpm = 120f, song2Bpm = 100f)
        assertEquals(1.2f, plan.copy(tempoMode = DixxitTempoMode.LOCK_SONG_1).nextStartSpeed, 0.001f)
        assertEquals(1f, plan.copy(tempoMode = DixxitTempoMode.ORIGINAL).nextStartSpeed, 0.001f)
    }

    @Test fun cueMatchesTheWaveViewport() {
        assertNull(cuePosition(null, 100, 0f, false))
        assertNull(cuePosition(95, 100, 0f, true))
        assertNull(cuePosition(95, 100, 0.96f, false))
        assertEquals(0.95f, cuePosition(95, 100, 0f, false)!!, 0.001f)
        assertEquals(0.5f, cuePosition(95, 100, 0.95f, true)!!, 0.001f)
    }
}
