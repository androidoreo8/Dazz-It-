package app.dazzit.player

import app.dazzit.player.core.BackupAppData
import app.dazzit.player.core.BackupBundle
import app.dazzit.player.core.BackupBundleCodec
import app.dazzit.player.core.BackupEqualizerSnapshot
import app.dazzit.player.core.BackupPreference
import app.dazzit.player.core.BackupSection
import app.dazzit.player.core.BackupThemeSnapshot
import app.dazzit.player.core.EasyEqState
import app.dazzit.player.core.GitHubReleaseUpdater
import app.dazzit.player.core.SpeakerEqProfileState
import app.dazzit.player.core.UpdateChannel
import app.dazzit.player.core.dsp.Dazzhhh
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PeqProfiles
import app.dazzit.player.share.ListeningPreset
import app.dazzit.player.share.RoomPreset
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.DeclarativeThemePack
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.DixxitMixStore
import app.dazzit.player.data.LinkedTrack
import app.dazzit.player.data.LinkedTrackStore
import app.dazzit.player.data.ListeningSessionEntry
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.ListeningStatsRepository
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.PlaylistRepository
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.SpeedDial
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.data.SpeedDialRules
import app.dazzit.player.data.SpeedDialState
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.data.TrackStatEntry
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.isPortableSetting
import app.dazzit.player.data.mergeBackupPlaylists
import app.dazzit.player.data.mergeListeningStats
import app.dazzit.player.sync.ProfilePlan
import app.dazzit.player.sync.ProfileState
import app.dazzit.player.sync.ProfileStore
import app.dazzit.player.ui.AppearanceCommands
import app.dazzit.player.ui.BackupActions
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.PeqLibrary
import app.dazzit.player.ui.PeqOutput
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

class BackupRoundTripTest {
    @Test fun privateAndTransientSettingsAreExcluded() {
        for (key in listOf(
            "subsonic_servers_json", "jellyfin_servers_json", "network_shares_json",
            "scrobble_config_json", "discord_presence_config_json", "addon_sources_json",
            "lyrics_providers_json", "myCookie", "refresh_TOKEN", "api_secret", "passwordHash",
            "account_session_id", "savedCredentials", "tree_uri", "custom_download_folder_uri",
            "custom_cache_folder_uri", "custom_lrc_uris_json", "persisted_permissions",
            "last_played_track", "last_position_ms", "install_time", "seen_version",
            "updater_snoozed_until_ms", "updater_never_remind_version", "r2r_dac_json",
            "tier_b_usb_exclusive_enabled", "usb_prompt", "device_eq_bindings_json", "graphic_eq_enabled",
            "startup_volume_enabled", "startup_volume_percent",
        )) assertFalse(key, isPortableSetting(key))
        for (key in listOf("player_ui_style", "ui_size_mode", "lyrics_offset_ms", "animation_speed", "download_folders")) {
            assertTrue(key, isPortableSetting(key))
        }
    }

    @Test fun playlistsKeepOrderMissingReferencesAndClashesAcrossRepeatedImports() {
        val original = CustomPlaylist("1", "Rock", listOf("a"), 1)
        val clash = original.copy(trackIds = listOf("b", "missing", "b"))
        val incoming = listOf(clash, original.copy(id = "2"), CustomPlaylist("3", "Empty"))
        val first = mergeBackupPlaylists(listOf(original), incoming)
        val newId = first.ids.getValue("1")
        assertTrue(newId != "1")
        assertEquals(listOf(original, clash.copy(id = newId), incoming.last()), first.playlists)
        assertEquals(first, mergeBackupPlaylists(first.playlists, incoming))
        val dial = SpeedDialState(listOf(SpeedDialPin(PinKind.PLAYLIST, "custom_playlist_1", "Rock")), "1")
        val mapped = SpeedDialRules.merge(SpeedDialState(), dial, first.ids)
        assertEquals(newId, mapped.quickAddId)
        assertEquals("custom_playlist_$newId", mapped.pins.single().id)
        assertEquals(mapped, SpeedDialRules.merge(mapped, dial, first.ids))
    }

