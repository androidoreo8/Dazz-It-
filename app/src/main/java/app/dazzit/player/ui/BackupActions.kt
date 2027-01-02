package app.dazzit.player.ui

import android.content.Context
import android.net.Uri
import app.dazzit.player.BuildConfig
import app.dazzit.player.core.BackupAppData
import app.dazzit.player.core.BackupBundle
import app.dazzit.player.core.BackupBundleCodec
import app.dazzit.player.core.BackupEqualizerSnapshot
import app.dazzit.player.core.BackupPreference
import app.dazzit.player.core.BackupRestoreSummary
import app.dazzit.player.core.BackupSection
import app.dazzit.player.core.BackupSettingsSnapshot
import app.dazzit.player.core.BackupThemeSnapshot
import app.dazzit.player.core.EasyEqPrefs
import app.dazzit.player.core.GitHubReleaseUpdater
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.SpeakerAutoEqEngine
import app.dazzit.player.core.UpdateChannel
import app.dazzit.player.core.dsp.PeqProfiles
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.DeclarativeThemePack
import app.dazzit.player.data.DisplayRefreshRateTarget
import app.dazzit.player.data.DixxitMixStore
import app.dazzit.player.data.DixxitPreset
import app.dazzit.player.data.LinkedTrackStore
import app.dazzit.player.data.LinkedTracks
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.ListeningStatsRepository
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.PlayerDockAction
import app.dazzit.player.data.PlaylistRepository
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.SpeedDial
import app.dazzit.player.data.SpeedDialRules
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.data.StanShelfStore
import app.dazzit.player.data.mergeBackupPlaylists
import app.dazzit.player.share.ListeningPreset
import app.dazzit.player.sync.ProfilePlan
import app.dazzit.player.ui.screens.PlayerControls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

data class BackupStatus(val busy: Boolean = false, val message: String? = null)

// These settings are read directly by the player and notification service, outside DataStore.
private val playerControlRanges = mapOf(
    "anchor" to 0..2, "min_anchor" to 0..2,
    "bottom" to 0..80, "edge" to 0..80, "min_bottom" to 0..80, "min_edge" to 0..80,
)
private val shortcutSlots = listOf("slot0", "slot1")

private fun playerControlSettings(context: Context): Map<String, BackupPreference> = buildMap {
    val saved = PlayerControls.prefs(context).all
    for ((key, range) in playerControlRanges) {
        val value = saved[key] as? Int ?: continue
        if (value in range) put("player_controls.$key", BackupPreference("int", value.toString()))
    }
    for (slot in shortcutSlots) {
        val id = saved[slot] as? String ?: continue
        if (id.isEmpty() || PlayerDockAction.byId(id) != null) put("player_controls.$slot", BackupPreference("string", id))
    }
}

private class SideSwitch(val read: (Context) -> Boolean, val write: (Context, Boolean) -> Unit)

private fun fileSwitch(file: String, key: String, default: Boolean) = SideSwitch(
    { it.getSharedPreferences(file, Context.MODE_PRIVATE).getBoolean(key, default) },
    { context, on -> context.getSharedPreferences(file, Context.MODE_PRIVATE).edit().putBoolean(key, on).apply() },
)

