package app.dazzit.player

import android.app.Application
import app.dazzit.player.core.AppPowerPolicy
import android.net.Uri
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.LyricsProvidersConfig
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.SettingsCategory
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.updateCassetteSimulationHistory
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.MechanicalGateKind
import app.dazzit.player.ui.PlaybackMode
import app.dazzit.player.ui.components.CanvasLyricsStage
import app.dazzit.player.ui.components.computeMorphCornerRadiusPx
import app.dazzit.player.ui.screens.CassetteNowPlayingScreen
import app.dazzit.player.ui.screens.CdPlayerNowPlayingScreen
import app.dazzit.player.ui.screens.CdTrayNowPlayingScreen
import app.dazzit.player.ui.screens.LibraryUiStudioScreen
import app.dazzit.player.ui.screens.SettingsScreen
import app.dazzit.player.ui.screens.VinylNowPlayingScreen
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerOverhaulAndLyricsTest {

    private fun sampleTrack(
        id: String,
        title: String,
        artist: String = "Artist $id",
        album: String = "Album $id",
        durationMs: Long = 200_000L,
        uri: Uri? = null,
    ): LibraryTrack = LibraryTrack(
        id = id,
        title = title,
        artist = artist,
        album = album,
        codec = LocalCodec.FLAC,
        format = AudioFormat(44_100, 16, 2),
        durationMs = durationMs,
        bitrateKbps = 1411,
        uri = uri,
    )

    private fun allSemanticsNodes(composeView: ComposeView, advanceMs: Long = 32L): List<SemanticsNode> {
        repeat(2) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(advanceMs / 2, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        composeView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(3200, android.view.View.MeasureSpec.EXACTLY),
        )
        composeView.layout(0, 0, 1080, 3200)
        org.robolectric.shadows.ShadowLooper.idleMainLooper(16L, java.util.concurrent.TimeUnit.MILLISECONDS)
        val root = composeView.getChildAt(0) as? ViewRootForTest ?: return emptyList()
        val out = mutableListOf<SemanticsNode>()
        val queue = ArrayDeque<SemanticsNode>()
        queue.add(root.semanticsOwner.unmergedRootSemanticsNode)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            out.add(cur)
            queue.addAll(cur.children)
        }
        return out
    }

    @Test
    fun appleMorphCornerRadiusInterpolatesContinuouslyAcrossAllPlayerThemes() {
        val startPx = 12f
        val sizePx = 300f

        val densityPx = 1f
        // Vinyl & CD styles smoothly morph from miniplayer square radius (12f) to full circle (150f)
        for (style in listOf(PlayerUiStyle.VINYL, PlayerUiStyle.CD_PLAYER, PlayerUiStyle.CD_TRAY)) {
            val r0 = computeMorphCornerRadiusPx(style, 0f, sizePx, sizePx, startPx, densityPx)
            val rMid = computeMorphCornerRadiusPx(style, 0.5f, sizePx, sizePx, startPx, densityPx)
            val r1 = computeMorphCornerRadiusPx(style, 1f, sizePx, sizePx, startPx, densityPx)
            assertEquals(startPx, r0, 0.01f)
            assertTrue("Midpoint should be strictly between start and circle for $style", rMid in (startPx + 20f)..(140f))
            assertEquals(150f, r1, 0.01f)
        }

        // Cassette smoothly morphs into compact cassette window radius (8f * density)
        val cassMid = computeMorphCornerRadiusPx(PlayerUiStyle.CASSETTE, 0.5f, sizePx, sizePx, startPx, densityPx)
        val cassEnd = computeMorphCornerRadiusPx(PlayerUiStyle.CASSETTE, 1f, sizePx, sizePx, startPx, densityPx)
        assertEquals(10f, cassMid, 0.01f)
        assertEquals(8f, cassEnd, 0.01f)

        // CoverFlow smoothly morphs into card radius (14f * density)
        val cfEnd = computeMorphCornerRadiusPx(PlayerUiStyle.COVERFLOW, 1f, sizePx, sizePx, startPx, densityPx)
        assertEquals(14f, cfEnd, 0.01f)

        // Default smoothly morphs into full-bleed hero artwork (0f)
        val defEnd = computeMorphCornerRadiusPx(PlayerUiStyle.DEFAULT, 1f, sizePx, sizePx, startPx, densityPx)
        assertEquals(0f, defEnd, 0.01f)
    }

    @Test
    fun cassetteSimulationHistoryEnforces1To50LimitAndClearsRewoundTracks() {
        val clampedCfg = CassettePlayerConfig(
            simulationModeEnabled = true,
            simulationHistoryLimit = 999,
        ).clamped()
        assertEquals(50, clampedCfg.simulationHistoryLimit)

        var map = emptyMap<String, Long>()
        for (i in 1..60) {
            map = updateCassetteSimulationHistory(map, "track_$i", i * 1_000L, maxEntries = 50)
        }
        assertEquals(50, map.size)
        assertFalse("Oldest tracks should be evicted beyond 50", "track_1" in map)
        assertTrue("Newest tracks should be retained", "track_60" in map)

        // Rewinding a track near 0:00 clears its remembered position
        map = updateCassetteSimulationHistory(map, "track_60", 1_000L, maxEntries = 50)
        assertFalse("Rewound track should be removed from remembered positions", "track_60" in map)
    }

    @Test
    fun lyricsStrictLocalFirstReturnsPlainLocalWithoutOnlineFallback() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dir = File(app.cacheDir, "local_first_lyrics_test").apply { mkdirs() }
        val audioFile = File(dir, "TestTrack.flac").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
        val lrcFile = File(dir, "TestTrack.txt").apply {
            writeText("Plain local verse line one\nPlain local verse line two")
        }
        try {
            val track = sampleTrack(
                id = "local_plain_1",
                title = "Completely Different Online Title",
                artist = "Local Artist",
                uri = Uri.fromFile(audioFile),
            )
            val resolved = LyricsResolver.resolveForTrack(
                context = app,
                track = track,
                lrcUriOverride = Uri.fromFile(lrcFile),
                onlineEnabled = true,
                providers = LyricsProvidersConfig(),
            )
            assertNotNull(resolved)
            assertEquals("Custom LRC", resolved!!.sourceLabel)
            assertFalse(resolved.isSynced)
            assertEquals("Plain local verse line one", resolved.lines.first().text)
        } finally {
            lrcFile.delete()
            audioFile.delete()
        }
    }

    @Test
    fun lyricsMetadataMatchVerificationRejectsMismatchedTitleArtistAndDuration() {
        assertTrue(
            LyricsResolver.isMetadataMatch(
                expectedTitle = "Plastic Love (2021 Remaster)",
                expectedArtist = "Mariya Takeuchi",
                expectedDurationSec = 294,
                candidateTitle = "Plastic Love",
                candidateArtist = "Mariya Takeuchi",
                candidateDurationSec = 297,
            ),
        )
        // Wrong song title must be rejected
        assertFalse(
            LyricsResolver.isMetadataMatch(
                expectedTitle = "Plastic Love",
                expectedArtist = "Mariya Takeuchi",
                expectedDurationSec = 294,
                candidateTitle = "Stay With Me",
                candidateArtist = "Mariya Takeuchi",
                candidateDurationSec = 294,
            ),
        )
        // Wrong artist must be rejected
        assertFalse(
            LyricsResolver.isMetadataMatch(
                expectedTitle = "Plastic Love",
                expectedArtist = "Mariya Takeuchi",
                expectedDurationSec = 294,
                candidateTitle = "Plastic Love",
                candidateArtist = "Unrelated Cover Band",
                candidateDurationSec = 294,
            ),
        )
        // Duration mismatch > 3s must be rejected when title/artist is not an exact (>= 0.95) match
        assertFalse(
            LyricsResolver.isMetadataMatch(
                expectedTitle = "Plastic Love",
                expectedArtist = "Mariya Takeuchi",
                expectedDurationSec = 294,
                candidateTitle = "Plastic Love (Extended Mix)",
                candidateArtist = "Mariya Takeuchi",
                candidateDurationSec = 180,
            ),
        )
        // TV size vs full duration mismatch IS accepted when title AND artist both match >= 0.95
        assertTrue(
            LyricsResolver.isMetadataMatch(
                expectedTitle = "Plastic Love",
                expectedArtist = "Mariya Takeuchi",
                expectedDurationSec = 294,
                candidateTitle = "Plastic Love",
                candidateArtist = "Mariya Takeuchi",
                candidateDurationSec = 180,
            ),
        )
        // Short-word partial title false positive must be rejected
        assertFalse(
            LyricsResolver.isMetadataMatch(
                expectedTitle = "Love",
                expectedArtist = "Taylor Swift",
                expectedDurationSec = 235,
                candidateTitle = "Love Story",
                candidateArtist = "Taylor Swift",
                candidateDurationSec = 235,
            ),
        )
    }

    @Test
    fun shufflePreviousSkipsDuplicatesAndNeverStaysOnCurrentTrack() {
        val t1 = sampleTrack("t1", "Track 1")
        val t2 = sampleTrack("t2", "Track 2")
        val t3 = sampleTrack("t3", "Track 3")
        val queue = listOf(t1, t2, t3)

        // Even if history accidentally contains activeTrack at the top, skip it cleanly
        val history = mutableListOf(t1, t2, t2)
        val prev1 = DazzitViewModel.resolvePreviousTrack(
            activeTrack = t2,
            queue = queue,
            playbackMode = PlaybackMode.SHUFFLE,
            history = history,
        )
        assertNotNull(prev1)
        assertEquals("t1", prev1!!.id)

        // With empty history in SHUFFLE mode, must pick a distinct track (never repeat activeTrack)
        val emptyHistory = mutableListOf<LibraryTrack>()
        repeat(15) {
            val prev = DazzitViewModel.resolvePreviousTrack(
                activeTrack = t1,
                queue = queue,
                playbackMode = PlaybackMode.SHUFFLE,
                history = emptyHistory,
            )
            assertNotNull(prev)
            assertNotEquals("t1", prev!!.id)
        }
    }

    @Test
    fun offlineRomanizerHandlesJapaneseKanjiCompoundsAndChineseHanziPinyin() = kotlinx.coroutines.runBlocking {
        LyricsRomanizer.clearCache()
        // Japanese Kanji + Kana via Kuromoji IPADIC + Hepburn Romaji
        val jpLine = LyricsRomanizer.romanizeLine("夜空に星が輝いて、永遠の愛を誓った")
        assertTrue("Expected yozora in '$jpLine'", jpLine.contains("yozora", ignoreCase = true))
        assertTrue("Expected eien in '$jpLine'", jpLine.contains("eien", ignoreCase = true))
        assertFalse("Should not contain raw Kanji in '$jpLine'", jpLine.any { it in '\u4E00'..'\u9FFF' })

        // Offline Simplified & Traditional Chinese Hanzi -> TinyPinyin
        val zhSimplified = LyricsRomanizer.romanizeLine("我爱你，永远在一起")
        assertTrue("Expected wo ai ni in '$zhSimplified'", zhSimplified.contains("wo ai ni", ignoreCase = true))
        assertTrue("Expected yong yuan in '$zhSimplified'", zhSimplified.contains("yong yuan", ignoreCase = true))
        assertFalse("Should not leave raw Hanzi in '$zhSimplified'", zhSimplified.any { it in '\u4E00'..'\u9FFF' })

        val zhTraditional = LyricsRomanizer.romanizeLine("回忆里的月光温柔")
        assertTrue("Expected hui yi in '$zhTraditional'", zhTraditional.contains("hui yi", ignoreCase = true))
        assertTrue("Expected wen rou in '$zhTraditional'", zhTraditional.contains("wen rou", ignoreCase = true))
    }

    @Test
    fun settingsLibraryCategoryRemovesRedundantThemeCardsAndLibraryStudioRendersCleanly() {
        val controller = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val activity = controller.get()
        val composeView = ComposeView(activity)
        val state = DazzitUiState(
            settings = UserSettings(
                lastSettingsCategory = SettingsCategory.LIBRARY_UI,
                libraryTheme = LibraryTheme.DEFAULT,
                animationsEnabled = false,
            ),
        )
        activity.setContentView(composeView)
        composeView.setContent {
            ProvideDazzitAdaptive {
                DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                    SettingsScreen(
                        uiState = state,
                        onNavigateTab = {},
                        onOpenNowPlaying = {},
                        onAddFiles = {},
                        onSelectLibraryTheme = {},
                        onSelectDefaultLibraryStyle = {},
                        onSelectSeekbarStyle = {},
                        onSelectPlaySwipeUp = {},
                        onSelectPlaySwipeDown = {},
                        onSelectModeSwipeLeft = {},
                        onSelectModeSwipeRight = {},
                        onSetControlsFadeSeconds = {},
                        onSetFadeSeekbar = {},
                        onSetFadeBottomButtons = {},
                        onSetFadeTopButtons = {},
                        onSetFadeActionDock = {},
                        onSetTextFadeSeconds = {},
                        onSetHudFadeSeconds = {},
                        onSetFadeGhostOpacity = {},
                        onSetShowRemainingTime = {},
                        onSetShowArtworkWaveOverlay = {},
                        onSetPlayerNavButtonTarget = {},
                        onSetAnimationsEnabled = {},
                        onSetAnimationSpeed = {},
                        onSetHideStatusBar = {},
                        onSetLibraryScrollMode = {},
                        onSetAutoPlayOnLibrarySelect = {},
                        onSetRescanInterval = { _, _ -> },
                        onAddFolder = {},
                        onScanLibrary = {},
                        onScanAllStorage = {},
                        onRemoveFolder = {},
                        onSetSmartTransitions = {},
                        onSetSmartDjVoice = {},
                        onSetMergeListeningStats = {},
                        onToggleDarkTheme = {},
                        onToggleEq = {},
                        onOpenEq = {},
                        onOpenProbe = {},
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onShufflePlay = {},
                    )
                }
            }
        }
        val tags = allSemanticsNodes(composeView).mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }
        assertTrue("Library UI Studio launch button should exist", "settings_open_library_ui_studio" in tags)
        assertFalse("Redundant inline Default theme card must not appear in Settings", "settings_theme_default" in tags)
        assertFalse("Redundant inline Card Deck card must not appear in Settings", "settings_theme_card_deck" in tags)

        // Also verify LibraryUiStudioScreen renders cleanly without throwing
        val studioView = ComposeView(activity)
        activity.setContentView(studioView)
        studioView.setContent {
            ProvideDazzitAdaptive {
                DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                    LibraryUiStudioScreen(
                        uiState = state,
                        onBack = {},
                        onSelectLibraryTheme = {},
                        onSelectDefaultLibraryStyle = {},
                        onUpdateArcConfig = {},
                        onResetArcConfig = {},
                        onUpdateCardDeckConfig = {},
                        onResetCardDeckConfig = {},
                        onUpdateClusterConfig = {},
                        onResetClusterConfig = {},
                        onUpdateDoorFlipConfig = {},
                        onResetDoorFlipConfig = {},
                        onUpdateWall3DConfig = {},
                        onResetWall3DConfig = {},
                        onUpdateCoverFlowConfig = {},
                        onResetCoverFlowConfig = {},
                        onSetLibraryUiSoundsEnabled = {},
                        onSetLibraryUiSoundChannel = {},
                        onSetUiSoundPreset = {},
                        onSetMuteUiSoundsWhilePlaying = {},
                    )
                }
            }
        }
        assertTrue(allSemanticsNodes(studioView).isNotEmpty())
        controller.pause().stop().destroy()
    }

    @Test
    fun failedLyricsLookupShowsMetadataRetryModal() {
        val controller = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val activity = controller.get()
        val composeView = ComposeView(activity)
        val track = sampleTrack("t_lyr", "Wrong Tag Title", "Wrong Artist")
        activity.setContentView(composeView)
        composeView.setContent {
            ProvideDazzitAdaptive {
                DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                    CanvasLyricsStage(
                        track = track,
                        lyrics = null,
                        positionMs = 0L,
                        isLoading = false,
                        isPlaying = false,
                        controlsVisible = true,
                        canvasBackdropEnabled = false,
                        animationStyle = UserSettings().lyricsAnimationStyle,
                        fontScale = 1f,
                        centerAligned = true,
                        onSeekTo = {},
                        onLoadLrcFile = {},
                        onRefreshLyrics = {},
                        lyricsLookupFailedToken = 0,
                        onSearchLyricsWithMetadata = { _, _, _ -> },
                    )
                }
            }
        }
        val tags = allSemanticsNodes(composeView).mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }
        assertTrue("Edit Tags trigger should be present in empty lyrics state", "lyrics_empty_edit_tags" in tags)
        controller.pause().stop().destroy()
    }

    @Test
    fun allFourMechanicalPlayerUisRenderWithExpectedInteractiveTags() {
        val controller = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val activity = controller.get()
        val track = sampleTrack("mech_1", "Midnight Cruisin'", "Kingo Hamada")
        val baseState = DazzitUiState(
            activeTrack = track,
            isPlaying = false,
            durationMs = 210_000L,
            positionMs = 45_000L,
            settings = UserSettings(animationsEnabled = false),
        )

        fun renderAndCollectTags(content: @androidx.compose.runtime.Composable () -> Unit): List<String> {
            val view = ComposeView(activity)
            activity.setContentView(view)
            view.setContent {
                ProvideDazzitAdaptive {
                    DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                        content()
                    }
                }
            }
            return allSemanticsNodes(view).mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }
        }

        val vinylTags = renderAndCollectTags {
            VinylNowPlayingScreen(
                uiState = baseState.copy(settings = baseState.settings.copy(playerUiStyle = PlayerUiStyle.VINYL)),
                onOpenAudioFile = {},
                onMinimize = {},
                onNavigateHome = {},
                onNavigateLibrary = {},
                onNavigateEq = {},
                onNavigateProbe = {},
                onNavigateSettings = {},
                onTogglePlayPause = {},
                onSkipNext = {},
                onSkipPrevious = {},
                onStopAndReset = {},
                onRestartTrack = {},
                onCyclePlaybackMode = {},
                onSeekTo = {},
                onVolumeChange = {},
                onToggleLyrics = {},
                onDockIndexChange = {},
                onPivotSmartDj = {},
                onSelectTrack = {},
                onSetSmartDjVoice = {},
                onSetSmartTransitions = {},
                onLoadLrcFile = {},
                onRefreshLyrics = {},
                onSearchLyricsWithMetadata = { _, _, _ -> },
                onToggleAutoRomanize = {},
                onPlayFromUpNext = {},
                onRemoveFromUpNext = {},
                onMoveUpNext = { _, _ -> },
                onClearUpNext = {},
                onToggleLikeTrack = {},
                onAddTrackToPlaylist = { _, _ -> },
                onCreatePlaylist = { _, _ -> },
            )
        }
        assertTrue("Vinyl tonearm assembly tag should exist", "vinyl_tonearm_assembly" in vinylTags)

        val cassetteTags = renderAndCollectTags {
            CassetteNowPlayingScreen(
                uiState = baseState.copy(settings = baseState.settings.copy(playerUiStyle = PlayerUiStyle.CASSETTE)),
                onOpenAudioFile = {},
                onMinimize = {},
                onNavigateHome = {},
                onNavigateLibrary = {},
                onNavigateEq = {},
                onNavigateProbe = {},
                onNavigateSettings = {},
                onTogglePlayPause = {},
                onSkipNext = {},
                onSkipPrevious = {},
                onStopAndReset = {},
                onRestartTrack = {},
                onCyclePlaybackMode = {},
                onSeekTo = {},
                onVolumeChange = {},
                onToggleLyrics = {},
                onDockIndexChange = {},
                onPivotSmartDj = {},
                onSelectTrack = {},
                onSetSmartDjVoice = {},
                onSetSmartTransitions = {},
                onLoadLrcFile = {},
                onRefreshLyrics = {},
                onSearchLyricsWithMetadata = { _, _, _ -> },
                onToggleAutoRomanize = {},
                onPlayFromUpNext = {},
                onRemoveFromUpNext = {},
                onMoveUpNext = { _, _ -> },
                onClearUpNext = {},
                onToggleLikeTrack = {},
                onAddTrackToPlaylist = { _, _ -> },
                onCreatePlaylist = { _, _ -> },
            )
        }
        assertTrue("Cassette cover hitbox tag should exist", "cassette_door_cover" in cassetteTags)

        val cdDiscmanTags = renderAndCollectTags {
            CdPlayerNowPlayingScreen(
                uiState = baseState.copy(settings = baseState.settings.copy(playerUiStyle = PlayerUiStyle.CD_PLAYER)),
                onOpenAudioFile = {},
                onMinimize = {},
                onNavigateHome = {},
                onNavigateLibrary = {},
                onNavigateEq = {},
                onNavigateProbe = {},
                onNavigateSettings = {},
                onTogglePlayPause = {},
                onSkipNext = {},
                onSkipPrevious = {},
                onStopAndReset = {},
                onRestartTrack = {},
                onCyclePlaybackMode = {},
                onSeekTo = {},
                onVolumeChange = {},
                onToggleLyrics = {},
                onDockIndexChange = {},
                onPivotSmartDj = {},
                onSelectTrack = {},
                onSetSmartDjVoice = {},
                onSetSmartTransitions = {},
                onLoadLrcFile = {},
                onRefreshLyrics = {},
                onSearchLyricsWithMetadata = { _, _, _ -> },
                onToggleAutoRomanize = {},
                onPlayFromUpNext = {},
                onRemoveFromUpNext = {},
                onMoveUpNext = { _, _ -> },
                onClearUpNext = {},
                onToggleLikeTrack = {},
                onAddTrackToPlaylist = { _, _ -> },
                onCreatePlaylist = { _, _ -> },
            )
        }
        assertTrue("CD Discman surface tag should exist", "cd_disc_surface" in cdDiscmanTags)

        val cdTrayTags = renderAndCollectTags {
            CdTrayNowPlayingScreen(
                uiState = baseState.copy(settings = baseState.settings.copy(playerUiStyle = PlayerUiStyle.CD_TRAY)),
                onOpenAudioFile = {},
                onMinimize = {},
                onNavigateHome = {},
                onNavigateLibrary = {},
                onNavigateEq = {},
                onNavigateProbe = {},
                onNavigateSettings = {},
                onTogglePlayPause = {},
                onSkipNext = {},
                onSkipPrevious = {},
                onStopAndReset = {},
                onRestartTrack = {},
                onCyclePlaybackMode = {},
                onSeekTo = {},
                onVolumeChange = {},
                onToggleLyrics = {},
                onDockIndexChange = {},
                onPivotSmartDj = {},
                onSelectTrack = {},
                onSetSmartDjVoice = {},
                onSetSmartTransitions = {},
                onLoadLrcFile = {},
                onRefreshLyrics = {},
                onSearchLyricsWithMetadata = { _, _, _ -> },
                onToggleAutoRomanize = {},
                onPlayFromUpNext = {},
                onRemoveFromUpNext = {},
                onMoveUpNext = { _, _ -> },
                onClearUpNext = {},
                onToggleLikeTrack = {},
                onAddTrackToPlaylist = { _, _ -> },
                onCreatePlaylist = { _, _ -> },
            )
        }
        assertTrue("CD Tray smoked glass tag should exist", "cd_tray_smoked_glass" in cdTrayTags)

        controller.pause().stop().destroy()
    }

    private fun createClockHarness(): Triple<androidx.compose.runtime.BroadcastFrameClock, androidx.compose.runtime.Recomposer, kotlinx.coroutines.CoroutineScope> {
        val frameClock = androidx.compose.runtime.BroadcastFrameClock()
        val scope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate + frameClock,
        )
        val recomposer = androidx.compose.runtime.Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        return Triple(frameClock, recomposer, scope)
    }

    private fun pumpComposeFrames(
        frameClock: androidx.compose.runtime.BroadcastFrameClock,
        composeView: ComposeView,
        totalMs: Long,
        stepMs: Long = 16L,
        clockTimeNanos: LongArray = longArrayOf(1_000_000_000L),
    ) {
        val frames = (totalMs / stepMs).toInt().coerceAtLeast(1)
        repeat(frames) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            clockTimeNanos[0] += stepMs * 1_000_000L
            frameClock.sendFrame(clockTimeNanos[0])
            ShadowLooper.idleMainLooper(stepMs, TimeUnit.MILLISECONDS)
        }
        composeView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(3200, android.view.View.MeasureSpec.EXACTLY),
        )
        composeView.layout(0, 0, 1080, 3200)
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        frameClock.sendFrame(clockTimeNanos[0] + 1_000_000L)
        ShadowLooper.idleMainLooper(1L, TimeUnit.MILLISECONDS)
    }

    private fun invokeClickWithClock(
        frameClock: androidx.compose.runtime.BroadcastFrameClock,
        composeView: ComposeView,
        tag: String,
        clockTimeNanos: LongArray,
    ): Boolean {
        pumpComposeFrames(frameClock, composeView, totalMs = 32L, clockTimeNanos = clockTimeNanos)
        val root = composeView.getChildAt(0) as? ViewRootForTest ?: return false
        val queue = ArrayDeque<SemanticsNode>()
        queue.add(root.semanticsOwner.unmergedRootSemanticsNode)
        var target: SemanticsNode? = null
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (cur.config.getOrNull(SemanticsProperties.TestTag) == tag) {
                target = cur
                break
            }
            queue.addAll(cur.children)
        }
        val action = target?.config?.getOrNull(SemanticsActions.OnClick)?.action ?: return false
        val invoked = action.invoke()
        pumpComposeFrames(frameClock, composeView, totalMs = 16L, clockTimeNanos = clockTimeNanos)
        return invoked
    }

    @Test
    fun stoppedReceiverCannotResumeFromItsLastDisplayedTrack() {
        val vm = DazzitViewModel(ApplicationProvider.getApplicationContext<Application>())
        vm._uiState.value = vm.uiState.value.copy(
            activeTrack = sampleTrack("peer:fixture", "Synthetic"),
            usbLockedRateHz = 44100, usbSelectedAltSummary = "alt 1", streamBufferMs = 60,
        )
        vm.receiverListener.onStop()
        val stopped = vm.uiState.value
        assertEquals(null, stopped.usbLockedRateHz)
        assertEquals(null, stopped.usbSelectedAltSummary)
        assertEquals(0, stopped.streamBufferMs)
        vm.togglePlayPause(bypassMechanicalGate = true)
        assertFalse(vm.uiState.value.isPlaying)
        vm._uiState.value = stopped.copy(isMechanicalGatePending = true, mechanicalGateKind = MechanicalGateKind.RESUME)
        vm.commitMechanicalPlayback()
        assertFalse(vm.uiState.value.isPlaying)
        vm.receiverListener.onResume()
        assertFalse(vm.uiState.value.isPlaying)
        assertEquals(app.dazzit.player.core.PlaybackState.Stopped, vm.uiState.value.playbackState)
    }

    @Test
    fun viewModelMechanicalGateBlocksImmediatePlayForMechanicalStylesAndAllowsHardwareBypass() {
        assertTrue(PlayerUiStyle.VINYL.isMechanicalGateStyle)
        assertTrue(PlayerUiStyle.CASSETTE.isMechanicalGateStyle)
        assertTrue(PlayerUiStyle.CD_PLAYER.isMechanicalGateStyle)
        assertTrue(PlayerUiStyle.CD_TRAY.isMechanicalGateStyle)
        assertFalse(PlayerUiStyle.DEFAULT.isMechanicalGateStyle)
        assertFalse(PlayerUiStyle.COVERFLOW.isMechanicalGateStyle)
        assertTrue(PlayerUiStyle.VINYL.mechanicalMiniplayerLeadInMs() > 0L)
        assertEquals(0L, PlayerUiStyle.DEFAULT.mechanicalMiniplayerLeadInMs())

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DazzitViewModel(app)
        // Wait for initial Dispatchers.IO DataStore emission so it does not overwrite setPlayerUiStyle below
        repeat(40) {
            if (vm.uiState.value.isStartupReady) return@repeat
            Thread.sleep(20L)
            ShadowLooper.idleMainLooper(16L, TimeUnit.MILLISECONDS)
        }

        val track = sampleTrack("vm_gate_1", "After Dark", "Asian Kung-Fu Generation")

        // Mirror MainActivity.onStart. An expanded deck alone can also belong to a stopped activity.
        AppPowerPolicy.update { it.copy(screenInteractive = true) }
        vm.setAppVisible(true)
        // Expanded Vinyl: track selection prepares silently until screen commits token
        vm.setPlayerExpanded(true)
        vm.setPlayerUiStyle(PlayerUiStyle.VINYL)
        vm.setAnimationsEnabled(true)
        ShadowLooper.idleMainLooper(32L, TimeUnit.MILLISECONDS)

        vm.selectTrackAndPlay(track)
        ShadowLooper.idleMainLooper(32L, TimeUnit.MILLISECONDS)
        val gatedState = vm.uiState.value
        assertEquals(track.id, gatedState.activeTrack?.id)
        assertFalse("Audio must remain silent until Vinyl tonearm drops", gatedState.isPlaying)
        assertTrue(gatedState.isMechanicalGatePending)
        assertEquals(MechanicalGateKind.TRACK_LOAD, gatedState.mechanicalGateKind)

        // Stale token must be ignored
        vm.commitMechanicalPlayback(gatedState.mechanicalGateToken + 999L)
        assertFalse(vm.uiState.value.isPlaying)
        assertTrue(vm.uiState.value.isMechanicalGatePending)

        // A metadata-only row has no resumable engine. Hold a real, paused request
        // at a synthetic opener so this transport test never touches USB or a decoder.
        assertFalse(vm.localEngine.tryResume(track.id))
        val finish = java.util.concurrent.CountDownLatch(1)
        vm.localEngine.playUri(
            uri = Uri.parse("content://test/silent"), trackId = track.id, startPaused = true,
            usbDirectOpener = {
                finish.await(30L, TimeUnit.SECONDS)
                error("End of synthetic output session")
            },
            onPosition = { _, _ -> }, onCompleted = {}, onError = {},
        )
        try {
            assertFalse(vm.localEngine.tryResume("different-request"))
            // Matching token starts playback
            vm.commitMechanicalPlayback(gatedState.mechanicalGateToken)
            assertTrue(vm.uiState.value.isPlaying)
            assertFalse(vm.uiState.value.isMechanicalGatePending)
            assertEquals(MechanicalGateKind.NONE, vm.uiState.value.mechanicalGateKind)

            // Pause cleanly, then tap Miniplayer-style resume (no bypass): stages RESUME gate, second tap cancels
            vm.togglePlayPause(bypassMechanicalGate = true)
            assertFalse(vm.uiState.value.isPlaying)
            vm.togglePlayPause(bypassMechanicalGate = false)
            assertFalse(vm.uiState.value.isPlaying)
            assertTrue(vm.uiState.value.isMechanicalGatePending)
            assertEquals(MechanicalGateKind.RESUME, vm.uiState.value.mechanicalGateKind)
            vm.togglePlayPause(bypassMechanicalGate = false)
            assertFalse(vm.uiState.value.isPlaying)
            assertFalse(vm.uiState.value.isMechanicalGatePending)

            // Hardware/media button bypass commits immediately on Cassette
            vm.setPlayerUiStyle(PlayerUiStyle.CASSETTE)
            vm.togglePlayPause(bypassMechanicalGate = true)
            assertTrue(vm.uiState.value.isPlaying)
            assertFalse(vm.uiState.value.isMechanicalGatePending)

            // Collapsed Miniplayer on CD Tray delays playback by mechanicalMiniplayerLeadInMs()
            vm.togglePlayPause(bypassMechanicalGate = true)
            vm.setPlayerExpanded(false)
            vm.setPlayerUiStyle(PlayerUiStyle.CD_TRAY)
            vm.togglePlayPause(bypassMechanicalGate = false)
            assertFalse(vm.uiState.value.isPlaying)
            assertTrue(vm.uiState.value.isMechanicalGatePending)
            ShadowLooper.idleMainLooper(120L, TimeUnit.MILLISECONDS)
            assertFalse("CD Tray Miniplayer gate must still be waiting at 120ms", vm.uiState.value.isPlaying)
            ShadowLooper.idleMainLooper(240L, TimeUnit.MILLISECONDS)
            assertTrue("CD Tray Miniplayer gate should commit after lead-in elapses", vm.uiState.value.isPlaying)
            assertFalse(vm.uiState.value.isMechanicalGatePending)

            // DEFAULT & COVERFLOW never gate playback
            vm.setPlayerUiStyle(PlayerUiStyle.DEFAULT)
            vm.togglePlayPause(bypassMechanicalGate = true) // pause
            vm.togglePlayPause(bypassMechanicalGate = false)
            assertTrue(vm.uiState.value.isPlaying)
            assertFalse(vm.uiState.value.isMechanicalGatePending)

            // Home leaves Cassette expanded but no animation callback can arrive.
            vm.togglePlayPause(bypassMechanicalGate = true)
            vm.setPlayerExpanded(true)
            vm.setPlayerUiStyle(PlayerUiStyle.CASSETTE)
            vm.togglePlayPause(bypassMechanicalGate = false)
            assertTrue(vm.uiState.value.isMechanicalGatePending)
            vm.setAppVisible(false)
            ShadowLooper.idleMainLooper(32L, TimeUnit.MILLISECONDS)
            assertFalse(vm.uiState.value.isMechanicalGatePending)
            assertTrue(vm.uiState.value.isPlaying)
            vm.selectTrackAndPlay(track.copy(id = "background-next"))
            assertEquals("background-next", vm.uiState.value.activeTrack?.id)
            assertFalse(vm.uiState.value.isMechanicalGatePending)

        } finally {
            vm.localEngine.invalidateOutput()
            finish.countDown()
            vm.stopAndReset()
        }
    }

    @Test
    fun vinylTonearmDelaysPlaybackUntilSwingAndDropFinishAndCancelsOnSecondTap() {
        val controller = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val activity = controller.get()
        val (frameClock, recomposer, scope) = createClockHarness()
        val clockTimeNanos = longArrayOf(1_000_000_000L)
        val track = sampleTrack("v_gate", "Plastic Love", "Mariya Takeuchi")
        try {
            val composeView = ComposeView(activity).apply { setParentCompositionContext(recomposer) }
            var toggleCalls = 0
            var commitCalls = 0
            var cancelCalls = 0

            activity.setContentView(composeView)
            composeView.setContent {
                ProvideDazzitAdaptive {
                    DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = true)) {
                        VinylNowPlayingScreen(
                            uiState = DazzitUiState(
                                activeTrack = track,
                                isPlaying = false,
                                durationMs = 200_000L,
                                positionMs = 0L,
                                settings = UserSettings(
                                    animationsEnabled = true,
                                    playerUiStyle = PlayerUiStyle.VINYL,
                                ),
                            ),
                            onOpenAudioFile = {},
                            onMinimize = {},
                            onNavigateHome = {},
                            onNavigateLibrary = {},
                            onNavigateEq = {},
                            onNavigateProbe = {},
                            onNavigateSettings = {},
                            onTogglePlayPause = { toggleCalls++ },
                            onCommitMechanicalPlayback = { commitCalls++ },
                            onCancelMechanicalPlayback = { cancelCalls++ },
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onStopAndReset = {},
                            onRestartTrack = {},
                            onCyclePlaybackMode = {},
                            onSeekTo = {},
                            onVolumeChange = {},
                            onToggleLyrics = {},
                            onDockIndexChange = {},
                            onPivotSmartDj = {},
                            onSelectTrack = {},
                            onSetSmartDjVoice = {},
                            onSetSmartTransitions = {},
                            onLoadLrcFile = {},
                            onRefreshLyrics = {},
                            onSearchLyricsWithMetadata = { _, _, _ -> },
                            onToggleAutoRomanize = {},
                            onPlayFromUpNext = {},
                            onRemoveFromUpNext = {},
                            onMoveUpNext = { _, _ -> },
                            onClearUpNext = {},
                            onToggleLikeTrack = {},
                            onAddTrackToPlaylist = { _, _ -> },
                            onCreatePlaylist = { _, _ -> },
                        )
                    }
                }
            }

            pumpComposeFrames(frameClock, composeView, 64L, clockTimeNanos = clockTimeNanos)
            assertTrue(invokeClickWithClock(frameClock, composeView, "vinyl_tonearm_assembly", clockTimeNanos))
            assertEquals("Playback must NOT start immediately on tonearm tap", 0, toggleCalls)
            assertEquals(0, commitCalls)

            // At 240ms (lift 140ms + mid-swing < 210ms), stylus has NOT dropped yet -> still 0 calls
            pumpComposeFrames(frameClock, composeView, 240L, clockTimeNanos = clockTimeNanos)
            assertEquals("Playback must wait until lift+swing+drop finish", 0, toggleCalls)

            // After full lift (140ms) + swing (210ms) + drop (140ms) = 490ms -> commits playback
            pumpComposeFrames(frameClock, composeView, 400L, clockTimeNanos = clockTimeNanos)
            assertEquals(1, toggleCalls)

            // Also verify mid-swing tap cancels an externally staged mechanical gate without committing
            val cancelView = ComposeView(activity).apply { setParentCompositionContext(recomposer) }
            var pendingCommitCalls = 0
            var pendingCancelCalls = 0
            activity.setContentView(cancelView)
            cancelView.setContent {
                ProvideDazzitAdaptive {
                    DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = true)) {
                        VinylNowPlayingScreen(
                            uiState = DazzitUiState(
                                activeTrack = track,
                                isPlaying = false,
                                durationMs = 200_000L,
                                positionMs = 0L,
                                mechanicalGateToken = 77L,
                                mechanicalGateKind = MechanicalGateKind.TRACK_LOAD,
                                isMechanicalGatePending = true,
                                settings = UserSettings(
                                    animationsEnabled = true,
                                    playerUiStyle = PlayerUiStyle.VINYL,
                                ),
                            ),
                            onOpenAudioFile = {},
                            onMinimize = {},
                            onNavigateHome = {},
                            onNavigateLibrary = {},
                            onNavigateEq = {},
                            onNavigateProbe = {},
                            onNavigateSettings = {},
                            onTogglePlayPause = {},
                            onCommitMechanicalPlayback = { pendingCommitCalls++ },
                            onCancelMechanicalPlayback = { pendingCancelCalls++ },
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onStopAndReset = {},
                            onRestartTrack = {},
                            onCyclePlaybackMode = {},
                            onSeekTo = {},
                            onVolumeChange = {},
                            onToggleLyrics = {},
                            onDockIndexChange = {},
                            onPivotSmartDj = {},
                            onSelectTrack = {},
                            onSetSmartDjVoice = {},
                            onSetSmartTransitions = {},
                            onLoadLrcFile = {},
                            onRefreshLyrics = {},
                            onSearchLyricsWithMetadata = { _, _, _ -> },
                            onToggleAutoRomanize = {},
                            onPlayFromUpNext = {},
                            onRemoveFromUpNext = {},
                            onMoveUpNext = { _, _ -> },
                            onClearUpNext = {},
                            onToggleLikeTrack = {},
                            onAddTrackToPlaylist = { _, _ -> },
                            onCreatePlaylist = { _, _ -> },
                        )
                    }
                }
            }
            pumpComposeFrames(frameClock, cancelView, 160L, clockTimeNanos = clockTimeNanos)
            assertEquals(0, pendingCommitCalls)
            assertTrue(invokeClickWithClock(frameClock, cancelView, "vinyl_tonearm_assembly", clockTimeNanos))
            assertEquals(1, pendingCancelCalls)
            pumpComposeFrames(frameClock, cancelView, 500L, clockTimeNanos = clockTimeNanos)
            assertEquals("Canceled mid-swing drop must not start playback later", 0, pendingCommitCalls)
        } finally {
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun cassetteCdDiscmanAndCdTrayDelayPlaybackUntilCoverLidOrTrayCloses() {
        val controller = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val activity = controller.get()
        val (frameClock, recomposer, scope) = createClockHarness()
        val clockTimeNanos = longArrayOf(1_000_000_000L)
        val track = sampleTrack("mech_gate", "Stay With Me", "Miki Matsubara")

        try {
            // 1) Cassette: open door via Eject, press Play -> silent until 3-stage close (210ms + 110ms) completes
            var cassettePlayCalls = 0
            val cassetteView = ComposeView(activity).apply { setParentCompositionContext(recomposer) }
            activity.setContentView(cassetteView)
            cassetteView.setContent {
                ProvideDazzitAdaptive {
                    DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = true)) {
                        CassetteNowPlayingScreen(
                            uiState = DazzitUiState(
                                activeTrack = track,
                                isPlaying = false,
                                durationMs = 200_000L,
                                settings = UserSettings(animationsEnabled = true, playerUiStyle = PlayerUiStyle.CASSETTE),
                            ),
                            onOpenAudioFile = {},
                            onMinimize = {},
                            onNavigateHome = {},
                            onNavigateLibrary = {},
                            onNavigateEq = {},
                            onNavigateProbe = {},
                            onNavigateSettings = {},
                            onTogglePlayPause = { cassettePlayCalls++ },
                            onCommitMechanicalPlayback = { cassettePlayCalls++ },
                            onCancelMechanicalPlayback = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onStopAndReset = {},
                            onRestartTrack = {},
                            onCyclePlaybackMode = {},
                            onSeekTo = {},
                            onVolumeChange = {},
                            onToggleLyrics = {},
                            onDockIndexChange = {},
                            onPivotSmartDj = {},
                            onSelectTrack = {},
                            onSetSmartDjVoice = {},
                            onSetSmartTransitions = {},
                            onLoadLrcFile = {},
                            onRefreshLyrics = {},
                            onSearchLyricsWithMetadata = { _, _, _ -> },
                            onToggleAutoRomanize = {},
                            onPlayFromUpNext = {},
                            onRemoveFromUpNext = {},
                            onMoveUpNext = { _, _ -> },
                            onClearUpNext = {},
                            onToggleLikeTrack = {},
                            onAddTrackToPlaylist = { _, _ -> },
                            onCreatePlaylist = { _, _ -> },
                        )
                    }
                }
            }
            pumpComposeFrames(frameClock, cassetteView, 64L, clockTimeNanos = clockTimeNanos)
            assertTrue(invokeClickWithClock(frameClock, cassetteView, "cassette_key_eject", clockTimeNanos))
            pumpComposeFrames(frameClock, cassetteView, 160L, clockTimeNanos = clockTimeNanos)
            assertTrue(invokeClickWithClock(frameClock, cassetteView, "cassette_key_play", clockTimeNanos))
            assertEquals("Cassette audio must not start right on Play tap while open", 0, cassettePlayCalls)
            pumpComposeFrames(frameClock, cassetteView, 180L, clockTimeNanos = clockTimeNanos)
            assertEquals("Cassette audio must not start before cover latches", 0, cassettePlayCalls)
            pumpComposeFrames(frameClock, cassetteView, 300L, clockTimeNanos = clockTimeNanos)
            assertEquals(1, cassettePlayCalls)

            // 2) CD Discman: closed Play delays 160ms optical focus/spin-up lead-in
            var cdPlayCalls = 0
            val cdView = ComposeView(activity).apply { setParentCompositionContext(recomposer) }
            activity.setContentView(cdView)
            cdView.setContent {
                ProvideDazzitAdaptive {
                    DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = true)) {
                        CdPlayerNowPlayingScreen(
                            uiState = DazzitUiState(
                                activeTrack = track,
                                isPlaying = false,
                                durationMs = 200_000L,
                                settings = UserSettings(animationsEnabled = true, playerUiStyle = PlayerUiStyle.CD_PLAYER),
                            ),
                            onOpenAudioFile = {},
                            onMinimize = {},
                            onNavigateHome = {},
                            onNavigateLibrary = {},
                            onNavigateEq = {},
                            onNavigateProbe = {},
                            onNavigateSettings = {},
                            onTogglePlayPause = { cdPlayCalls++ },
                            onCommitMechanicalPlayback = { cdPlayCalls++ },
                            onCancelMechanicalPlayback = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onStopAndReset = {},
                            onRestartTrack = {},
                            onCyclePlaybackMode = {},
                            onSeekTo = {},
                            onVolumeChange = {},
                            onToggleLyrics = {},
                            onDockIndexChange = {},
                            onPivotSmartDj = {},
                            onSelectTrack = {},
                            onSetSmartDjVoice = {},
                            onSetSmartTransitions = {},
                            onLoadLrcFile = {},
                            onRefreshLyrics = {},
                            onSearchLyricsWithMetadata = { _, _, _ -> },
                            onToggleAutoRomanize = {},
                            onPlayFromUpNext = {},
                            onRemoveFromUpNext = {},
                            onMoveUpNext = { _, _ -> },
                            onClearUpNext = {},
                            onToggleLikeTrack = {},
                            onAddTrackToPlaylist = { _, _ -> },
                            onCreatePlaylist = { _, _ -> },
                        )
                    }
                }
            }
            pumpComposeFrames(frameClock, cdView, 64L, clockTimeNanos = clockTimeNanos)
            assertTrue(invokeClickWithClock(frameClock, cdView, "cd_key_play", clockTimeNanos))
            pumpComposeFrames(frameClock, cdView, 80L, clockTimeNanos = clockTimeNanos)
            assertEquals("CD Discman must finish spin-up lead-in before starting audio", 0, cdPlayCalls)
            pumpComposeFrames(frameClock, cdView, 180L, clockTimeNanos = clockTimeNanos)
            assertEquals(1, cdPlayCalls)

            // 3) CD Tray: open tray via key, press Play -> silent during 500ms retract + radial seek + 90ms settle
            var trayPlayCalls = 0
            val trayView = ComposeView(activity).apply { setParentCompositionContext(recomposer) }
            activity.setContentView(trayView)
            trayView.setContent {
                ProvideDazzitAdaptive {
                    DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = true)) {
                        CdTrayNowPlayingScreen(
                            uiState = DazzitUiState(
                                activeTrack = track,
                                isPlaying = false,
                                durationMs = 200_000L,
                                settings = UserSettings(animationsEnabled = true, playerUiStyle = PlayerUiStyle.CD_TRAY),
                            ),
                            onOpenAudioFile = {},
                            onMinimize = {},
                            onNavigateHome = {},
                            onNavigateLibrary = {},
                            onNavigateEq = {},
                            onNavigateProbe = {},
                            onNavigateSettings = {},
                            onTogglePlayPause = { trayPlayCalls++ },
                            onCommitMechanicalPlayback = { trayPlayCalls++ },
                            onCancelMechanicalPlayback = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onStopAndReset = {},
                            onRestartTrack = {},
                            onCyclePlaybackMode = {},
                            onSeekTo = {},
                            onVolumeChange = {},
                            onToggleLyrics = {},
                            onDockIndexChange = {},
                            onPivotSmartDj = {},
                            onSelectTrack = {},
                            onSetSmartDjVoice = {},
                            onSetSmartTransitions = {},
                            onLoadLrcFile = {},
                            onRefreshLyrics = {},
                            onSearchLyricsWithMetadata = { _, _, _ -> },
                            onToggleAutoRomanize = {},
                            onPlayFromUpNext = {},
                            onRemoveFromUpNext = {},
                            onMoveUpNext = { _, _ -> },
                            onClearUpNext = {},
                            onToggleLikeTrack = {},
                            onAddTrackToPlaylist = { _, _ -> },
                            onCreatePlaylist = { _, _ -> },
                        )
                    }
                }
            }
            pumpComposeFrames(frameClock, trayView, 64L, clockTimeNanos = clockTimeNanos)
            assertTrue(invokeClickWithClock(frameClock, trayView, "cd_tray_key_eject", clockTimeNanos))
            pumpComposeFrames(frameClock, trayView, 520L, clockTimeNanos = clockTimeNanos)
            assertTrue(invokeClickWithClock(frameClock, trayView, "cd_tray_key_play", clockTimeNanos))
            assertEquals("CD Tray audio must not start while tray is open", 0, trayPlayCalls)
            pumpComposeFrames(frameClock, trayView, 360L, clockTimeNanos = clockTimeNanos)
            assertEquals("CD Tray audio must stay silent during tray retraction", 0, trayPlayCalls)
            pumpComposeFrames(frameClock, trayView, 480L, clockTimeNanos = clockTimeNanos)
            assertEquals(1, trayPlayCalls)
        } finally {
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
