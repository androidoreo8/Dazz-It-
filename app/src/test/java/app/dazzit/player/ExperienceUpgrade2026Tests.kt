package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.data.JournalRange
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.PlayerBackdropStyle
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.buildCalendarHeatmap
import app.dazzit.player.data.buildDailyTrendBars
import app.dazzit.player.data.computeCurrentStreak
import app.dazzit.player.data.computeLongestStreak
import app.dazzit.player.data.computeRangeSummary
import app.dazzit.player.data.groupTimelineByDate
import app.dazzit.player.data.recordListeningDurationInStats
import app.dazzit.player.data.recordPlayStartInStats
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.PlaybackQueue
import app.dazzit.player.ui.screens.DazhuFeatureKind
import app.dazzit.player.ui.screens.DazhuLevelGenerator
import app.dazzit.player.ui.screens.DazuBeatmapGenerator
import app.dazzit.player.ui.screens.DazuObjectKind
import app.dazzit.player.ui.screens.RhythmGrid
import app.dazzit.player.ui.screens.SongVibeCategory
import app.dazzit.player.ui.screens.SongVibeEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExperienceUpgrade2026Tests {

    private fun track(
        id: String,
        title: String = "Track $id",
        artist: String = "Artist $id",
        album: String = "Album $id",
        codec: LocalCodec = LocalCodec.FLAC,
        durationMs: Long = 200_000L,
    ) = LibraryTrack(
        id = id,
        uri = Uri.parse("content://dazzit/$id"),
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        codec = codec,
        format = AudioFormat(sampleRate = 48_000, bitDepth = 24, channels = 2),
        bitrateKbps = 0,
    )

    @Test
    fun dazzleRenamedMovedBesideDefaultAndMigratesStoredName() {
        assertEquals("Dazzle", PlayerUiStyle.APPLE_MUSIC.title)
        val defaultIdx = PlayerUiStyle.entries.indexOf(PlayerUiStyle.DEFAULT)
        val dazzleIdx = PlayerUiStyle.entries.indexOf(PlayerUiStyle.APPLE_MUSIC)
        assertEquals(defaultIdx + 1, dazzleIdx)
        assertEquals(PlayerUiStyle.APPLE_MUSIC, PlayerUiStyle.fromStoredName("APPLE_MUSIC"))
        assertEquals(PlayerBackdropStyle.CIDER, PlayerBackdropStyle.fromStoredName(null))
        assertEquals(PlayerBackdropStyle.DIFFUSE, PlayerBackdropStyle.fromStoredName("DIFFUSE"))
    }

    @Test
    fun smartPlaylistsAndQueueSupportFullUncappedListsAndReorder() {
        val largeLibrary = (1..40).map { i -> track("t$i", title = "Song $i", artist = "Artist ${i % 6}") }
        val playlists = SmartAudioEngine.generateHomePlaylists(largeLibrary)
        assertTrue(playlists.isNotEmpty())
        assertEquals(40, playlists.first().tracks.size)

        val state = MutableStateFlow(app.dazzit.player.ui.DazzitUiState(upNextQueue = largeLibrary))
        val pq = PlaybackQueue(state)
        pq.moveUpNext(35, 2)
        assertEquals(40, state.value.upNextQueue.size)
        assertEquals("t36", state.value.upNextQueue[2].id)
    }

    @Test
    fun listeningStatsBackCompatDecodeHeatmapStreaksAndRanges() {
        val legacyJson = """
            {"totalListeningMs":120000,"totalPlays":1,"losslessListeningMs":120000,"tracks":{},"hourlyPlays":[0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0],"activeDates":["2026-12-20"]}
        """.trimIndent()
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val decoded = json.decodeFromString<ListeningStatsData>(legacyJson)
        assertTrue(decoded.dailyMs.isEmpty())
        assertTrue(decoded.playLog.isEmpty())

        var stats = decoded
        val recent = track("a", title = "Night Rain", artist = "Echoes")
        val older = track("b", title = "Old Tune", artist = "Archive")
        stats = recordPlayStartInStats(stats, older, hourOfDay = 10, dateIso = "2026-11-25", timestampMs = 1_000L)
        stats = recordListeningDurationInStats(stats, older, deltaMs = 90_000L, dateIso = "2026-11-25")
        stats = recordPlayStartInStats(stats, recent, hourOfDay = 22, dateIso = "2026-12-19", timestampMs = 2_000L)
        stats = recordListeningDurationInStats(stats, recent, deltaMs = 180_000L, dateIso = "2026-12-19")
        stats = recordPlayStartInStats(stats, recent, hourOfDay = 23, dateIso = "2026-12-21", timestampMs = 3_000L)
        stats = recordListeningDurationInStats(stats, recent, deltaMs = 240_000L, dateIso = "2026-12-21")

        assertEquals(3, computeCurrentStreak(stats.activeDates, "2026-12-21"))
        assertEquals(3, computeLongestStreak(stats.activeDates))

        val heatmap = buildCalendarHeatmap(stats, todayIso = "2026-12-21", weeks = 12)
        assertEquals(84, heatmap.size)
        assertTrue(heatmap.last().intensity >= 3)

        val bars7 = buildDailyTrendBars(stats, JournalRange.DAYS_7, todayIso = "2026-12-21")
        assertEquals(7, bars7.size)

        val summary7 = computeRangeSummary(stats, JournalRange.DAYS_7, todayIso = "2026-12-21")
        assertEquals(2, summary7.totalPlays)
        assertEquals("Echoes", summary7.topArtists.first().artist)

        val grouped = groupTimelineByDate(stats.playLog)
        assertEquals("2026-12-21", grouped.first().first)
    }

    @Test
    fun rhythmGridDetectsSlowTempoAndHoldsDuringQuietIntro() {
        val grid = RhythmGrid(start = 0L, initialBpm = 68f)
        // Very quiet ambient intro should stay held
        var ms = 0L
        repeat(20) {
            ms += 100L
            grid.advance(ms, 0.004f)
        }
        assertFalse(grid.isRhythmReady(elapsedMs = ms, introHoldMs = 5000L))

        // Steady 65 BPM pulses (~923 ms apart) should lock inside widened 50–200 BPM window
        val slowGrid = RhythmGrid(start = 0L, initialBpm = 66f)
        for (t in 0L..10_000L step 20L) {
            val phase = t % 920L
            val energy = if (phase < 60L) 0.48f else 0.02f
            slowGrid.advance(t, energy)
        }
        assertTrue("Expected slow BPM < 85, got ${slowGrid.currentBpm}", slowGrid.currentBpm in 55f..85f)
        assertTrue(slowGrid.onsetConfidence > 0.25f)
    }

    @Test
    fun songVibeEngineDrivesBothDazuAndDazhuDifferently() {
        val slowVibe = SongVibeEngine.analyzeTrack(
            title = "Soft Rain Piano Nocturne (Ambient)",
            artist = "Quiet Hours",
            durationMs = 420_000L,
        )
        val fastVibe = SongVibeEngine.analyzeTrack(
            title = "Turbo Hardcore Rave Rush",
            artist = "Hyper Pulse",
            durationMs = 140_000L,
            liveBpm = 168f,
            energyLevel = 0.90f,
            onsetConfidence = 0.85f,
        )
        assertTrue(slowVibe.isSlowSong)
        assertEquals(SongVibeCategory.HYPER_RUSH, fastVibe.category)
        assertTrue(slowVibe.introHoldMs > fastVibe.introHoldMs)
        assertTrue(slowVibe.sliderBias > fastVibe.sliderBias)
        assertTrue(slowVibe.portalCooldownBeats > fastVibe.portalCooldownBeats)

        val slowDazu = DazuBeatmapGenerator.generate(seed = 42, durationMs = 60_000L, vibeProfile = slowVibe)
        val fastDazu = DazuBeatmapGenerator.generate(seed = 42, durationMs = 60_000L, vibeProfile = fastVibe)
        assertTrue(slowDazu.first().hitTimeMs >= 6000L)
        assertTrue(fastDazu.size > slowDazu.size)
        val slowSliderRatio = slowDazu.count { it.kind == DazuObjectKind.SLIDER }.toFloat() / slowDazu.size.coerceAtLeast(1)
        val fastSliderRatio = fastDazu.count { it.kind == DazuObjectKind.SLIDER }.toFloat() / fastDazu.size.coerceAtLeast(1)
        assertTrue(slowSliderRatio >= fastSliderRatio)

        val slowDazhu = DazhuLevelGenerator.generate(seed = 7, durationMs = 60_000L, vibeProfile = slowVibe)
        val fastDazhu = DazhuLevelGenerator.generate(seed = 7, durationMs = 60_000L, vibeProfile = fastVibe)
        assertTrue(slowDazhu.first().timeMs >= 6000L)
        assertTrue(fastDazhu.size > slowDazhu.size)
        val portalKinds = setOf(
            DazhuFeatureKind.PORTAL_CUBE,
            DazhuFeatureKind.PORTAL_SHIP,
            DazhuFeatureKind.PORTAL_WAVE,
            DazhuFeatureKind.PORTAL_UFO,
        )
        assertTrue(fastDazhu.count { it.kind in portalKinds } >= slowDazhu.count { it.kind in portalKinds })
    }
}