    @Test fun differentSessionsOfTheSameTrackOnTheSameDayCountOnceEach() {
        val session = ListeningSessionEntry("a", "Title", "Singer", "Album", "FLAC", true,
            startedAtMs = 100, durationMs = 12, dateIso = "2026-01-02", hourOfDay = 10)
        val track = TrackStatEntry("a", "Title", "Singer", "Album", "FLAC", true, 44100, 16, 1, 12L)
        val a = ListeningStatsData(totalPlays = 1, tracks = mapOf("a" to track),
            dailyPlays = mapOf(session.dateIso to 1), playLog = listOf(session))
        val b = a.copy(playLog = listOf(session.copy(startedAtMs = 200, durationMs = 30)))
        val merged = mergeListeningStats(a, b)
        assertEquals(2, merged.totalPlays)
        assertEquals(42L, merged.totalListeningMs)
        assertEquals(42L, merged.losslessListeningMs)
        assertEquals(2, merged.hourlyPlays[10])
        assertEquals(2, merged.dailyPlays[session.dateIso])
        assertEquals(42L, merged.dailyMs[session.dateIso])
        assertEquals(track.copy(plays = 2, listenMs = 42), merged.tracks["a"])
        assertEquals(merged, mergeListeningStats(merged, b))
    }

    @Test fun historyKeepsLargerCountersAndOneCopyOfEachSession() {
        val track = TrackStatEntry("a", "Title", "Singer", "Album", "FLAC", true, 44100, 16, 4, 20L)
        val session = ListeningSessionEntry("a", "Title", "Singer", "Album", "FLAC", true,
            startedAtMs = 100, durationMs = 12, dateIso = "2026-01-02")
        val a = ListeningStatsData(totalPlays = 4, tracks = mapOf("a" to track),
            dailyPlays = mapOf("2026-01-01" to 3, "2026-01-02" to 1), playLog = listOf(session))
        val b = a.copy(tracks = mapOf("a" to track.copy(plays = 2, listenMs = 40)),
            dailyPlays = mapOf("2026-01-02" to 2), playLog = listOf(session.copy(durationMs = 30)))
        val merged = mergeListeningStats(a, b)
        assertEquals(track.copy(listenMs = 40), merged.tracks["a"])
        assertEquals(5, merged.totalPlays)
        assertEquals(2, merged.dailyPlays["2026-01-02"])
        assertEquals(30L, merged.playLog.single().durationMs)
        assertEquals(merged, mergeListeningStats(merged, b))
    }

    @Test fun legacyPlaceholdersAreAbsentAndFailedWritesNeverCount() = runBlocking {
        val raw = """{"schemaVersion":1,"listeningHistoryJson":"ListeningStatsData(...)",
            "equalizer":{"eqEnabled":true,"eqPresetJson":"Test|-6"},"playlistsJson":"Road,Home",
            "settings":{"deepPerformanceMode":true},"appDataJson":"{\"queueCount\":4}",
            "pinnedArtistsJson":"[\"Singer\"]"}"""
        val legacy = BackupBundleCodec.decode(raw).getOrThrow()
        val summary = BackupBundleCodec.restore(legacy, BackupSection.entries.toSet()) {
            if (it == BackupSection.SETTINGS) error("Disk full")
            true
        }
        assertEquals(listOf(BackupSection.APP_DATA), summary.restoredSections)
        assertEquals(listOf(BackupSection.SETTINGS), summary.failedSections)
        assertEquals(setOf(BackupSection.LISTENING_HISTORY, BackupSection.EQUALIZER_SETTINGS,
            BackupSection.PLAYLISTS, BackupSection.THEMES), summary.skippedSections.toSet())
        assertTrue(summary.message().contains("Restored: Pinned artists"))
        assertTrue(summary.message().contains("Not in file:"))
    }

