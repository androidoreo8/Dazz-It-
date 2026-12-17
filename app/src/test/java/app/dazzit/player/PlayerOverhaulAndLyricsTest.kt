package app.dazzit.player

import android.app.Application
import android.net.Uri
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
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
import app.dazzit.player.hardware.LyricsScript
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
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
import java.io.File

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
        // Duration mismatch > 15s must be rejected
        assertFalse(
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
    fun offlineRomanizerHandlesJapaneseKanjiCompoundsAndChineseHanziPinyin() {
        // Japanese Kanji + Kana + compounds + 々
        val jpLine = LyricsRomanizer.romanizeLine("夜空に星々が輝いて、永遠の愛を誓った", LyricsScript.JAPANESE)
        assertNotNull(jpLine)
        assertTrue("Expected yozora in '$jpLine'", jpLine!!.contains("yozora"))
        assertTrue("Expected hoshiboshi in '$jpLine'", jpLine.contains("hoshiboshi"))
        assertTrue("Expected eien in '$jpLine'", jpLine.contains("eien"))
        assertFalse("Should not contain raw Kanji in '$jpLine'", jpLine.any { it in '\u4E00'..'\u9FFF' })

        // Offline Simplified & Traditional Chinese Hanzi -> Pinyin (works in JVM/Robolectric without ICU)
        val zhSimplified = LyricsRomanizer.romanizeLine("我爱你，永远在一起", LyricsScript.CHINESE)
        assertNotNull(zhSimplified)
        assertTrue("Expected wo ai ni in '$zhSimplified'", zhSimplified!!.contains("wo ai ni"))
        assertTrue("Expected yong yuan in '$zhSimplified'", zhSimplified.contains("yong yuan"))
        assertFalse("Should not leave raw Hanzi in '$zhSimplified'", zhSimplified.any { it in '\u4E00'..'\u9FFF' })

        val zhTraditional = LyricsRomanizer.romanizeLine("回憶裡的月光溫柔", LyricsScript.CHINESE)
        assertNotNull(zhTraditional)
        assertTrue("Expected hui yi in '$zhTraditional'", zhTraditional!!.contains("hui yi"))
        assertTrue("Expected wen rou in '$zhTraditional'", zhTraditional.contains("wen rou"))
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
                        onUpdateBookSpreadConfig = {},
                        onResetBookSpreadConfig = {},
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
}
