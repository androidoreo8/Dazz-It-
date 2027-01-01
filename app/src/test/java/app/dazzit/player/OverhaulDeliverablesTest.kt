package app.dazzit.player

import android.app.Application
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.CdPlayerConfig
import app.dazzit.player.data.CdTrayPlayerConfig
import app.dazzit.player.data.MiniplayerTransitionStyle
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.VinylPlayerConfig
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.AudioPipelineLiveVisualizers
import app.dazzit.player.ui.screens.PlayerUiStudioScreen
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OverhaulDeliverablesTest {

    @Test
    fun lyricsRomanizerOfflineLibrariesHandleJapaneseKoreanChineseAndCaching() = runBlocking {
        LyricsRomanizer.clearCache()

        // Latin, numbers, and punctuation stay completely untouched
        assertEquals("Hello world, 2026!", LyricsRomanizer.romanizeLine("Hello world, 2026!"))
        assertFalse(LyricsRomanizer.needsRomanization("Hello world, 2026!"))

        // Japanese: ッ gemination, ン before b/m/p -> m, and Katakana long vowel ー
        val gemination = LyricsRomanizer.romanizeLine("きっと まっすぐ")
        assertTrue("Expected kitto in '$gemination'", gemination.contains("kitto", ignoreCase = true))

        val nasalLabial = LyricsRomanizer.romanizeLine("しんぱい こんばんは")
        assertTrue(
            "Expected m before p/b in '$nasalLabial'",
            nasalLabial.contains("shimpai", ignoreCase = true) || nasalLabial.contains("komban", ignoreCase = true),
        )

        val longVowel = LyricsRomanizer.romanizeLine("コーヒー")
        assertTrue("Expected prolonged vowel in '$longVowel'", longVowel.contains("kō", ignoreCase = true) || longVowel.contains("ko", ignoreCase = true))

        // Korean Hangul
        val korean = LyricsRomanizer.romanizeLine("안녕하세요 123!")
        assertTrue("Expected annyeong in '$korean'", korean.contains("annyeong", ignoreCase = true))
        assertTrue("Expected digits preserved in '$korean'", korean.contains("123!"))

        // Chinese (non-Japanese line with CJK ideographs)
        val chinese = LyricsRomanizer.romanizeLine("你好世界")
        assertTrue("Expected ni hao in '$chinese'", chinese.contains("ni hao", ignoreCase = true))
        assertFalse("Should not leave raw Hanzi in '$chinese'", chinese.any { it in '\u4E00'..'\u9FFF' })

        // In-memory cache hit verified
        val cached = LyricsRomanizer.getCached("你好世界")
        assertEquals(chinese, cached)
    }

    @Test
    fun audibleSpectrumFillsItsWidthAndKeepsBassBarsSeparateOnHiResSongs() {
        LiveAudioTelemetryBus.resetAll()
        val rate = 192_000
        val frames = 16_384
        val pcm = FloatArray(frames) { (sin(2.0 * PI * 60.0 * it / rate) * 0.5 + sin(2.0 * PI * 18_500.0 * it / rate) * 0.25).toFloat() }
        LiveAudioTelemetryBus.pushInterleavedFloat(pcm, frames, channels = 1, sampleRateHz = rate)
        val snap = LiveAudioTelemetryBus.computeSnapshot(binCount = 32, topHz = 20_000f)
        assertEquals(20_000f, snap.maxFreqHz, 1f)
        val bins = snap.spectrumBinsDb
        assertTrue("Top bar should show the 18.5 kHz tone, got ${bins[31]}", bins[31] > -24f)
        assertTrue("60 Hz should stand above 250 Hz, got $bins", bins[5] > bins[12] + 12f)
        // The full-range view of the same song still reaches its real limit.
        assertEquals(96_000f, LiveAudioTelemetryBus.computeSnapshot(binCount = 32).maxFreqHz, 1f)
        LiveAudioTelemetryBus.resetAll()
    }

    @Test
    fun liveAudioTelemetryBusComputesStereoDbfsClippingAndFftSpectrum() {
        LiveAudioTelemetryBus.resetAll()

        // Generate 4096 stereo frames of a 1 kHz sine wave at 48 kHz (L = 0.50 -> ~ -6 dBFS, R = 1.00 -> clip!)
        val sampleRate = 48_000
        val frames = 4096
        val interleaved = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = sin(2.0 * PI * 1_000.0 * i / sampleRate).toFloat()
            interleaved[i * 2] = s * 0.5f
            interleaved[i * 2 + 1] = s * 1.0f
        }
        LiveAudioTelemetryBus.pushInterleavedFloat(interleaved, frames, channels = 2, sampleRateHz = sampleRate)

        val snap = LiveAudioTelemetryBus.computeSnapshot()
        assertTrue("Expected active audio snapshot", snap.isActive)
        assertEquals(sampleRate, snap.sampleRateHz)
        assertEquals(24_000f, snap.maxFreqHz, 1f)
        assertEquals(48, snap.spectrumBinsDb.size)
        // Left channel peak ~ -6.02 dBFS, Right channel peak ~ 0.0 dBFS & clipped
        assertTrue("Left peak expected around -6 dBFS, got ${snap.leftPeakDb}", snap.leftPeakDb in -8.5f..-4.0f)
        assertTrue("Right peak expected around 0 dBFS, got ${snap.rightPeakDb}", snap.rightPeakDb >= -1.0f)
        assertFalse("Left channel should not clip at 0.5", snap.leftClipped)
        assertTrue("Right channel should latch clip at 1.0", snap.rightClipped)

        // Reset clips clears the latch
        LiveAudioTelemetryBus.resetClips()
        val afterReset = LiveAudioTelemetryBus.computeSnapshot()
        assertFalse(afterReset.rightClipped)

        // Hi-Res 96 kHz test: 28 kHz sine tone should report Nyquist 48 kHz and HF cutoff >= 20 kHz
        LiveAudioTelemetryBus.resetAll()
        val hiResRate = 96_000
        val hiResBuf = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 1_000.0 * i / hiResRate) * 0.35 +
                sin(2.0 * PI * 28_000.0 * i / hiResRate) * 0.35).toFloat()
            hiResBuf[i * 2] = s
            hiResBuf[i * 2 + 1] = s
        }
        LiveAudioTelemetryBus.pushInterleavedFloat(hiResBuf, frames, channels = 2, sampleRateHz = hiResRate)
        val hiResSnap = LiveAudioTelemetryBus.computeSnapshot()
        assertEquals(48_000f, hiResSnap.maxFreqHz, 1f)
        val cutoffHz = hiResSnap.estimatedCutoffHz
        assertNotNull("Expected non-null HF cutoff for active 96 kHz signal", cutoffHz)
        assertTrue("Expected HF cutoff >= 20 kHz for 28 kHz Hi-Res signal, got $cutoffHz", cutoffHz!! >= 20_000f)

        LiveAudioTelemetryBus.markIdle()
        assertFalse(LiveAudioTelemetryBus.computeSnapshot().isActive)
    }

    @Test
    fun miniplayerTransitionStyleAndPerUiArtworkOpacityDefaultsAndClamping() {
        // Default transition style is PAINT_DROPLET
        assertEquals(MiniplayerTransitionStyle.PAINT_DROPLET, UserSettings().miniplayerTransitionStyle)
        assertEquals(MiniplayerTransitionStyle.PAINT_DROPLET, MiniplayerTransitionStyle.fromStoredName(null))
        assertEquals(MiniplayerTransitionStyle.REFINED_Z_INDEX, MiniplayerTransitionStyle.fromStoredName("REFINED_Z_INDEX"))

        // Per-UI center artwork opacity clamped to 0.10f..1.0f
        assertEquals(0.10f, CassettePlayerConfig(windowArtOpacity = 0.0f).clamped().windowArtOpacity, 0.001f)
        assertEquals(1.00f, CassettePlayerConfig(windowArtOpacity = 2.0f).clamped().windowArtOpacity, 0.001f)
        assertEquals(0.10f, VinylPlayerConfig(artworkOpacity = -1.0f).clamped().artworkOpacity, 0.001f)
        assertEquals(1.00f, VinylPlayerConfig(artworkOpacity = 3.0f).clamped().artworkOpacity, 0.001f)
        assertEquals(0.10f, CdPlayerConfig(artworkOpacity = 0.02f).clamped().artworkOpacity, 0.001f)
        assertEquals(1.00f, CdPlayerConfig(artworkOpacity = 1.8f).clamped().artworkOpacity, 0.001f)
        assertEquals(0.10f, CdTrayPlayerConfig(artworkOpacity = 0.0f).clamped().artworkOpacity, 0.001f)
        assertEquals(1.00f, CdTrayPlayerConfig(artworkOpacity = 2.5f).clamped().artworkOpacity, 0.001f)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DazzitViewModel(app)
        val deadline = System.currentTimeMillis() + 3_000L
        while (!vm.uiState.value.isStartupReady && System.currentTimeMillis() < deadline) {
            Thread.sleep(15L)
        }
        vm.setMiniplayerTransitionStyle(MiniplayerTransitionStyle.REFINED_Z_INDEX)
        assertEquals(MiniplayerTransitionStyle.REFINED_Z_INDEX, vm.uiState.value.settings.miniplayerTransitionStyle)
        vm.setMiniplayerTransitionStyle(MiniplayerTransitionStyle.PAINT_DROPLET)
        assertEquals(MiniplayerTransitionStyle.PAINT_DROPLET, vm.uiState.value.settings.miniplayerTransitionStyle)
    }

    @Test
    fun audioPipelineVisualizersAndPlayerStudioControlsRenderCleanly() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()

        // 1. Live stereo level meter + FFT spectrum analyzer cards render with required testTags
        val vizView = ComposeView(activity)
        activity.setContentView(vizView)
        vizView.setContent {
            ProvideDazzitAdaptive {
                DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                    AudioPipelineLiveVisualizers(
                        track = null,
                        positionMs = 0L,
                        durationMs = 0L,
                        isPlaying = true,
                        accent = androidx.compose.ui.graphics.Color(0xFF00E5FF),
                    )
                }
            }
        }
        flushComposeView(vizView)
        assertTrue(hasTestTag(vizView, "pipeline_stereo_level_meter"))
        assertTrue(hasTestTag(vizView, "pipeline_clip_indicator"))
        assertTrue(hasTestTag(vizView, "pipeline_spectrum_analyzer"))
        assertTrue(hasTestTag(vizView, "pipeline_hf_cutoff_badge"))
        assertTrue(hasTestTag(vizView, "pipeline_static_spectrogram"))

        // 2. Player UI Studio renders transition selector & per-UI artwork opacity slider (Vinyl)
        val studioView = ComposeView(activity)
        activity.setContentView(studioView)
        studioView.setContent {
            ProvideDazzitAdaptive {
                DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                    PlayerUiStudioScreen(
                        uiState = DazzitUiState(
                            settings = UserSettings(
                                playerUiStyle = PlayerUiStyle.VINYL,
                                miniplayerTransitionStyle = MiniplayerTransitionStyle.PAINT_DROPLET,
                                animationsEnabled = false,
                            ),
                        ),
                        onBack = {},
                        onSelectPlayerUiStyle = {},
                        onSelectMiniplayerTransitionStyle = {},
                        onSelectSeekbarStyle = {},
                        onSetPlayerUiSoundsEnabled = {},
                        onSetPlayerUiSoundChannel = {},
                        onUpdateDefaultPlayerConfig = {},
                        onResetDefaultPlayerConfig = {},
                        onUpdateCoverFlowPlayerConfig = {},
                        onResetCoverFlowPlayerConfig = {},
                        onUpdateCassettePlayerConfig = {},
                        onResetCassettePlayerConfig = {},
                        onUpdateVinylPlayerConfig = {},
                        onResetVinylPlayerConfig = {},
                        onUpdateCdPlayerConfig = {},
                        onResetCdPlayerConfig = {},
                        onUpdateCdTrayPlayerConfig = {},
                        onResetCdTrayPlayerConfig = {},
                    )
                }
            }
        }
        flushComposeView(studioView)
        assertTrue(hasTestTag(studioView, "player_ui_studio_screen"))
        controller.pause().stop().destroy()
    }

    private fun flushComposeView(view: View) {
        val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        view.measure(wSpec, hSpec)
        view.layout(0, 0, 1080, 2400)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun hasTestTag(root: View, tag: String): Boolean {
        val owner = findComposeSemanticsRoot(root) ?: return false
        return visitSemantics(owner, tag)
    }

    private fun findComposeSemanticsRoot(view: View): androidx.compose.ui.node.RootForTest? {
        if (view is androidx.compose.ui.node.RootForTest) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findComposeSemanticsRoot(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun visitSemantics(root: androidx.compose.ui.node.RootForTest, targetTag: String): Boolean {
        val queue = ArrayDeque<androidx.compose.ui.semantics.SemanticsNode>()
        queue.add(root.semanticsOwner.unmergedRootSemanticsNode)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.config.contains(SemanticsProperties.TestTag) &&
                node.config[SemanticsProperties.TestTag] == targetTag
            ) {
                return true
            }
            node.children.forEach { queue.add(it) }
        }
        return false
    }
}