    @Test fun rejectsNewerBrokenOversizeAndPrivateFiles() {
        val newer = BackupBundleCodec.decode("""{"schemaVersion":3,"history":"new format"}""")
        assertTrue(newer.exceptionOrNull()?.message.orEmpty().contains("Unsupported backup version 3"))
        assertTrue(BackupBundleCodec.decode("{}").isFailure)
        assertTrue(BackupBundleCodec.decode("""{"schemaVersion":2,"playlists":["broken"]}""").isFailure)
        val large = ByteArray(BackupBundleCodec.MAX_BYTES + 1).inputStream()
        assertTrue(runCatching { BackupBundleCodec.read(large) }.isFailure)
        val bad = CustomPlaylist("id", "Test", listOf("https://example.com/song?token=private"))
        assertTrue(runCatching { BackupBundleCodec.encode(BackupBundle(2, playlists = listOf(bad))) }.isFailure)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupRepositoryRoundTripTest {
    // Pins are shared by the whole process and restoring adds to them, so each test starts without any.
    @org.junit.Before fun clearSpeedDial() {
        val app = RuntimeEnvironment.getApplication()
        SpeedDial.load(app).pins.forEach { SpeedDial.unpin(app, it.kind, it.id) }
        SpeedDial.clearQuickAdd(app)
    }

    @Test fun artworkVideoRestoresLegacyClipsAndKeepsOffSeparateFromTheNewChoice() = runBlocking {
        val repo = SettingsRepository(RuntimeEnvironment.getApplication())
        val legacy = "track_artwork_video_enabled"
        repo.setArtworkVideo(true, true)
        val saved = repo.backupPreferences(false)
        assertEquals(BackupPreference("boolean", "true"), saved[legacy])
        assertEquals(BackupPreference("boolean", "true"), saved["prefer_music_video"])
        repo.restorePreferences(mapOf(legacy to BackupPreference("boolean", "true")), false)
        assertTrue(repo.settingsFlow.first().trackArtworkVideoEnabled)
        assertFalse(repo.settingsFlow.first().preferMusicVideo)
        repo.restorePreferences(saved, false)
        assertTrue(repo.settingsFlow.first().preferMusicVideo)
        repo.restorePreferences(mapOf(legacy to BackupPreference("boolean", "false")), false)
        assertFalse(repo.settingsFlow.first().trackArtworkVideoEnabled)
        assertFalse(repo.settingsFlow.first().preferMusicVideo)
        assertFalse("prefer_music_video" in repo.backupPreferences(true))
    }

    @Test fun privateLinkNeverReachesThePendingFile() {
        val store = ProfileStore(RuntimeEnvironment.getApplication())
        val unsafe = CustomPlaylist("p", "List", listOf("https://example.invalid/song?sig=private"))
        val plan = ProfilePlan(putPlaylists = listOf(unsafe))
        assertTrue(runCatching { store.save(ProfileState(pending = plan)) }.isFailure)
        assertFalse(store.interrupted)
        assertFalse(store.exists)
    }

    @Test fun retryingProfileApplyAndUndoPreservesLaterPlaysAndUnsetPreferences() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = SettingsRepository(app)
        val stats = ListeningStatsRepository(app)
        val state = MutableStateFlow(DazzitUiState())
        val actions = BackupActions(app, this, state, settings, stats,
            PlaylistRepository(app), Mutex(), LinkedTrackStore(File(app.filesDir, "sync-links.json")),
            PeqLibrary(app, { PeqOutput("output", "Wired") }, {}), AppearanceCommands(state, this, settings, app) {}) { _, _ -> }
        val start = stats.backup().totalPlays
        val plan = ProfilePlan(
            settings = mapOf("dark_theme" to BackupPreference("boolean", "false")),
            history = ListeningStatsData(totalPlays = start + 7),
        )
        repeat(2) { actions.applyProfile(plan) }
        assertEquals(start + 7, stats.backup().totalPlays)
        assertEquals("false", settings.backupPreferences(false)["dark_theme"]?.value)
        stats.restore(ListeningStatsData(totalPlays = start + 8), profile = true)
        repeat(2) {
            actions.forgetPlays(ListeningStatsData(totalPlays = 7), "undo-test")
            actions.applyProfile(ProfilePlan(clearSettings = setOf("dark_theme")))
        }
        assertEquals(start + 1, stats.backup().totalPlays)
        assertFalse("dark_theme" in settings.backupPreferences(false))
    }

    @Test fun appDataAcceptsOldFilesAndMergesOnlyValidRatings() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = SettingsRepository(app)
        val state = MutableStateFlow(DazzitUiState())
        val actions = BackupActions(app, this, state, settings, ListeningStatsRepository(app),
            PlaylistRepository(app), Mutex(), LinkedTrackStore(File(app.filesDir, "rating-links.json")),
            PeqLibrary(app, { PeqOutput("output", "Wired") }, {}), AppearanceCommands(state, this, settings, app) {}) { _, _ -> }
        val sections = setOf(BackupSection.APP_DATA)
        val old = """{"schemaVersion":2,"appData":{"artists":[],"speedDial":{"pins":[],"quickAddId":null},"likedTrackIds":[]}}"""
        StarRatingsStore.importJson(app, """{"old":4}""", merge = false)
        try {
            actions.applyBackupJson(old, sections)
            assertEquals(4f, StarRatingsStore.ratingOf("old"), 0f)
            fun file(values: Map<String, Float>) = BackupBundleCodec.encode(BackupBundle(2,
                appData = BackupAppData(emptySet(), SpeedDialState(), emptySet(), values)))
            val bad = actions.applyBackupJson(file(mapOf("old" to 0f, "invalid" to 6f)), sections)
            assertEquals(listOf(BackupSection.APP_DATA), bad.failedSections)
            assertEquals(4f, StarRatingsStore.ratingOf("old"), 0f)
            val restored = actions.applyBackupJson(file(mapOf("new" to 3.25f)), sections)
            assertEquals(listOf(BackupSection.APP_DATA), restored.restoredSections)
            StarRatingsStore.setRating(app, "new", 3.25f)
            assertEquals(3.25f, StarRatingsStore.ratingOf("new"), 0f)
            assertEquals(4f, StarRatingsStore.ratingOf("old"), 0f)
        } finally {
            StarRatingsStore.importJson(app, "{}", merge = false)
        }
    }

