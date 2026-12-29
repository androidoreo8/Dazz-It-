package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.AudioQualityTier
import app.dazzit.player.core.BackupBundleCodec
import app.dazzit.player.core.BackupSection
import app.dazzit.player.core.GitHubReleaseUpdater
import app.dazzit.player.core.QualityUpgradeCoordinator
import app.dazzit.player.core.SmartLyricLanguage
import app.dazzit.player.core.SmartLyricSyncCatalog
import app.dazzit.player.data.DisplayRefreshRateTarget
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.SettingsCategory
import app.dazzit.player.ui.LibraryTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmartLyricQualityAndSettingsTest {

    @Test
    fun smartLyricCatalogDeduplicatesAndManagesSileroVad() {
        assertFalse(SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE)
        assertTrue(SmartLyricSyncCatalog.resolveRequiredModelIds(emptySet()).isEmpty())
        val required = SmartLyricSyncCatalog.resolveRequiredModelIds(
            setOf(
                SmartLyricSyncCatalog.SENSE_VOICE_MODEL_ID,
                SmartLyricSyncCatalog.SENSE_VOICE_MODEL_ID,
                "ggml-base.en-q5_1",
            ),
        )
        assertEquals(3, required.size)
        assertTrue(SmartLyricSyncCatalog.SILERO_VAD_MODEL_ID in required)
    }

    @Test
    fun smartLyricHonestStatusAndNoteOnlyDetection() {
        assertEquals("Downloaded" to false, SmartLyricSyncCatalog.downloadStatusText(null, "abc123"))
        assertEquals("Downloaded" to false, SmartLyricSyncCatalog.downloadStatusText("  ", "abc123"))
        assertEquals("Downloaded" to false, SmartLyricSyncCatalog.downloadStatusText("deadbeef", "abc123"))
        assertEquals(
            "Ready (SHA-256 verified)" to true,
            SmartLyricSyncCatalog.downloadStatusText("ABC123", "abc123"),
        )
        assertTrue(
            SmartLyricSyncCatalog.isNoteOnlyLrc(
                "[by:DazzIt-AutoLyrics-v1]\n[re:DazzIt Auto-Lyrics (ggml-tiny-q5_1)]\n[00:01.00]♪\n[00:05.00]♪",
            ),
        )
        assertFalse(SmartLyricSyncCatalog.isNoteOnlyLrc("[00:01.00]Midnight echo ♪"))
        assertFalse(SmartLyricSyncCatalog.isNoteOnlyLrc(null))
    }

    @Test
    fun smartLyricRoutesMixedLanguageLinesProperly() {
        val installed = setOf(
            "ggml-base.en-q5_1",
            "whisper-base-ja-q5_1",
            SmartLyricSyncCatalog.SENSE_VOICE_MODEL_ID,
        )
        assertEquals(
            SmartLyricLanguage.JAPANESE,
            SmartLyricSyncCatalog.routeLine("君の名は", installed).first,
        )
        assertEquals(
            SmartLyricSyncCatalog.SENSE_VOICE_MODEL_ID,
            SmartLyricSyncCatalog.routeLine("안녕하세요", installed).second,
        )
        assertEquals(
            "ggml-base.en-q5_1",
            SmartLyricSyncCatalog.routeLine("Midnight echo", installed).second,
        )
        assertEquals(
            SmartLyricSyncCatalog.SENSE_VOICE_MODEL_ID,
            SmartLyricSyncCatalog.routeLine("君の名は Midnight", installed).second,
        )
    }

    @Test
    fun qualityUpgradeFindsHigherLocalCopyAndEnforcesVersionAndDurationGates() {
        val lossyLocal = LibraryTrack(
            id = "mp3-1",
            title = "Starlight",
            artist = "Nova",
            album = "Night",
            durationMs = 200_000L,
            format = AudioFormat(44_100, 16, 2),
            codec = LocalCodec.MP3,
            bitrateKbps = 192,
        )
        val flacCopy = LibraryTrack(
            id = "flac-1",
            title = "Starlight",
            artist = "Nova",
            album = "Night",
            durationMs = 201_200L,
            format = AudioFormat(96_000, 24, 2),
            codec = LocalCodec.FLAC,
            bitrateKbps = 2_800,
        )
        val liveVeto = flacCopy.copy(id = "flac-live", title = "Starlight (Live)")
        val wrongDuration = flacCopy.copy(id = "flac-long", durationMs = 215_000L)

        val candidates = QualityUpgradeCoordinator.findHigherQualityLocalCandidates(
            activeTrack = lossyLocal,
            libraryTracks = listOf(lossyLocal, liveVeto, wrongDuration, flacCopy),
        )
        assertEquals(1, candidates.size)
        assertEquals("flac-1", candidates.first().candidateId)
        assertEquals(AudioQualityTier.HI_RES_LOSSLESS, candidates.first().tier)
        assertTrue(
            QualityUpgradeCoordinator.verifyMetadataIdentity(
                activeTitle = "Starlight",
                activeArtist = "Nova",
                activeDurationMs = 200_000L,
                activeIsrc = "USABC2400001",
                candidateTitle = "Starlight (Remastered)",
                candidateArtist = "Nova",
                candidateDurationMs = 204_000L,
                candidateIsrc = "USABC2400001",
            ).accepted,
        )
    }

    @Test
    fun waveformAlignmentVerifiesShiftAndLoudnessGain() {
        val sr = 16_000
        val len = 3_200
        val shift = 96
        fun sig(i: Int): Float {
            val t = i.toFloat() / sr.toFloat()
            return (sin(2.0 * PI * 220.0 * t) * 0.4 +
                sin(2.0 * PI * 554.37 * t) * 0.3 +
                sin(2.0 * PI * 1318.5 * t) * 0.2).toFloat()
        }
        val ref = FloatArray(len) { sig(it) }
        val cand = FloatArray(len + shift) { idx ->
            if (idx < shift) 0f else sig(idx - shift) * 0.5f
        }
        val res = QualityUpgradeCoordinator.verifyAndAlignWaveforms(
            referenceMono = ref,
            candidateMono = cand,
            sampleRate = sr,
            maxLagSamples = 512,
        )
        assertTrue(res.reason, res.verified)
        assertTrue(abs(res.sampleOffset - shift.toLong()) <= 2L)
        assertTrue(res.loudnessGainDb in 5.0f..7.0f)
    }

    @Test
    fun updaterSemverAndSuppressionWorkCorrectly() {
        assertEquals("owner/repo", GitHubReleaseUpdater.normalizeSlug("https://github.com/owner/repo/"))
        assertTrue(GitHubReleaseUpdater.compareSemver("v1.2.0", "1.0.9") > 0)
        assertFalse(
            GitHubReleaseUpdater.shouldPromptUser(
                latestVersion = "v1.2.0",
                currentVersion = "1.0.0",
                neverRemindVersion = "v1.2.0",
                snoozedUntilMs = 0L,
            ),
        )
        assertFalse(
            GitHubReleaseUpdater.shouldPromptUser(
                latestVersion = "v1.3.0",
                currentVersion = "1.0.0",
                neverRemindVersion = "",
                snoozedUntilMs = 10_000L,
                nowMs = 5_000L,
            ),
        )
    }

    @Test
    fun backupBundleCodecAndSettingsEnumsMatchRequirements() {
        val raw = """{"schemaVersion":1,"settings":{"deepPerformanceMode":true},"themes":null}"""
        val decoded = BackupBundleCodec.decode(raw).getOrThrow()
        assertTrue(decoded.settings?.deepPerformanceMode == true)
        assertEquals(setOf(BackupSection.SETTINGS), BackupBundleCodec.availableSections(decoded))

        // Verify swapped Settings tab order & 30 Hz FPS toggle & non-default Pidazz It! swipebar option
        assertEquals(SettingsCategory.LIBRARY_UI, SettingsCategory.entries[1])
        assertEquals(SettingsCategory.WIDGETS_UI, SettingsCategory.entries[2])
        assertEquals(SettingsCategory.AUDIO_DAC, SettingsCategory.entries[3])
        assertTrue(DisplayRefreshRateTarget.entries.any { it.targetHz == 30 })
        assertTrue(PlaySwipeAction.PIDAZZ_IT != PlaySwipeAction.UNASSIGNED)
        assertTrue(ModeSwipeAction.PIDAZZ_IT != ModeSwipeAction.UNASSIGNED)
    }
}