// MixxIt!, Draw and the update channel keep their choices in their own files.
private val sideSwitches = mapOf(
    "mixxit.auto" to SideSwitch(DixxitMixStore.Companion::isAutoEnabled, DixxitMixStore.Companion::setAutoEnabled),
    "mixxit.pick_style" to SideSwitch(DixxitMixStore.Companion::isAutoPickStyle, DixxitMixStore.Companion::setAutoPickStyle),
    "mixxit.match_loudness" to SideSwitch(DixxitMixStore.Companion::isAutoMatchLoudness, DixxitMixStore.Companion::setAutoMatchLoudness),
    "mixxit.smart_queue" to SideSwitch(DixxitMixStore.Companion::isAutoSmartQueue, DixxitMixStore.Companion::setAutoSmartQueue),
    "mixxit.skip_silence" to SideSwitch(DixxitMixStore.Companion::isAutoSkipSilence, DixxitMixStore.Companion::setAutoSkipSilence),
    "mixxit.strict_native" to SideSwitch(
        { DixxitMixStore.ensureAutoPrefsLoaded(it); DixxitMixStore.strictNativeFlow.value },
        DixxitMixStore.Companion::setStrictNative,
    ),
    "draw.sounds" to fileSwitch("dazz_draw", "sounds", true),
    "awake.player" to fileSwitch("dazzit_keep_screen_on_rules", "keep_on_player", false),
    "awake.player_full" to fileSwitch("dazzit_keep_screen_on_rules", "keep_on_player_fs", false),
    "awake.lyrics_full" to fileSwitch("dazzit_keep_screen_on_rules", "keep_on_lyrics_fs", false),
) + listOf(
    "pause_vol_zero" to false, "resume_vol_up" to false,
    "pause_bt_disconnect" to true, "resume_bt_connect" to false,
    "pause_dac_disconnect" to true, "resume_dac_connect" to false,
    "pause_wired_disconnect" to true, "resume_wired_connect" to false,
    "pause_other_media" to true, "resume_other_media_stop" to true,
).associate { (key, default) -> "auto_rules.$key" to fileSwitch("dazzit_playback_auto_rules", key, default) }
private const val MIX_PRESET = "mixxit.preset"
private const val UPDATE_CHANNEL = "updater.channel"

private fun sideSettings(context: Context): Map<String, BackupPreference> = buildMap {
    for ((key, switch) in sideSwitches) put(key, BackupPreference("boolean", switch.read(context).toString()))
    put(MIX_PRESET, BackupPreference("string", DixxitMixStore.autoPreset(context).name))
    GitHubReleaseUpdater.chosenChannel(context)?.let { put(UPDATE_CHANNEL, BackupPreference("string", it.id)) }
}

/** Checks every value before changing any of them. */
private fun sideSettingsWrites(context: Context, values: Map<String, BackupPreference>): List<() -> Unit> {
    val work = mutableListOf<() -> Unit>()
    for ((key, switch) in sideSwitches) {
        val saved = values[key] ?: continue
        val on = saved.value.toBooleanStrictOrNull()
        require(saved.type == "boolean" && on != null)
        work += { switch.write(context, on) }
    }
    values[MIX_PRESET]?.let { saved ->
        require(saved.type == "string")
        DixxitPreset.entries.firstOrNull { it.name == saved.value }?.let { work += { DixxitMixStore.setAutoPreset(context, it) } }
    }
    values[UPDATE_CHANNEL]?.let { saved ->
        require(saved.type == "string")
        UpdateChannel.entries.firstOrNull { it.id == saved.value }?.let { work += { GitHubReleaseUpdater.saveChannel(context, it) } }
    }
    return work
}

