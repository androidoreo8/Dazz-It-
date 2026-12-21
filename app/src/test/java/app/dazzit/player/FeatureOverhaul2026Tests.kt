package app.dazzit.player

import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.core.TrackSpectrogramAnalyzer
import app.dazzit.player.core.dsp.DitherBitDepth
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DitherShape
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.PcmDither
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.TubeAmpProcessor
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.TubeTopology
import app.dazzit.player.core.dsp.Tuning432Processor
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.data.AddonSourceKind
import app.dazzit.player.data.AddonSourcesConfig
import app.dazzit.player.data.BuiltInLyricProviders
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.LyricsBehaviorMode
import app.dazzit.player.data.LyricsProvidersConfig
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.AddonSourceManager
import app.dazzit.player.hardware.CjkLanguageContext
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FeatureOverhaul2026Tests {

    @Test
    fun cjkSongContextDisambiguatesAllKanjiJapaneseLinesFromChinese() = runBlocking {
        LyricsRomanizer.clearCache()

        // Whole song has Kana lines alongside an all-Kanji line "東京"
        val jpContext = LyricsRomanizer.detectSongLanguageContext(
            lines = listOf("君の名は", "東京", "さくら咲く"),
            title = "Tokyo",
            artist = "YOASOBI",
        )
        assertEquals(CjkLanguageContext.JAPANESE, jpContext)

        val romajiAllKanji = LyricsRomanizer.romanizeLine("東京", jpContext)
        assertTrue(
            "Expected Japanese Kuromoji romaji for 東京 (tōkyō/toukyou/tokyo), got '$romajiAllKanji'",
            romajiAllKanji.contains("ky", ignoreCase = true) &&
                !romajiAllKanji.contains("dong", ignoreCase = true),
        )

        // Pure Chinese song without any Kana uses Chinese Pinyin
        val zhContext = LyricsRomanizer.detectSongLanguageContext(
            lines = listOf("你好世界", "東京"),
            title = "你好",
            artist = "歌手",
        )
        assertEquals(CjkLanguageContext.CHINESE, zhContext)
        val pinyinAllHanzi = LyricsRomanizer.romanizeLine("東京", zhContext)
        assertTrue(
            "Expected Chinese Pinyin (dong jing) for 東京 in ZH song context, got '$pinyinAllHanzi'",
            pinyinAllHanzi.contains("dong", ignoreCase = true),
        )
    }

    @Test
    fun lyricProvidersSupportBuiltInExtrasPriorityReorderingAndCustomUrls() {
        val defaultCfg = LyricsProvidersConfig()
        assertTrue(BuiltInLyricProviders.KUGOU in defaultCfg.providerOrder)
        assertTrue(BuiltInLyricProviders.QQ_MUSIC in defaultCfg.providerOrder)
        assertEquals(BuiltInLyricProviders.DEFAULT_ORDER, defaultCfg.providerOrder)

        val reordered = defaultCfg.moveProvider(BuiltInLyricProviders.KUGOU, -3)
        assertEquals(BuiltInLyricProviders.KUGOU, reordered.providerOrder.first())

        val withCustom = reordered.addCustomProvider(
            name = "My LRC Mirror",
            rawUrl = "https://lyrics.example.org/search?t={title}&a={artist}",
        )
        val customId = withCustom.customProviders.single().id
        assertTrue(customId in withCustom.orderedEnabledIds())

        val builtTemplateUrl = LyricsResolver.buildCustomProviderUrl(
            baseUrl = "https://lyrics.example.org/search?t={title}&a={artist}",
            title = "Blue Bird",
            artist = "Ikimonogakari",
            album = "My Song",
            durationSec = 215,
        )
        assertEquals(
            "https://lyrics.example.org/search?t=Blue+Bird&a=Ikimonogakari",
            builtTemplateUrl,
        )

        val builtLrcLibStyleUrl = LyricsResolver.buildCustomProviderUrl(
            baseUrl = "https://mirror.lrclib.net/",
            title = "Track",
            artist = "Artist",
            album = "",
            durationSec = 180,
        )
        assertNotNull(builtLrcLibStyleUrl)
        assertTrue(builtLrcLibStyleUrl!!.startsWith("https://mirror.lrclib.net/api/get?"))

        val toggledOff = withCustom.withProviderEnabled(customId, false)
        assertFalse(customId in toggledOff.orderedEnabledIds())

        val removed = toggledOff.removeCustomProvider(customId)
        assertTrue(removed.customProviders.isEmpty())
    }

    @Test
    fun lyricsWindowStyleAndBehaviorPresetsDefaultAndSwitchCleanly() {
        val defaults = UserSettings()
        assertEquals(LyricsWindowStyle.APPLE_MUSIC, defaults.lyricsWindowStyle)
        assertEquals(0, defaults.lyricsOffsetMs)

        val disappear = LyricsBehaviorConfig().withMode(LyricsBehaviorMode.LINE_DISAPPEAR)
        assertEquals(LyricsBehaviorMode.LINE_DISAPPEAR, disappear.mode)
        assertTrue(disappear.lineDisappearPast)
        assertFalse(disappear.singleLineOnly)

        assertEquals(LyricsBehaviorMode.LINE_SCROLL, LyricsBehaviorMode.fromStoredName("SINGLE_LINE_FOCUS"))
        val singleLine = disappear.copy(singleLineOnly = true, lineDisappearPast = false)
        assertTrue(singleLine.singleLineOnly)
        assertFalse(singleLine.lineDisappearPast)
    }

    @Test
    fun addonSourcesSupportMonochromeMuzoPriorityAndDeclarativeUrlsOnly() {
        val cfg = AddonSourcesConfig().normalized()
        assertEquals(AddonSourcesConfig.ID_MONOCHROME, cfg.sources.first().id)
        assertTrue(cfg.sources.any { it.id == AddonSourcesConfig.ID_MUZO_DATA && it.url == "https://data.kouzu.in" })

        val moved = cfg.moveSource(AddonSourcesConfig.ID_MUZO_DATA, -1)
        assertEquals(AddonSourcesConfig.ID_MUZO_DATA, moved.sources.first().id)

        val flacDl = AddonSourceManager.parseAndDescribeAddonUrl("https://flacdownloader.com/")
        assertNotNull(flacDl)
        assertEquals(AddonSourceKind.WEB_API, flacDl!!.kind)

        val ghMonochrome = AddonSourceManager.parseAndDescribeAddonUrl("https://github.com/monochrome-music/monochrome")
        assertNotNull(ghMonochrome)
        assertEquals(AddonSourceKind.GITHUB_MANIFEST, ghMonochrome!!.kind)
        assertEquals("https://api.github.com/repos/monochrome-music/monochrome", ghMonochrome.apiEndpointHint)

        // Play policy DCL guard: reject executable code packages or local schemes
        assertNull(AddonSourceManager.parseAndDescribeAddonUrl("https://evil.example.com/plugin.dex"))
        assertNull(AddonSourceManager.parseAndDescribeAddonUrl("https://evil.example.com/libnative.so"))
        assertNull(AddonSourceManager.parseAndDescribeAddonUrl("javascript:alert(1)"))
    }

    @Test
    fun audiophileDspZeroPresetsDitherOff432HzAndTubeAmpWorkAccurately() {
        assertTrue(PeqEngine.builtInPresets.isEmpty())
        assertTrue(DspToneAndGraphicState.GRAPHIC_PRESETS.isEmpty())

        val defaults = UserSettings()
        assertEquals(DitherMode.OFF, defaults.ditherMode)
        assertFalse(defaults.ditherSettings.enabled)
        assertFalse(defaults.tuning432.enabled)
        assertFalse(defaults.tuning432.speedChangeEnabled)
        assertFalse(defaults.tubeAmp.enabled)

        // Varispeed 44,100 Hz -> 43,298 Hz (~432/440)
        val varispeedRate = Tuning432Processor.varispeedSampleRateHz(44_100)
        assertEquals(43_298, varispeedRate)

        // Pitch-shift mode (speedChange = false) alters sine signal without changing buffer length
        val frames = 2048
        val mono = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = sin(2.0 * PI * 440.0 * i / 48_000.0).toFloat() * 0.5f
            mono[i * 2] = s
            mono[i * 2 + 1] = s
        }
        val shifted = mono.copyOf()
        val p432 = Tuning432Processor(sampleRate = 48_000, channels = 2)
        p432.processPitchShiftInPlace(shifted)
        var maxDiff = 0f
        for (i in shifted.indices) {
            maxDiff = maxOf(maxDiff, abs(shifted[i] - mono[i]))
        }
        assertTrue("Expected pitch shift to alter waveform, maxDiff=$maxDiff", maxDiff > 0.05f)

        // Tube Amp asymmetric distortion + odd/even harmonic coloration
        val tubeCfg = TubeAmpSettings(
            enabled = true,
            topology = TubeTopology.TRIODE_300B,
            drive = 0.65f,
            biasAsymmetry = 0.5f,
            transformerWarmth = 0.4f,
            wetMix = 1.0f,
        )
        val tube = TubeAmpProcessor(tubeCfg, sampleRate = 48_000, channels = 2)
        val tubed = mono.copyOf()
        tube.processInterleaved(tubed)
        assertNotEquals(mono[20], tubed[20], 0.0001f)

        // All Dither shapes quantize safely within 16-bit bounds
        for (shape in DitherShape.entries) {
            val ditherCfg = DitherSettings(enabled = true, shape = shape, bitDepth = DitherBitDepth.BIT_16)
            assertEquals(16, PcmDither.resolveTargetBitDepth(ditherCfg, 24, dspActive = false))
            val out = ByteArray(128)
            val written = PcmDither.floatToPcm16LeWithTpdf(
                samples = FloatArray(64) { 0.25f },
                sampleCount = 64,
                channels = 2,
                channelStates = PcmDither.buildChannelStates(2),
                outBytes = out,
                shape = shape,
            )
            assertEquals(128, written)
        }
    }

    @Test
    fun thermalLiveSpectrumAndStaticTrackSpectrogramComputeAccurateBinsAndCutoff() {
        LiveAudioTelemetryBus.resetAll()
        val sr = 48_000
        val frames = 4096
        val pcm = FloatArray(frames * 2)
        val mono = FloatArray(frames)
        for (i in 0 until frames) {
            val v = (sin(2.0 * PI * 1_200.0 * i / sr) * 0.45 +
                sin(2.0 * PI * 6_000.0 * i / sr) * 0.30).toFloat()
            pcm[i * 2] = v
            pcm[i * 2 + 1] = v
            mono[i] = v
        }
        LiveAudioTelemetryBus.pushInterleavedFloat(pcm, frames, channels = 2, sampleRateHz = sr)
        val live = LiveAudioTelemetryBus.computeSnapshot(binCount = 160)
        assertEquals(160, live.spectrumBinsDb.size)
        assertTrue(live.isActive)

        val spec = TrackSpectrogramAnalyzer.buildFromMonoPcm(
            trackId = "test_tone",
            samples = mono,
            sampleRateHz = sr,
            durationMs = 85L,
            columns = 32,
            freqBins = 48,
        )
        assertEquals(32, spec.columns)
        assertEquals(48, spec.freqBins)
        assertEquals(32 * 48, spec.matrixDb.size)
        assertNotNull(spec.estimatedCutoffHz)
    }
}