    @Test fun appDataOnlyKeepsQuickAddUntilPlaylistExists() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = SettingsRepository(app)
        val state = MutableStateFlow(DazzitUiState(customPlaylists = listOf(CustomPlaylist("old", "Old"))))
        val actions = BackupActions(app, this, state, settings, ListeningStatsRepository(app),
            PlaylistRepository(app), Mutex(), LinkedTrackStore(File(app.filesDir, "quick-add-links.json")),
            PeqLibrary(app, { PeqOutput("output", "Wired") }, {}), AppearanceCommands(state, this, settings, app) {}) { _, _ -> }
        val sections = setOf(BackupSection.APP_DATA)
        fun backup(id: String): String {
            val dial = SpeedDialState(listOf(SpeedDialPin(PinKind.PLAYLIST, "custom_playlist_$id", id)), id)
            return BackupBundleCodec.encode(BackupBundle(2, appData = BackupAppData(emptySet(), dial, emptySet())))
        }
        actions.applyBackupJson(backup("old"), sections)
        val result = actions.applyBackupJson(backup("new"), sections)
        assertTrue(result.message().contains("Quick Add unchanged"))
        assertEquals(1, result.missingPlaylistPins)
        assertEquals("old", SpeedDial.state.value.quickAddId)
        state.value = state.value.copy(customPlaylists = state.value.customPlaylists + CustomPlaylist("new", "New"))
        val retry = actions.applyBackupJson(backup("new"), sections)
        assertFalse(retry.missingQuickAdd)
        assertEquals(0, retry.missingPlaylistPins)
        assertEquals("new", SpeedDial.state.value.quickAddId)
    }

    @Test fun oldWheelAndTraySelectionsSurviveChangingViews() = runBlocking {
        val repo = SettingsRepository(RuntimeEnvironment.getApplication())
        repo.restorePreferences(mapOf(
            "library_theme" to BackupPreference("string", "WHEEL"),
            "player_ui_style" to BackupPreference("string", "CD_TRAY"),
            "cd_player_config_json" to BackupPreference("string", """{"showLaserBeam":false}"""),
        ), eq = false)
        assertEquals(DefaultLibraryStyle.WHEEL, repo.settingsFlow.first().defaultLibraryStyle)
        assertTrue(repo.settingsFlow.first().cdPlayerConfig.tray)
        repo.setDefaultLibraryStyle(DefaultLibraryStyle.RIGHT_ARC)
        repo.setPlayerUiStyle(PlayerUiStyle.VINYL)
        val changed = repo.settingsFlow.first()
        assertEquals(DefaultLibraryStyle.RIGHT_ARC, changed.defaultLibraryStyle)
        assertTrue(changed.cdPlayerConfig.tray)
        assertFalse(changed.cdPlayerConfig.showLaserBeam)
        repo.setPlayerUiStyle(PlayerUiStyle.CD_PLAYER)
        assertFalse(repo.settingsFlow.first().cdPlayerConfig.tray)
    }

    @Test fun validatesDeclaredTypesEvenWhenNoValueExistsYet() = runBlocking {
        val repo = SettingsRepository(RuntimeEnvironment.getApplication())
        val invalid = mapOf("deep_performance_mode" to BackupPreference("string", "true"))
        assertTrue(runCatching { repo.restorePreferences(invalid, false) }.isFailure)
        assertFalse(repo.restorePreferences(mapOf("unknown" to BackupPreference("int", "7"),
            "network_shares_json" to BackupPreference("string", "private")), false))
        val typed = mapOf("deep_performance_mode" to BackupPreference("boolean", "true"),
            "lyrics_offset_ms" to BackupPreference("int", "-250"), "animation_speed" to BackupPreference("float", "1.3"),
            "startup_page_mode" to BackupPreference("string", "LIBRARY"))
        assertTrue(repo.restorePreferences(typed, false))
        assertEquals(typed, repo.backupPreferences(false).filterKeys { it in typed })
        assertEquals("LIBRARY", repo.readInitialBootTabName())
        assertEquals(-250, repo.settingsFlow.first().lyricsOffsetMs)
    }

    @Test fun allSectionsReachTheirStoresAndExportAgain() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = SettingsRepository(app)
        val stats = ListeningStatsRepository(app)
        val lists = PlaylistRepository(app)
        val state = MutableStateFlow(DazzitUiState())
        val library = PeqLibrary(app, { PeqOutput("output", "Wired") }, {})
        val actions = BackupActions(app, this, state, settings, stats, lists, Mutex(),
            LinkedTrackStore(File(app.filesDir, "backup-test-links.json")), library,
            AppearanceCommands(state, this, settings, app) {}) { enabled, preset ->
            state.value = state.value.copy(eqEnabled = enabled, eqPreset = preset)
        }
        val preset = PeqEngine.flatDefault().copy(name = "Headphones", preampDb = -4f)
        val json = PeqProfiles.toJson(preset)
        val savedCode = requireNotNull(
            ListeningPreset.capture(
                UserSettings(),
                true,
                preset,
                dazzmosphere = RoomPreset(enabled = true, angle = 32f, distance = 1.8f, room = 0.4f),
                dazzhhh = Dazzhhh(enabled = true, strength = 0.65f),
            ),
        ).encode()
        val eq = BackupEqualizerSnapshot(true, json, mapOf(preset.name to json), mapOf("output" to preset.name),
            mapOf("bass_db" to BackupPreference("float", "2.5")), EasyEqState(autoSwitchByDevice = false),
            SpeakerEqProfileState(speakerProfileEnabled = true), mapOf("Studio" to savedCode))
        val appData = BackupAppData(setOf("Singer"), SpeedDialState(listOf(
            SpeedDialPin(PinKind.PLAYLIST, "custom_playlist_p", "Mix")), "p"), setOf("missing"),
            starRatings = mapOf("yt:abc" to 3.25f, "missing" to 5f))
        val theme = DeclarativeThemePack(name = "Night", darkTheme = false, playerDockActionIds = listOf("video"))
        settings.setArtworkVideo(false, true)
        val input = BackupBundle(2, history = ListeningStatsData(totalPlays = 7), appData = appData,
            preferences = mapOf("lyrics_offset_ms" to BackupPreference("int", "300")),
            playlists = listOf(CustomPlaylist("p", "Mix", listOf("missing", "yt:abc"), 123)),
            linkedTracks = listOf(LinkedTrack("yt:abc", "Song", "Singer", videoId = "abc")),
            eq = eq, themes = BackupThemeSnapshot(theme.name, DeclarativeThemePack.exportJson(theme)))
        val all = BackupSection.entries.toSet()
        val raw = BackupBundleCodec.encode(input)
        repeat(2) {
            val result = actions.applyBackupJson(raw, all)
            assertEquals(result.message(), all, result.restoredSections.toSet())
        }
        val output = BackupBundleCodec.decode(actions.buildBackupJson(all)).getOrThrow()
        assertEquals(input.playlists, lists.load())
        assertEquals(input.playlists, output.playlists)
        assertEquals("abc", output.linkedTracks.single().videoId)
        assertEquals(input.history, stats.backup())
        assertEquals(input.history, output.history)
        assertEquals(input.appData, output.appData)
        assertEquals(3.25f, StarRatingsStore.ratingOf("yt:abc"), 0f)
        assertEquals(input.preferences?.get("lyrics_offset_ms"), output.preferences?.get("lyrics_offset_ms"))
        assertEquals("Night", output.themes?.activeThemePackName)
        assertFalse(settings.settingsFlow.first().darkTheme)
        assertFalse(settings.settingsFlow.first().trackArtworkVideoEnabled)
        assertTrue(settings.settingsFlow.first().preferMusicVideo)
        assertEquals(listOf("video"), settings.settingsFlow.first().playerDockActionIds)
        val reloaded = PeqLibrary(app, { PeqOutput("output", "Wired") }, {})
        reloaded.start()
        assertEquals(true to preset, reloaded.current())
        assertEquals(preset.name, reloaded.assigned.value)
        assertEquals(eq.profiles, output.eq?.profiles)
        assertEquals(eq.bindings, output.eq?.bindings)
        assertEquals(eq.easy, output.eq?.easy)
        assertEquals(eq.speaker, output.eq?.speaker)
        assertEquals(mapOf("Studio" to savedCode), output.eq?.listeningPresets)
        assertEquals(savedCode, app.getSharedPreferences(ListeningPreset.PREFS_NAME, 0).getString("Studio", null))
        assertEquals(2.5f, settings.settingsFlow.first().bassDb, 0f)
        val controls = app.getSharedPreferences("player_controls", 0)
        controls.edit().putString("slot0", "queue").putString("slot1", "").putInt("min_anchor", 2)
            .putInt("bottom", 37).putString("private", "never export").commit()
        DixxitMixStore.setAutoEnabled(app, true)
        DixxitMixStore.setAutoSkipSilence(app, false)
        GitHubReleaseUpdater.saveChannel(app, UpdateChannel.BETA)
        val only = BackupBundleCodec.decode(actions.buildBackupJson(setOf(BackupSection.SETTINGS))).getOrThrow()
        DixxitMixStore.setAutoEnabled(app, false)
        DixxitMixStore.setAutoSkipSilence(app, true)
        GitHubReleaseUpdater.saveChannel(app, UpdateChannel.NIGHTLY)
        val malformed = only.copy(preferences = only.preferences.orEmpty() +
            ("deep_performance_mode" to BackupPreference("string", "true")))
        val failed = actions.applyBackupJson(BackupBundleCodec.encode(malformed), setOf(BackupSection.SETTINGS))
        assertEquals(listOf(BackupSection.SETTINGS), failed.failedSections)
        assertFalse(DixxitMixStore.isAutoEnabled(app))
        assertEquals(UpdateChannel.NIGHTLY, GitHubReleaseUpdater.loadChannel(app))
        assertFalse("player_controls.private" in only.preferences.orEmpty())
        controls.edit().putString("slot0", "lyrics").putString("slot1", "like")
            .putInt("min_anchor", 0).putInt("bottom", 0).commit()
        actions.applyBackupJson(BackupBundleCodec.encode(only), setOf(BackupSection.SETTINGS))
        assertTrue(DixxitMixStore.isAutoEnabled(app))
        assertFalse(DixxitMixStore.isAutoSkipSilence(app))
        assertEquals(UpdateChannel.BETA, GitHubReleaseUpdater.loadChannel(app))
        DixxitMixStore.setAutoEnabled(app, false)
        DixxitMixStore.setAutoSkipSilence(app, true)
        assertEquals("queue", controls.getString("slot0", null))
        assertEquals("", controls.getString("slot1", null))
        assertEquals(2, controls.getInt("min_anchor", -1))
        assertEquals(37, controls.getInt("bottom", -1))
        assertEquals(setOf(BackupSection.SETTINGS), BackupBundleCodec.availableSections(only))
        assertFalse("bass_db" in only.preferences.orEmpty())
        assertTrue(only.linkedTracks.isEmpty())
    }
}