/** Owned by the ViewModel: changing shell or closing Settings must not interrupt a restore. */
class BackupActions internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<DazzitUiState>,
    private val settings: SettingsRepository,
    private val stats: ListeningStatsRepository,
    private val playlists: PlaylistRepository,
    private val writeLock: Mutex,
    private val links: LinkedTrackStore,
    private val library: PeqLibrary,
    private val appearance: AppearanceCommands,
    private val playlistsReady: () -> Boolean = { true },
    private val activate: (Boolean, PeqPreset) -> Unit,
) {
    internal var profileProvider: (() -> app.dazzit.player.sync.ProfileSync)? = null

    private val progress = MutableStateFlow(BackupStatus())
    val status = progress.asStateFlow()

    fun export(uri: Uri, selected: Set<BackupSection>) = runTask("Exporting…", "Export failed") {
        val payload = buildBackupJson(selected)
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(payload) }
        "Backup saved"
    }

    fun restore(uri: Uri, selected: Set<BackupSection>) = runTask("Restoring…", "Restore failed") {
        val text = checkNotNull(context.contentResolver.openInputStream(uri)).use(BackupBundleCodec::read)
        applyBackupJson(text, selected).message()
    }

    private fun runTask(label: String, failure: String, action: suspend () -> String) {
        if (progress.value.busy) return
        if (!state.value.isStartupReady || !playlistsReady()) {
            progress.value = BackupStatus(message = "Try again after startup.")
            return
        }
        progress.value = BackupStatus(true, label)
        scope.launch(Dispatchers.IO) {
            val result = try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                e.message?.takeIf { it.length <= 100 } ?: failure
            } catch (_: Exception) {
                failure
            } catch (_: StackOverflowError) {
                "Invalid backup."
            }
            progress.value = BackupStatus(message = result)
        }
    }

    internal val ready get() = state.value.isStartupReady && playlistsReady()

    internal suspend fun buildBackupJson(selected: Set<BackupSection>): String =
        BackupBundleCodec.encode(
            if (BackupSection.LISTENING_HISTORY in selected) {
                profileProvider?.invoke()?.export(selected) ?: buildBundle(selected)
            } else buildBundle(selected)
        )

    internal suspend fun buildBundle(selected: Set<BackupSection>): BackupBundle {
        val current = state.value
        val user = settings.settingsFlow.first()
        val lists = current.customPlaylists.takeIf { BackupSection.PLAYLISTS in selected }
        val data = if (BackupSection.APP_DATA in selected) {
            BackupAppData(
                StanShelfStore.ensureLoaded(context), SpeedDial.load(context), user.likedTrackIds,
                starRatings = StarRatingsStore.ensureLoaded(context),
            )
        } else null
        val referenced = referencedTracks(lists, data)
        val linked = if (referenced.isEmpty()) emptyList() else {
            val live = current.linkedTracks.filter { it.id in referenced && LinkedTracks.isRememberable(it) }
                .map(LinkedTracks::from)
            LinkedTracks.merge(links.load(strict = true).filter { it.id in referenced }, live, allowEviction = false)
                .map { it.copy(coverUrl = "") }
        }
        val eq = if (BackupSection.EQUALIZER_SETTINGS in selected) {
            EasyEqPrefs.ensureLoaded(context)
            SpeakerAutoEqEngine.ensureLoaded(context)
            val profiles = library.profiles.value.associate { it.name to PeqProfiles.toJson(it) }
            val savedPresets = ListeningPreset.exportSavedPresets(
                context.getSharedPreferences(ListeningPreset.PREFS_NAME, Context.MODE_PRIVATE).all,
            )
            BackupEqualizerSnapshot(
                current.eqEnabled, PeqProfiles.toJson(current.eqPreset), profiles,
                library.bindings().filterValues { it in profiles }, settings.backupPreferences(eq = true),
                EasyEqPrefs.state.value, SpeakerAutoEqEngine.state.value, savedPresets,
            )
        } else null
        val theme = if (BackupSection.THEMES in selected) {
            val pack = DeclarativeThemePack.fromCurrentSettings(user)
            BackupThemeSnapshot(user.activeThemePackName, DeclarativeThemePack.exportJson(pack))
        } else null
        return BackupBundle(
            schemaVersion = BackupBundle.CURRENT_SCHEMA_VERSION,
            appVersion = BuildConfig.VERSION_NAME,
            includedSections = selected.map { it.name }.sorted(),
            history = if (BackupSection.LISTENING_HISTORY in selected) stats.backup() else null,
            appData = data,
            preferences = if (BackupSection.SETTINGS in selected) {
                settings.backupPreferences(eq = false) + playerControlSettings(context) +
                    sideSettings(context)
            } else null,
            playlists = lists,
            linkedTracks = linked,
            eq = eq,
            themes = theme,
        )
    }

    /** Changes from another device. Every step can safely run again after an interruption. */
    internal suspend fun applyProfile(plan: ProfilePlan) {
        if (plan.putPlaylists.isNotEmpty() || plan.dropPlaylists.isNotEmpty()) writeLock.withLock {
            val put = plan.putPlaylists.associateBy { it.id }
            while (true) {
                val before = state.value.customPlaylists
                val known = before.mapTo(hashSetOf()) { it.id }
                val next = before.filterNot { it.id in plan.dropPlaylists }.map { put[it.id] ?: it } +
                    plan.putPlaylists.filterNot { it.id in known }
                playlists.save(next)
                val updated = state.updateAndGet {
                    if (it.customPlaylists === before) it.copy(customPlaylists = next) else it
                }
                if (updated.customPlaylists === next) break
            }
        }
        SpeedDial.sync(context, plan.addPins, plan.dropPins, plan.dropPlaylists, plan.restoreQuickAdd)
        StanShelfStore.sync(context, plan.addShelf, plan.dropShelf)
        settings.changeLikedTracks(plan.like, plan.unlike)
        if (plan.ratings.isNotEmpty()) StarRatingsStore.restore(context, plan.ratings, merge = true, durable = true)
        if (plan.clearSettings.isNotEmpty()) settings.clearProfileSettings(plan.clearSettings)
        if (plan.settings.isNotEmpty()) restoreSettings(plan.settings)
        if (plan.history != ListeningStatsData()) stats.restore(plan.history, profile = true)
    }

    internal suspend fun forgetPlays(extra: ListeningStatsData, undoId: String) = stats.subtract(extra, undoId)

    internal suspend fun applyBackupJson(text: String, selected: Set<BackupSection>): BackupRestoreSummary {
        val bundle = BackupBundleCodec.decode(text).getOrThrow()
        var playlistIds = emptyMap<String, String>()
        var missingQuickAdd = false
        var missingPins = 0
        return BackupBundleCodec.restore(bundle, selected) { section ->
            when (section) {
                BackupSection.PLAYLISTS -> {
                    val incoming = requireNotNull(bundle.playlists)
                    if (incoming.isEmpty()) return@restore false
                    restoreLinks(bundle, referencedTracks(incoming, null))
                    playlistIds = restorePlaylists(incoming)
                }
                BackupSection.LISTENING_HISTORY -> {
                    val history = requireNotNull(bundle.history)
                    if (history == ListeningStatsData()) return@restore false
                    val profile = profileProvider?.invoke()
                    if (profile == null || !profile.restoreHistory(history, bundle.historyProfile)) {
                        stats.restore(history)
                    }
                }
                BackupSection.APP_DATA -> {
                    if (bundle.schemaVersion == 1) {
                        val names = Json.decodeFromString<Set<String>>(requireNotNull(bundle.pinnedArtistsJson))
                        if (names.none { it.isNotBlank() }) return@restore false
                        StanShelfStore.restore(context, names)
                    } else {
                        val data = requireNotNull(bundle.appData)
                        val ratings = requireNotNull(StarRatingsStore.validateRatings(data.starRatings))
                        val dial = data.speedDial
                        if (ratings.isEmpty() && data.artists.isEmpty() && data.likedTrackIds.isEmpty() &&
                            dial.pins.isEmpty() && dial.quickAddId == null) return@restore false
                        restoreLinks(bundle, referencedTracks(null, data))
                        val existing = state.value.customPlaylists.associate { it.id to it.id }
                        val targets = (existing + playlistIds).filterValues { it in existing }
                        SpeedDial.restore(context, dial, targets)
                        missingQuickAdd = dial.quickAddId != null && dial.quickAddId !in targets
                        missingPins = SpeedDialRules.missingPlaylistPins(dial, targets)
                        StanShelfStore.restore(context, data.artists)
                        settings.addLikedTracks(data.likedTrackIds)
                        if (ratings.isNotEmpty()) StarRatingsStore.restore(context, ratings, merge = true)
                    }
                }
                BackupSection.SETTINGS -> {
                    if (bundle.schemaVersion == 1) restoreLegacySettings(requireNotNull(bundle.settings))
                    else return@restore restoreSettings(requireNotNull(bundle.preferences))
                }
                BackupSection.EQUALIZER_SETTINGS -> {
                    val eq = requireNotNull(bundle.eq)
                    val preset = library.restore(eq)
                    EasyEqPrefs.restore(context, eq.easy)
                    SpeakerAutoEqEngine.restore(context, eq.speaker)
                    val values = if (eq.enabled) eq.preferences + ("graphic_eq_enabled" to BackupPreference("boolean", "false"))
                        else eq.preferences
                    settings.restorePreferences(values, eq = true)
                    val savedPresets = ListeningPreset.importSavedPresets(eq.listeningPresets)
                    if (savedPresets.isNotEmpty()) {
                        val edit = context.getSharedPreferences(ListeningPreset.PREFS_NAME, Context.MODE_PRIVATE).edit()
                        for ((name, code) in savedPresets) edit.putString(name, code)
                        check(edit.commit())
                    }
                    withContext(Dispatchers.Main.immediate) { activate(eq.enabled, preset) }
                }
                BackupSection.THEMES -> {
                    val theme = requireNotNull(bundle.themes)
                    val pack = DeclarativeThemePack.parseAndValidate(requireNotNull(theme.themePackJson)).getOrThrow()
                    appearance.restoreThemePack(pack, theme.activeThemePackName)
                }
            }
            true
        }.copy(missingQuickAdd = missingQuickAdd, missingPlaylistPins = missingPins)
    }

    private suspend fun restoreSettings(values: Map<String, BackupPreference>): Boolean {
        val editor = PlayerControls.prefs(context).edit()
        var controls = false
        for ((key, range) in playerControlRanges) {
            val saved = values["player_controls.$key"] ?: continue
            val value = saved.value.toIntOrNull()
            require(saved.type == "int" && value != null && value in range)
            editor.putInt(key, value)
            controls = true
        }
        for (slot in shortcutSlots) {
            val saved = values["player_controls.$slot"] ?: continue
            require(saved.type == "string")
            if (saved.value.isNotEmpty() && PlayerDockAction.byId(saved.value) == null) continue
            editor.putString(slot, saved.value)
            controls = true
        }
        val side = sideSettingsWrites(context, values)
        val restored = settings.restorePreferences(values, eq = false)
        if (controls) check(editor.commit())
        side.forEach { it() }
        return controls || side.isNotEmpty() || restored
    }

    private suspend fun restoreLegacySettings(snap: BackupSettingsSnapshot) {
        snap.deepPerformanceMode?.let { settings.setDeepPerformanceMode(it) }
        snap.seamlessQualityUpgradeEnabled?.let { settings.setSeamlessQualityUpgradeEnabled(it) }
        snap.directSourceStreamEnabled?.let { settings.setDirectSourceStreamEnabled(it) }
        snap.smartLyricSyncEnabled?.let { settings.setSmartLyricSyncEnabled(it) }
        snap.smartLyricEnabledModels?.let { settings.setSmartLyricEnabledModels(it.toSet()) }
        snap.displayRefreshRateTarget?.let { settings.setDisplayRefreshRateTarget(DisplayRefreshRateTarget.fromStoredName(it)) }
        snap.githubUpdaterRepoSlug?.let { settings.setGithubUpdaterRepoSlug(it) }
        snap.widditDisplayName?.let { settings.setWidditDisplayName(it) }
    }

    private suspend fun restorePlaylists(incoming: List<CustomPlaylist>): Map<String, String> = writeLock.withLock {
        // If the user edited a playlist during the disk write, merge again on that newer list.
        var before = state.value.customPlaylists
        var merged = mergeBackupPlaylists(before, incoming)
        while (merged.playlists != before) {
            playlists.save(merged.playlists)
            val updated = state.updateAndGet {
                if (it.customPlaylists === before) it.copy(customPlaylists = merged.playlists) else it
            }
            if (updated.customPlaylists === merged.playlists) break
            before = updated.customPlaylists
            merged = mergeBackupPlaylists(before, incoming)
        }
        merged.ids
    }

    private fun referencedTracks(lists: List<CustomPlaylist>?, data: BackupAppData?): Set<String> = buildSet {
        lists?.forEach { addAll(it.trackIds) }
        data?.let {
            addAll(it.likedTrackIds)
            addAll(it.starRatings.keys)
            for (pin in it.speedDial.pins) if (pin.kind == PinKind.SONG) add(pin.id)
        }
    }

    private suspend fun restoreLinks(bundle: BackupBundle, ids: Set<String>) {
        val incoming = bundle.linkedTracks.filter { it.id in ids }.map { it.copy(coverUrl = "") }
            .filter { LinkedTracks.isRememberable(it.toLibraryTrack()) }
        if (incoming.isEmpty()) return
        val saved = links.remember(incoming, allowEviction = false).map { it.toLibraryTrack() }
        state.update { it.copy(linkedTracks = (it.linkedTracks + saved).distinctBy { track -> track.id }) }
    }
}
