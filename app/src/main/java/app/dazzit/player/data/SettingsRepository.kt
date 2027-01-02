package app.dazzit.player.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import app.dazzit.player.core.BackupPreference
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.integrations.DiscordPresenceConfig
import app.dazzit.player.integrations.ScrobbleConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import app.dazzit.player.core.dsp.HeadphoneRooms
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.buffer
import okio.source
import java.util.concurrent.ConcurrentHashMap

private val dazzitSettingsDataStores = ConcurrentHashMap<String, DataStore<Preferences>>()

internal val Context.dazzitDataStore: DataStore<Preferences>
    get() {
        val appCtx = applicationContext ?: this
        val file = appCtx.preferencesDataStoreFile("dazzit_settings_v2")
        val key = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        return dazzitSettingsDataStores.getOrPut(key) {
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                migrations = listOf(SettingsRepository.LegacySettings(appCtx)),
                produceFile = { file },
            )
        }
    }

internal val ConfigJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private inline fun <reified T> decodeOrDefault(raw: String?, fallback: () -> T): T {
    if (raw.isNullOrBlank()) return fallback()
    return try {
        ConfigJson.decodeFromString<T>(raw)
    } catch (_: Exception) {
        fallback()
    }
}

/** Per collector, at most one decoded value per schema key. Edits still read fresh preferences. */
private class SettingsDecodeCache {
    private data class Entry(val raw: String, val value: Any)
    private val entries = mutableMapOf<Preferences.Key<String>, Entry>()
    private var placeJson: String? = null
    private var place: StartPlace? = null

    fun startPlace(raw: String?): StartPlace? {
        if (placeJson != raw) {
            place = StartPlace.decode(raw)
            placeJson = raw
        }
        return place
    }

    inline fun <reified T : Any> decode(prefs: Preferences, key: Preferences.Key<String>, fallback: () -> T): T {
        val raw = prefs[key]
        if (raw.isNullOrBlank()) {
            entries.remove(key)
            return fallback()
        }
        val previous = entries[key]
        if (previous?.raw == raw && previous.value is T) return previous.value
        return decodeOrDefault(raw, fallback).also { entries[key] = Entry(raw, it) }
    }
}

class SettingsRepository(private val context: Context) {

    // Resolving the canonical path can touch disk. Do it once, on first use.
    private val store by lazy { context.dazzitDataStore }

    // A restored legacy flag is indistinguishable from local consent. Never migrate it.
    private val startupStore by lazy {
        val file = java.io.File(context.noBackupFilesDir, "startup_volume.preferences_pb")
        dazzitSettingsDataStores.computeIfAbsent(file.canonicalPath) {
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                produceFile = { file },
            )
        }
    }

    private object Keys : BackupPreferenceSchema() {
        val LIBRARY_THEME = stringPreferencesKey("library_theme")
        val DEFAULT_LIBRARY_STYLE = stringPreferencesKey("default_library_style")
        val SEEKBAR_STYLE = stringPreferencesKey("seekbar_style")
        val PLAY_SWIPE_UP = stringPreferencesKey("play_swipe_up_action")
        val PLAY_SWIPE_DOWN = stringPreferencesKey("play_swipe_down_action")
        val MODE_SWIPE_LEFT = stringPreferencesKey("mode_swipe_left_action")
        val MODE_SWIPE_RIGHT = stringPreferencesKey("mode_swipe_right_action")
        val QUEUE_SWIPE_UP = stringPreferencesKey("queue_swipe_up_action")
        val QUEUE_SWIPE_DOWN = stringPreferencesKey("queue_swipe_down_action")
        val QUEUE_SWIPE_LEFT = stringPreferencesKey("queue_swipe_left_action")
        val QUEUE_SWIPE_RIGHT = stringPreferencesKey("queue_swipe_right_action")
        val SHUFFLE_TAP_ACTION = stringPreferencesKey("shuffle_tap_action")
        val QUEUE_TAP_ACTION = stringPreferencesKey("queue_tap_action")
        val CONTROLS_FADE_SECONDS = intPreferencesKey("controls_fade_seconds")
        val FADE_SEEKBAR = booleanPreferencesKey("fade_seekbar")
        val FADE_BOTTOM_BUTTONS = booleanPreferencesKey("fade_bottom_buttons")
        val FADE_TOP_BUTTONS = booleanPreferencesKey("fade_top_buttons")
        val FADE_ACTION_DOCK = booleanPreferencesKey("fade_action_dock")
        val TEXT_FADE_SECONDS = intPreferencesKey("text_fade_seconds")
        val HUD_FADE_SECONDS = intPreferencesKey("hud_fade_seconds")
        val FADE_GHOST_OPACITY = booleanPreferencesKey("fade_ghost_opacity")
        val HINT_HIGHLIGHTS = booleanPreferencesKey("hint_highlights")
        val SHOW_REMAINING_TIME = booleanPreferencesKey("show_remaining_time")
        val SHOW_PLAYBACK_NOTES = booleanPreferencesKey("show_playback_notes")
        val SHOW_ARTWORK_WAVE_OVERLAY = booleanPreferencesKey("show_artwork_wave_overlay")
        val PLAYER_NAV_BUTTON_TARGET = stringPreferencesKey("player_nav_button_target")
        val STARTUP_PAGE_MODE = stringPreferencesKey("startup_page_mode")
        val START_PLACE = stringPreferencesKey("start_place")
        val LAST_NAV_TAB = stringPreferencesKey("last_nav_tab")
        val LAST_SETTINGS_CATEGORY = stringPreferencesKey("last_settings_category")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val ANIMATION_SPEED = floatPreferencesKey("animation_speed")
        val HIDE_STATUS_BAR = booleanPreferencesKey("hide_status_bar")
        val LIBRARY_SCROLL_MODE = stringPreferencesKey("library_scroll_mode")
        val AUTO_PLAY_ON_LIBRARY_SELECT = booleanPreferencesKey("auto_play_on_library_select")
        val FIRST_TAP_INSTA_PLAY = booleanPreferencesKey("first_tap_insta_play")
        val PLAYER_UI_STYLE = stringPreferencesKey("player_ui_style")
        val MINIPLAYER_TRANSITION_STYLE = stringPreferencesKey("miniplayer_transition_style")
        val MINIPLAYER_MANUAL_TOGGLE_ENABLED = booleanPreferencesKey("miniplayer_manual_toggle_enabled")
        val PERFORMANCE_TELEMETRY_ENABLED = booleanPreferencesKey("performance_telemetry_enabled")
        val RESCAN_INTERVAL_VALUE = intPreferencesKey("rescan_interval_value")
        val RESCAN_INTERVAL_UNIT = stringPreferencesKey("rescan_interval_unit")
        val SMART_TRANSITIONS = booleanPreferencesKey("smart_transitions")
        val SMART_DJ_VOICE = booleanPreferencesKey("smart_dj_voice")
        val MERGE_LISTENING_STATS = booleanPreferencesKey("merge_listening_stats")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val ARC_CONFIG_JSON = stringPreferencesKey("arc_config_json")
        val CARD_DECK_CONFIG_JSON = stringPreferencesKey("card_deck_config_json")
        val CLUSTER_CONFIG_JSON = stringPreferencesKey("cluster_config_json")
        val DOOR_FLIP_CONFIG_JSON = stringPreferencesKey("door_flip_config_json")
        val WALL_3D_CONFIG_JSON = stringPreferencesKey("wall_3d_config_json")
        val COVER_FLOW_CONFIG_JSON = stringPreferencesKey("cover_flow_config_json")
        val DEFAULT_PLAYER_CONFIG_JSON = stringPreferencesKey("default_player_config_json")
        val COVERFLOW_PLAYER_CONFIG_JSON = stringPreferencesKey("coverflow_player_config_json")
        val CASSETTE_PLAYER_CONFIG_JSON = stringPreferencesKey("cassette_player_config_json")
        val VINYL_PLAYER_CONFIG_JSON = stringPreferencesKey("vinyl_player_config_json")
        val CD_PLAYER_CONFIG_JSON = stringPreferencesKey("cd_player_config_json")
        val CD_TRAY_PLAYER_CONFIG_JSON = stringPreferencesKey("cd_tray_player_config_json")
        val UI_SOUNDS_ENABLED = booleanPreferencesKey("ui_sounds_enabled")
        val INTERFACE_SOUNDS_ENABLED = booleanPreferencesKey("interface_sounds_enabled")
        val LIBRARY_UI_SOUNDS_ENABLED = booleanPreferencesKey("library_ui_sounds_enabled")
        val LIBRARY_UI_SOUND_CHANNEL = stringPreferencesKey("library_ui_sound_channel")
        val PLAYER_UI_SOUNDS_ENABLED = booleanPreferencesKey("player_ui_sounds_enabled")
        val PLAYER_UI_SOUND_CHANNEL = stringPreferencesKey("player_ui_sound_channel")
        val UI_SOUND_PRESET = stringPreferencesKey("ui_sound_preset")
        val UI_SOUND_VOLUME = floatPreferencesKey("ui_sound_volume")
        val MUTE_UI_SOUNDS_WHILE_PLAYING = booleanPreferencesKey("mute_ui_sounds_while_playing")
        val CUSTOM_UI_SOUND_NAME = stringPreferencesKey("custom_ui_sound_name")
        val SHOW_BOTTOM_LYRICS_CAPTION = booleanPreferencesKey("show_bottom_lyrics_caption")
        val LYRICS_CANVAS_BACKDROP = booleanPreferencesKey("lyrics_canvas_backdrop")
        val ONLINE_LYRICS_ENABLED = booleanPreferencesKey("online_lyrics_enabled")
        val TRANSLATE_LYRICS = booleanPreferencesKey("translate_lyrics")
        val LYRIC_LANGUAGE = stringPreferencesKey("lyric_language")
        val AUTO_ROMANIZE_LYRICS = booleanPreferencesKey("auto_romanize_lyrics")
        val LYRICS_ANIMATION_STYLE = stringPreferencesKey("lyrics_animation_style")
        val LYRICS_FONT_SCALE = floatPreferencesKey("lyrics_font_scale")
        val LYRICS_CENTER_ALIGNED = booleanPreferencesKey("lyrics_center_aligned")
        val CUSTOM_LRC_URIS_JSON = stringPreferencesKey("custom_lrc_uris_json")
        val STEM_ANY_TIME = booleanPreferencesKey("stem_any_time")
        val AUTO_SWITCH_EQ_BY_DEVICE = booleanPreferencesKey("auto_switch_eq_by_device")
        val DEVICE_EQ_BINDINGS_JSON = stringPreferencesKey("device_eq_bindings_json")
        val TIER_A_BIT_PERFECT_ENABLED = booleanPreferencesKey("tier_a_bit_perfect_enabled")
        val TIER_B_USB_EXCLUSIVE_ENABLED = booleanPreferencesKey("tier_b_usb_exclusive_enabled")
        val USB_AUTO_OPEN = booleanPreferencesKey("usb_auto_open")
        val USB_PROMPT = stringPreferencesKey("usb_prompt")
        val USB_ASK_OPEN = booleanPreferencesKey("usb_ask_open")
        val USB_RELEASE = stringPreferencesKey("usb_release")
        val USB_DELAY = intPreferencesKey("usb_release_delay")
        val DSD_OUTPUT_MODE = stringPreferencesKey("dsd_output_mode")
        val GRAPHIC_EQ_ENABLED = booleanPreferencesKey("graphic_eq_enabled")
        val GRAPHIC_EQ_BANDS_JSON = stringPreferencesKey("graphic_eq_bands_json")
        val TONE_ENABLED = booleanPreferencesKey("tone_enabled")
        val BASS_DB = floatPreferencesKey("bass_db")
        val TREBLE_DB = floatPreferencesKey("treble_db")
        val CHANNEL_BALANCE = floatPreferencesKey("channel_balance")
        val PURE_MODE = booleanPreferencesKey("pure_mode")
        val HEADPHONE_ROOMS = stringPreferencesKey("dazzmosphere_json")
        val CROSSFEED = stringPreferencesKey("crossfeed")
        val IMPULSE_ENABLED = booleanPreferencesKey("impulse_enabled")
        val IMPULSE_NAME = stringPreferencesKey("impulse_name")
        val TRANSLATION_ON_TOP = booleanPreferencesKey("translation_on_top")
        val DOWNLOAD_FOLDERS = booleanPreferencesKey("download_folders")
        val PREFER_CD_QUALITY = booleanPreferencesKey("prefer_cd_quality")
        val DITHER_MODE = stringPreferencesKey("dither_mode")
        val VERIFICATION_CHECKLIST_JSON = stringPreferencesKey("verification_checklist_json")
        val HOME_FEED_MODE = stringPreferencesKey("home_feed_mode")
        val LOCAL_RECENTLY_ADDED_LIMIT = intPreferencesKey("local_recently_added_limit")
        val STREAMING_RECENTLY_ADDED_LIMIT = intPreferencesKey("streaming_recently_added_limit")
        val BATTERY_BAR_INDICATOR_ENABLED = booleanPreferencesKey("battery_bar_indicator_enabled")
        val LIKED_TRACK_IDS_JSON = stringPreferencesKey("liked_track_ids_json")
        val ONLINE_METADATA_AND_ART_ENABLED = booleanPreferencesKey("online_metadata_and_art_enabled")
        val LYRICS_SAVE_DESTINATION = stringPreferencesKey("lyrics_save_destination")
        val LYRICS_PROVIDERS_JSON = stringPreferencesKey("lyrics_providers_json")
        val SPOTIFY_CANVAS_ENABLED = booleanPreferencesKey("spotify_canvas_enabled")
        val SPOTIFY_CANVAS_MATCH_ALL_TRACKS = booleanPreferencesKey("spotify_canvas_match_all_tracks")
        val SPOTIFY_CANVAS_OPACITY = floatPreferencesKey("spotify_canvas_opacity")
        val SPOTIFY_AUTO_SYNC_PLAYLISTS = booleanPreferencesKey("spotify_auto_sync_playlists")
        val LYRICS_WINDOW_STYLE = stringPreferencesKey("lyrics_window_style")
        val LYRICS_BEHAVIOR_JSON = stringPreferencesKey("lyrics_behavior_json")
        val LYRICS_OFFSET_MS = intPreferencesKey("lyrics_offset_ms")
        val ADDON_SOURCES_JSON = stringPreferencesKey("addon_sources_json")
        val ALLOW_LOCAL_HTTP_FOR_MODULES = booleanPreferencesKey("allow_local_http_for_modules")
        val SCROBBLE_CONFIG_JSON = stringPreferencesKey("scrobble_config_json")
        val DISCORD_PRESENCE_CONFIG_JSON = stringPreferencesKey("discord_presence_config_json")
        val DITHER_SETTINGS_JSON = stringPreferencesKey("dither_settings_json")
        val TUNING_432_JSON = stringPreferencesKey("tuning_432_json")
        val TUBE_AMP_JSON = stringPreferencesKey("tube_amp_json")
        val APP_THEME_STYLE = stringPreferencesKey("app_theme_style")
        val PLAYER_DOCK_ACTIONS_JSON = stringPreferencesKey("player_dock_actions_json")
        val PLAYER_DOCK_BUTTON_SCALE = floatPreferencesKey("player_dock_button_scale")
        val UI_SIZE_MODE = stringPreferencesKey("ui_size_mode")
        val STARTUP_VOLUME_ENABLED = booleanPreferencesKey("startup_volume_enabled")
        val STARTUP_VOLUME_PERCENT = intPreferencesKey("startup_volume_percent")
        val QUEUE_AUTO_CONTINUE_ENABLED = booleanPreferencesKey("queue_auto_continue_enabled")
        val RECENT_SEARCHES_JSON = stringPreferencesKey("recent_searches_json")
        val YOUTUBE_MUSIC_AUTO_SYNC_PLAYLISTS = booleanPreferencesKey("youtube_music_auto_sync_playlists")
        val SHOW_AUDIO_CODEC_BADGE = booleanPreferencesKey("show_audio_codec_badge")
        val STORAGE_VISIBILITY_MODE = stringPreferencesKey("storage_visibility_mode")
        val CUSTOM_DOWNLOAD_FOLDER_URI = stringPreferencesKey("custom_download_folder_uri")
        val CUSTOM_CACHE_FOLDER_URI = stringPreferencesKey("custom_cache_folder_uri")
        val DOWNLOAD_INCLUDE_ART = booleanPreferencesKey("download_include_art")
        val DOWNLOAD_INCLUDE_METADATA = booleanPreferencesKey("download_include_metadata")
        val DOWNLOAD_INCLUDE_LYRICS = booleanPreferencesKey("download_include_lyrics")
        val R2R_DAC_JSON = stringPreferencesKey("r2r_dac_json")
        val XMB_COLOR_THEME = stringPreferencesKey("xmb_color_theme")
        val CUSTOM_ACCENT = longPreferencesKey("custom_accent_argb")
        val XMB_GRADIENT_VARIANT = stringPreferencesKey("xmb_gradient_variant")
        val APP_UI_SHELL = stringPreferencesKey("app_ui_shell")
        val LIBRARY_SORT_BY = stringPreferencesKey("library_sort_by")
        val CANVAS_ON_NOW_PLAYING_POSTER = booleanPreferencesKey("canvas_on_now_playing_poster")
        val CANVAS_ON_HOME_HERO = booleanPreferencesKey("canvas_on_home_hero")
        val TRACK_ARTWORK_VIDEO_ENABLED = booleanPreferencesKey("track_artwork_video_enabled")
        // Additive key. The original on/off flag remains readable by older installations.
        val PREFER_MUSIC_VIDEO = booleanPreferencesKey("prefer_music_video")
        val ARTWORK_VIDEO_ON_MOBILE_DATA = booleanPreferencesKey("artwork_video_on_mobile_data")
        val ARTWORK_VIDEO_ON_METERED_WIFI = booleanPreferencesKey("artwork_video_on_metered_wifi")
        val PLAY_ALONGSIDE_OTHER_APPS = booleanPreferencesKey("play_alongside_other_apps")
        val SEEKBAR_FOLLOW_PLAYHEAD = booleanPreferencesKey("seekbar_follow_playhead")
        val STREAM_QUALITY_WIFI = stringPreferencesKey("stream_quality_wifi")
        val STREAM_QUALITY_CELLULAR = stringPreferencesKey("stream_quality_cellular")
        val DAZU_VISUALIZER_CONFIG_JSON = stringPreferencesKey("dazu_visualizer_config_json")
        val DAZHU_VISUALIZER_CONFIG_JSON = stringPreferencesKey("dazhu_visualizer_config_json")
        val GAPLESS_PLAYBACK_ENABLED = booleanPreferencesKey("gapless_playback_enabled")
        val REPLAY_GAIN_MODE = stringPreferencesKey("replay_gain_mode")
        val REPLAY_GAIN_PREAMP_DB = floatPreferencesKey("replay_gain_preamp_db")
        val REPLAY_GAIN_FALLBACK_DB = floatPreferencesKey("replay_gain_fallback_db")
        val REPLAY_GAIN_PREVENT_CLIPPING = booleanPreferencesKey("replay_gain_prevent_clipping")
        val SPOTIFY_UNOFFICIAL_ENABLED = booleanPreferencesKey("spotify_unofficial_enabled")
        val WEB_MODULES_ENABLED = booleanPreferencesKey("web_modules_enabled")
        val SUBSONIC_SERVERS_JSON = stringPreferencesKey("subsonic_servers_json")
        val JELLYFIN_SERVERS_JSON = stringPreferencesKey("jellyfin_servers_json")
        val NETWORK_SHARES_JSON = stringPreferencesKey("network_shares_json")
        val APPLE_MUSIC_PLAYER_CONFIG_JSON = stringPreferencesKey("apple_music_player_config_json")
        val PLAYER_ELEMENT_COLOR_STYLE = stringPreferencesKey("player_element_color_style")
        val PLAYER_BACKGROUND_STYLE = stringPreferencesKey("player_background_style")
        val PLAYER_BACKDROP_STYLE = stringPreferencesKey("player_backdrop_style")
        val MINI_LYRICS_STYLE = stringPreferencesKey("mini_lyrics_style")
        val SWAP_ROMANIZATION_AS_MAIN = booleanPreferencesKey("swap_romanization_as_main")
        val DISPLAY_REFRESH_RATE_TARGET = stringPreferencesKey("display_refresh_rate_target")
        val PLAYLIST_COVER_OVERRIDES_JSON = stringPreferencesKey("playlist_cover_overrides_json")
        val DETAIL_SORT_OPTION = stringPreferencesKey("detail_sort_option")
        val LIBRARY_SOURCE_FILTER = stringPreferencesKey("library_source_filter")
        val ACTIVE_THEME_PACK_NAME = stringPreferencesKey("active_theme_pack_name")
        val PREVIOUS_THEME_SNAPSHOT_JSON = stringPreferencesKey("previous_theme_snapshot_json")
        val WIDDIT_DISPLAY_NAME = stringPreferencesKey("widdit_display_name")
        val DEEP_PERFORMANCE_MODE = booleanPreferencesKey("deep_performance_mode")
        val LOCKSCREEN_PLAYER = booleanPreferencesKey("lockscreen_player")
        val FINISH = stringPreferencesKey("surface_finish")
        val WOOD_SPECIES = stringPreferencesKey("wood_species")
        val WOOD_GRAIN = stringPreferencesKey("wood_grain")
        val WOOD_TINT = stringPreferencesKey("wood_tint")
        val LIQUID_GLASS_ENABLED = booleanPreferencesKey("liquid_glass_enabled")
        val COVER_COLOURS_ENABLED = booleanPreferencesKey("cover_colours_enabled")
        val GLASS_TRANSPARENCY = floatPreferencesKey("glass_transparency")
        val WAVE_STRENGTH = floatPreferencesKey("wave_strength")
        val WAVES_FOLLOW_MUSIC = booleanPreferencesKey("waves_follow_music")
        val CARD_TRANSPARENCY = floatPreferencesKey("card_transparency")
        val SEAMLESS_QUALITY_UPGRADE_ENABLED = booleanPreferencesKey("seamless_quality_upgrade_enabled")
        val DIRECT_SOURCE_STREAM_ENABLED = booleanPreferencesKey("direct_source_stream_enabled")
        val SMART_LYRIC_SYNC_ENABLED = booleanPreferencesKey("smart_lyric_sync_enabled")
        val SMART_LYRIC_ENABLED_MODELS_JSON = stringPreferencesKey("smart_lyric_enabled_models_json")
        val GITHUB_UPDATER_REPO_SLUG = stringPreferencesKey("github_updater_repo_slug")
        val UPDATER_NEVER_REMIND_VERSION = stringPreferencesKey("updater_never_remind_version")
        val UPDATER_SNOOZED_UNTIL_MS = longPreferencesKey("updater_snoozed_until_ms")
    }

    internal suspend fun backupPreferences(eq: Boolean) =
        Keys.snapshot(store.data.first(), eq)

    /** Undo a profile setting which previously used the built-in default. */
    internal suspend fun clearProfileSettings(names: Set<String>) {
        store.edit { prefs ->
            val keys = prefs.asMap().keys.filter { it.name in names && isPortableSetting(it.name) }
            for (key in keys) prefs.remove(key)
        }
    }

    internal suspend fun restorePreferences(values: Map<String, BackupPreference>, eq: Boolean): Boolean {
        var restored = false
        val saved = store.edit { prefs ->
            restored = Keys.restore(prefs, values, eq)
            // An old backup with video on meant clips, even over a newer full-video preference.
            if (!eq && Keys.TRACK_ARTWORK_VIDEO_ENABLED.name in values && Keys.PREFER_MUSIC_VIDEO.name !in values) {
                prefs.remove(Keys.PREFER_MUSIC_VIDEO)
            }
        }
        if (!eq && Keys.STARTUP_PAGE_MODE.name in values) {
            check(bootPrefs.edit().putString(Keys.STARTUP_PAGE_MODE.name, saved[Keys.STARTUP_PAGE_MODE]).commit())
        }
        return restored
    }

    private val serverSecrets = ServerSecrets(context)

    /** Only the old file is excluded from Android backup. Never copy plain sign-ins into its successor. */
    internal class LegacySettings(
        context: Context,
        private val secrets: ServerSecrets = ServerSecrets(context),
    ) : DataMigration<Preferences> {
        private val legacy = context.preferencesDataStoreFile("dazzit_settings")
        private var retry = false

        override suspend fun shouldMigrate(currentData: Preferences) = legacy.isFile

        override suspend fun migrate(currentData: Preferences): Preferences {
            val old = try {
                legacy.source().buffer().use { PreferencesSerializer.readFrom(it) }
            } catch (_: androidx.datastore.core.CorruptionException) {
                return currentData
            }
            val prefs = (if (currentData.asMap().isEmpty()) old else currentData).toMutablePreferences()
            retry = false
            for (key in listOf(Keys.SUBSONIC_SERVERS_JSON, Keys.JELLYFIN_SERVERS_JSON, Keys.NETWORK_SHARES_JSON)) {
                if (key in currentData) continue
                val saved = old[key] ?: continue
                if (!ServerSecrets.mustMove(saved)) {
                    prefs[key] = saved
                    continue
                }
                try {
                    prefs[key] = secrets.put(key.name, saved)
                } catch (_: Exception) {
                    // Keep other settings usable and retry this key on the next launch.
                    prefs.remove(key)
                    retry = true
                }
            }
            return prefs.toPreferences()
        }

        override suspend fun cleanUp() {
            if (!retry) legacy.delete()
        }
    }

    private suspend fun saveServers(key: Preferences.Key<String>, json: String) {
        store.edit { prefs -> prefs[key] = serverSecrets.put(key.name, json) }
    }

    val settingsFlow: Flow<UserSettings> = flow {
        val cache = SettingsDecodeCache()
        val preferences = store.data.catch { emit(emptyPreferences()) }
        val startup = startupStore.data.catch { emit(emptyPreferences()) }
        preferences.combine(startup) { prefs, device ->
            readSettings(prefs, cache, device)
        }.collect { emit(it) }
    }.flowOn(Dispatchers.Default)

    private fun readSettings(prefs: Preferences, cache: SettingsDecodeCache, device: Preferences): UserSettings {
        val libraryTheme = LibraryTheme.fromStoredName(prefs[Keys.LIBRARY_THEME])
        val defaultLibraryStyle = DefaultLibraryStyle.fromStoredName(prefs[Keys.DEFAULT_LIBRARY_STYLE], prefs[Keys.LIBRARY_THEME])
        val seekbarName = prefs[Keys.SEEKBAR_STYLE] ?: SeekbarStyle.CENTERED_WAVE.name
        val seekbarStyle = SeekbarStyle.entries.firstOrNull { it.name == seekbarName }
            ?: SeekbarStyle.CENTERED_WAVE
        val swipeUpName = prefs[Keys.PLAY_SWIPE_UP] ?: PlaySwipeAction.UNASSIGNED.name
        val playSwipeUpAction = PlaySwipeAction.entries.firstOrNull { it.name == swipeUpName }
            ?: PlaySwipeAction.UNASSIGNED
        val swipeDownName = prefs[Keys.PLAY_SWIPE_DOWN] ?: PlaySwipeAction.UNASSIGNED.name
        val playSwipeDownAction = PlaySwipeAction.entries.firstOrNull { it.name == swipeDownName }
            ?: PlaySwipeAction.UNASSIGNED
        val modeLeftName = prefs[Keys.MODE_SWIPE_LEFT] ?: ModeSwipeAction.UNASSIGNED.name
        val modeSwipeLeftAction = ModeSwipeAction.entries.firstOrNull { it.name == modeLeftName }
            ?: ModeSwipeAction.UNASSIGNED
        val modeRightName = prefs[Keys.MODE_SWIPE_RIGHT] ?: ModeSwipeAction.UNASSIGNED.name
        val modeSwipeRightAction = ModeSwipeAction.entries.firstOrNull { it.name == modeRightName }
            ?: ModeSwipeAction.UNASSIGNED
        val queueSwipeUpAction = QueueSwipeAction.entries.firstOrNull { it.name == prefs[Keys.QUEUE_SWIPE_UP] }
            ?: QueueSwipeAction.UNASSIGNED
        val queueSwipeDownAction = QueueSwipeAction.entries.firstOrNull { it.name == prefs[Keys.QUEUE_SWIPE_DOWN] }
            ?: QueueSwipeAction.UNASSIGNED
        val queueSwipeLeftAction = QueueSwipeAction.entries.firstOrNull { it.name == prefs[Keys.QUEUE_SWIPE_LEFT] }
            ?: QueueSwipeAction.UNASSIGNED
        val queueSwipeRightAction = QueueSwipeAction.entries.firstOrNull { it.name == prefs[Keys.QUEUE_SWIPE_RIGHT] }
            ?: QueueSwipeAction.UNASSIGNED
        val shuffleTapAction = TransportTapAction.entries.firstOrNull { it.name == prefs[Keys.SHUFFLE_TAP_ACTION] }
            ?: TransportTapAction.DEFAULT
        val queueTapAction = TransportTapAction.entries.firstOrNull { it.name == prefs[Keys.QUEUE_TAP_ACTION] }
            ?: TransportTapAction.DEFAULT
        val ditherJson = prefs[Keys.DITHER_SETTINGS_JSON]
        val legacyMode = DitherMode.fromStoredName(prefs[Keys.DITHER_MODE])
        val dither = when {
            !ditherJson.isNullOrBlank() -> cache.decode(prefs, Keys.DITHER_SETTINGS_JSON) { DitherSettings() }
            prefs[Keys.DITHER_MODE] != null -> DitherSettings.fromLegacyMode(legacyMode)
            else -> DitherSettings()
        }
        return UserSettings(
            libraryTheme = libraryTheme,
            defaultLibraryStyle = defaultLibraryStyle,
            seekbarStyle = seekbarStyle,
            playSwipeUpAction = playSwipeUpAction,
            playSwipeDownAction = playSwipeDownAction,
            modeSwipeLeftAction = modeSwipeLeftAction,
            modeSwipeRightAction = modeSwipeRightAction,
            queueSwipeUpAction = queueSwipeUpAction,
            queueSwipeDownAction = queueSwipeDownAction,
            queueSwipeLeftAction = queueSwipeLeftAction,
            queueSwipeRightAction = queueSwipeRightAction,
            shuffleTapAction = shuffleTapAction,
            queueTapAction = queueTapAction,
            controlsFadeSeconds = (prefs[Keys.CONTROLS_FADE_SECONDS] ?: 5).coerceAtLeast(0),
            fadeSeekbar = prefs[Keys.FADE_SEEKBAR] ?: true,
            fadeBottomButtons = prefs[Keys.FADE_BOTTOM_BUTTONS] ?: true,
            fadeTopButtons = prefs[Keys.FADE_TOP_BUTTONS] ?: true,
            fadeActionDock = prefs[Keys.FADE_ACTION_DOCK] ?: true,
            textFadeSeconds = (prefs[Keys.TEXT_FADE_SECONDS] ?: 5).coerceAtLeast(0),
            hudFadeSeconds = (prefs[Keys.HUD_FADE_SECONDS] ?: 2).coerceAtLeast(0),
            fadeGhostOpacity = prefs[Keys.FADE_GHOST_OPACITY] ?: false,
            hintHighlights = prefs[Keys.HINT_HIGHLIGHTS] ?: true,
            showRemainingTime = prefs[Keys.SHOW_REMAINING_TIME] ?: false,
            showPlaybackNotes = prefs[Keys.SHOW_PLAYBACK_NOTES] ?: false,
            showArtworkWaveOverlay = prefs[Keys.SHOW_ARTWORK_WAVE_OVERLAY] ?: true,
            playerNavButtonTarget = PlayerNavButtonTarget.fromStoredName(prefs[Keys.PLAYER_NAV_BUTTON_TARGET]),
            startupPageMode = StartupPageMode.fromStoredName(prefs[Keys.STARTUP_PAGE_MODE]),
            startPlace = cache.startPlace(prefs[Keys.START_PLACE]),
            lastNavTab = prefs[Keys.LAST_NAV_TAB] ?: "HOME",
            lastSettingsCategory = SettingsCategory.fromStoredName(prefs[Keys.LAST_SETTINGS_CATEGORY]),
            animationsEnabled = prefs[Keys.ANIMATIONS_ENABLED] ?: true,
            animationSpeed = (prefs[Keys.ANIMATION_SPEED] ?: 1.0f).coerceIn(0.4f, 2.0f),
            hideStatusBar = prefs[Keys.HIDE_STATUS_BAR] ?: false,
            libraryScrollMode = LibraryScrollMode.fromStoredName(prefs[Keys.LIBRARY_SCROLL_MODE]),
            autoPlayOnLibrarySelect = prefs[Keys.AUTO_PLAY_ON_LIBRARY_SELECT] ?: false,
            firstTapInstaPlay = prefs[Keys.FIRST_TAP_INSTA_PLAY] ?: false,
            playerUiStyle = PlayerUiStyle.fromStoredName(prefs[Keys.PLAYER_UI_STYLE]),
            performanceTelemetryEnabled = prefs[Keys.PERFORMANCE_TELEMETRY_ENABLED] ?: false,
            rescanIntervalValue = (prefs[Keys.RESCAN_INTERVAL_VALUE] ?: 1).coerceIn(0, 365),
            rescanIntervalUnit = RescanIntervalUnit.fromStoredName(prefs[Keys.RESCAN_INTERVAL_UNIT]),
            smartTransitions = prefs[Keys.SMART_TRANSITIONS] ?: true,
            smartDjVoice = prefs[Keys.SMART_DJ_VOICE] ?: true,
            mergeListeningStats = prefs[Keys.MERGE_LISTENING_STATS] ?: true,
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            arcConfig = cache.decode(prefs, Keys.ARC_CONFIG_JSON) { ArcLibraryConfig() }.clamped(),
            cardDeckConfig = cache.decode(prefs, Keys.CARD_DECK_CONFIG_JSON) { CardDeckConfig() }.clamped(),
            clusterConfig = cache.decode(prefs, Keys.CLUSTER_CONFIG_JSON) { ClusterConfig() }.clamped(),
            doorFlipConfig = cache.decode(prefs, Keys.DOOR_FLIP_CONFIG_JSON) { DoorFlipConfig() }.clamped(),
            wall3DConfig = cache.decode(prefs, Keys.WALL_3D_CONFIG_JSON) { Wall3DConfig() }.clamped(),
            coverFlowConfig = cache.decode(prefs, Keys.COVER_FLOW_CONFIG_JSON) { CoverFlowConfig() }.clamped(),
            defaultPlayerConfig = cache.decode(prefs, Keys.DEFAULT_PLAYER_CONFIG_JSON) { DefaultPlayerConfig() }.clamped(),
            coverFlowPlayerConfig = cache.decode(prefs, Keys.COVERFLOW_PLAYER_CONFIG_JSON) { CoverFlowPlayerConfig() }.clamped(),
            cassettePlayerConfig = cache.decode(prefs, Keys.CASSETTE_PLAYER_CONFIG_JSON) { CassettePlayerConfig() }.clamped(),
            vinylPlayerConfig = cache.decode(prefs, Keys.VINYL_PLAYER_CONFIG_JSON) { VinylPlayerConfig() }
                .clamped()
                .let { cfg ->
                    if (prefs[Keys.PLAYER_UI_STYLE] == "VINYL_EDGE") {
                        cfg.copy(deckVariation = VinylDeckVariation.EDGE_ZOOMED)
                    } else {
                        cfg
                    }
                },
            cdPlayerConfig = cache.decode(prefs, Keys.CD_PLAYER_CONFIG_JSON) { CdPlayerConfig() }.clamped().let {
                if (prefs[Keys.PLAYER_UI_STYLE] == PlayerUiStyle.CD_TRAY.name) it.copy(tray = true) else it
            },
            cdTrayPlayerConfig = cache.decode(prefs, Keys.CD_TRAY_PLAYER_CONFIG_JSON) { CdTrayPlayerConfig() }.clamped(),
            dazuVisualizerConfig = cache.decode(prefs, Keys.DAZU_VISUALIZER_CONFIG_JSON) { DazuVisualizerConfig() }.clamped(),
            dazhuVisualizerConfig = cache.decode(prefs, Keys.DAZHU_VISUALIZER_CONFIG_JSON) { DazhuVisualizerConfig() }.clamped(),
            miniplayerTransitionStyle = MiniplayerTransitionStyle.fromStoredName(prefs[Keys.MINIPLAYER_TRANSITION_STYLE]),
            miniplayerManualToggleEnabled = prefs[Keys.MINIPLAYER_MANUAL_TOGGLE_ENABLED] ?: false,
            uiSoundsEnabled = prefs[Keys.LIBRARY_UI_SOUNDS_ENABLED] ?: prefs[Keys.UI_SOUNDS_ENABLED] ?: false,
            interfaceSoundsEnabled = prefs[Keys.INTERFACE_SOUNDS_ENABLED] ?: false,
            libraryUiSoundsEnabled = prefs[Keys.LIBRARY_UI_SOUNDS_ENABLED] ?: prefs[Keys.UI_SOUNDS_ENABLED] ?: false,
            libraryUiSoundChannel = UiSoundOutputChannel.fromLibraryStoredName(prefs[Keys.LIBRARY_UI_SOUND_CHANNEL]),
            playerUiSoundsEnabled = prefs[Keys.PLAYER_UI_SOUNDS_ENABLED] ?: true,
            playerUiSoundChannel = UiSoundOutputChannel.fromStoredName(prefs[Keys.PLAYER_UI_SOUND_CHANNEL]),
            uiSoundPreset = UiSoundPreset.fromStoredName(prefs[Keys.UI_SOUND_PRESET]),
            uiSoundVolume = (prefs[Keys.UI_SOUND_VOLUME] ?: 0.65f).coerceIn(0.05f, 1.0f),
            muteUiSoundsWhilePlaying = prefs[Keys.MUTE_UI_SOUNDS_WHILE_PLAYING] ?: false,
            customUiSoundName = prefs[Keys.CUSTOM_UI_SOUND_NAME],
            showBottomLyricsCaption = prefs[Keys.SHOW_BOTTOM_LYRICS_CAPTION] ?: true,
            lyricsCanvasBackdrop = prefs[Keys.LYRICS_CANVAS_BACKDROP] ?: true,
            onlineLyricsEnabled = prefs[Keys.ONLINE_LYRICS_ENABLED] ?: true,
            translateLyrics = prefs[Keys.TRANSLATE_LYRICS] ?: false,
            lyricLanguage = prefs[Keys.LYRIC_LANGUAGE] ?: "en",
            autoRomanizeLyrics = prefs[Keys.AUTO_ROMANIZE_LYRICS] ?: true,
            lyricsAnimationStyle = LyricsAnimationStyle.fromStoredName(prefs[Keys.LYRICS_ANIMATION_STYLE]),
            lyricsWindowStyle = LyricsWindowStyle.fromStoredName(prefs[Keys.LYRICS_WINDOW_STYLE]),
            lyricsBehavior = run {
                val rawJson = prefs[Keys.LYRICS_BEHAVIOR_JSON]
                val decoded = cache.decode(prefs, Keys.LYRICS_BEHAVIOR_JSON) { LyricsBehaviorConfig() }
                if (rawJson?.contains("SINGLE_LINE_FOCUS") == true) {
                    decoded.copy(mode = LyricsBehaviorMode.LINE_SCROLL, singleLineOnly = true)
                } else {
                    decoded
                }
            },
            lyricsOffsetMs = (prefs[Keys.LYRICS_OFFSET_MS] ?: 0).coerceIn(-5_000, 5_000),
            lyricsFontScale = (prefs[Keys.LYRICS_FONT_SCALE] ?: 1.0f).coerceIn(0.80f, 1.50f),
            lyricsCenterAligned = prefs[Keys.LYRICS_CENTER_ALIGNED] ?: true,
            customLrcUris = cache.decode(prefs, Keys.CUSTOM_LRC_URIS_JSON) { emptyMap<String, String>() },
            stemAnyTime = prefs[Keys.STEM_ANY_TIME] ?: false,
            autoSwitchEqByDevice = prefs[Keys.AUTO_SWITCH_EQ_BY_DEVICE] ?: false,
            deviceEqBindings = cache.decode(prefs, Keys.DEVICE_EQ_BINDINGS_JSON) { emptyMap<String, DeviceEqBinding>() },
            tierABitPerfectEnabled = prefs[Keys.TIER_A_BIT_PERFECT_ENABLED] ?: true,
            tierBUsbExclusiveEnabled = prefs[Keys.TIER_B_USB_EXCLUSIVE_ENABLED] ?: false,
            usbPolicy = UsbPolicy(
                autoOpen = prefs[Keys.USB_AUTO_OPEN] ?: false,
                prompt = UsbPrompt.stored(prefs[Keys.USB_PROMPT], prefs[Keys.USB_ASK_OPEN]),
                release = UsbRelease.entries.find { it.name == prefs[Keys.USB_RELEASE] } ?: UsbRelease.PAUSE,
                delaySeconds = (prefs[Keys.USB_DELAY] ?: 0).coerceIn(0, 120),
            ),
            dsdOutputMode = DsdOutputMode.fromStoredName(prefs[Keys.DSD_OUTPUT_MODE]),
            graphicEqEnabled = prefs[Keys.GRAPHIC_EQ_ENABLED] ?: false,
            graphicEqBandsDb = cache.decode(prefs, Keys.GRAPHIC_EQ_BANDS_JSON) { DspToneAndGraphicState.DEFAULT_GRAPHIC_GAINS }
                .let { list ->
                    DspToneAndGraphicState.sanitize(list)
                },
            toneEnabled = prefs[Keys.TONE_ENABLED] ?: false,
            bassDb = (prefs[Keys.BASS_DB] ?: 0.0f).coerceIn(-12.0f, 12.0f),
            trebleDb = (prefs[Keys.TREBLE_DB] ?: 0.0f).coerceIn(-12.0f, 12.0f),
            channelBalance = (prefs[Keys.CHANNEL_BALANCE] ?: 0.0f).coerceIn(-1.0f, 1.0f),
            pureMode = prefs[Keys.PURE_MODE] ?: false,
            headphoneRooms = cache.decode(prefs, Keys.HEADPHONE_ROOMS) { HeadphoneRooms() }.clamped(),
            crossfeed = app.dazzit.player.core.dsp.CrossfeedLevel.fromStoredName(prefs[Keys.CROSSFEED]),
            impulseEnabled = prefs[Keys.IMPULSE_ENABLED] ?: false,
            impulseName = prefs[Keys.IMPULSE_NAME].orEmpty(),
            translationOnTop = prefs[Keys.TRANSLATION_ON_TOP] ?: false,
            downloadFolders = prefs[Keys.DOWNLOAD_FOLDERS] ?: false,
            preferCdQuality = prefs[Keys.PREFER_CD_QUALITY] ?: false,
            ditherSettings = dither,
            ditherMode = if (ditherJson.isNullOrBlank()) legacyMode else dither.toLegacyMode(),
            tuning432 = cache.decode(prefs, Keys.TUNING_432_JSON) { Tuning432Settings() }.clamped(),
            tubeAmp = cache.decode(prefs, Keys.TUBE_AMP_JSON) { TubeAmpSettings() }.clamped(),
            r2rDac = cache.decode(prefs, Keys.R2R_DAC_JSON) { app.dazzit.player.core.dsp.R2rDacSettings() }.clamped(),
            appThemeStyle = AppThemeStyle.fromStoredName(prefs[Keys.APP_THEME_STYLE]),
            xmbColorTheme = app.dazzit.player.ui.theme.XmbColorTheme.fromStoredName(prefs[Keys.XMB_COLOR_THEME]),
            customAccent = prefs[Keys.CUSTOM_ACCENT] ?: 0L,
            xmbGradientVariant = app.dazzit.player.ui.theme.XmbGradientVariant.fromStoredName(prefs[Keys.XMB_GRADIENT_VARIANT]),
            appUiShell = app.dazzit.player.ui.components.AppUiShell.fromStoredName(prefs[Keys.APP_UI_SHELL]),
            librarySortBy = LibrarySortBy.fromStoredName(prefs[Keys.LIBRARY_SORT_BY]),
            verificationChecklist = cache.decode(prefs, Keys.VERIFICATION_CHECKLIST_JSON) {
                emptyMap<String, String>()
            },
            homeFeedMode = HomeFeedMode.fromStoredName(prefs[Keys.HOME_FEED_MODE]),
            localRecentlyAddedLimit = (prefs[Keys.LOCAL_RECENTLY_ADDED_LIMIT] ?: 50).coerceIn(10, 500),
            streamingRecentlyAddedLimit = (prefs[Keys.STREAMING_RECENTLY_ADDED_LIMIT] ?: 50).coerceIn(10, 500),
            batteryBarIndicatorEnabled = prefs[Keys.BATTERY_BAR_INDICATOR_ENABLED] ?: true,
            likedTrackIds = cache.decode(prefs, Keys.LIKED_TRACK_IDS_JSON) { emptyList<String>() }.toSet(),
            onlineMetadataAndArtEnabled = prefs[Keys.ONLINE_METADATA_AND_ART_ENABLED] ?: true,
            lyricsSaveDestination = LyricsSaveDestination.fromStoredName(prefs[Keys.LYRICS_SAVE_DESTINATION]),
            lyricsProviders = cache.decode(prefs, Keys.LYRICS_PROVIDERS_JSON) { LyricsProvidersConfig() }.normalized(),
            addonSources = cache.decode(prefs, Keys.ADDON_SOURCES_JSON) { AddonSourcesConfig() }.normalized(),
            allowLocalHttpForModules = prefs[Keys.ALLOW_LOCAL_HTTP_FOR_MODULES] ?: false,
            scrobbleConfig = cache.decode(prefs, Keys.SCROBBLE_CONFIG_JSON) { ScrobbleConfig() }.clamped(),
            discordPresenceConfig = cache.decode(prefs, Keys.DISCORD_PRESENCE_CONFIG_JSON) { DiscordPresenceConfig() },
            spotifyCanvasEnabled = prefs[Keys.SPOTIFY_CANVAS_ENABLED] ?: true,
            spotifyCanvasMatchAllTracks = prefs[Keys.SPOTIFY_CANVAS_MATCH_ALL_TRACKS] ?: true,
            spotifyCanvasOpacity = (prefs[Keys.SPOTIFY_CANVAS_OPACITY] ?: 0.45f).coerceIn(0.10f, 0.90f),
            canvasOnNowPlayingPoster = prefs[Keys.CANVAS_ON_NOW_PLAYING_POSTER] ?: false,
            canvasOnHomeHero = prefs[Keys.CANVAS_ON_HOME_HERO] ?: false,
            trackArtworkVideoEnabled = prefs[Keys.TRACK_ARTWORK_VIDEO_ENABLED] ?: false,
            preferMusicVideo = prefs[Keys.PREFER_MUSIC_VIDEO] ?: false,
            artworkVideoOnMobileData = prefs[Keys.ARTWORK_VIDEO_ON_MOBILE_DATA] ?: false,
            artworkVideoOnMeteredWifi = prefs[Keys.ARTWORK_VIDEO_ON_METERED_WIFI] ?: false,
            playAlongsideOtherApps = prefs[Keys.PLAY_ALONGSIDE_OTHER_APPS] ?: false,
            seekbarFollowPlayhead = prefs[Keys.SEEKBAR_FOLLOW_PLAYHEAD] ?: true,
            streamQualityWifi = prefs[Keys.STREAM_QUALITY_WIFI]?.let { StreamQuality.fromStoredName(it) } ?: StreamQuality.HIGH,
            streamQualityCellular = prefs[Keys.STREAM_QUALITY_CELLULAR]?.let { StreamQuality.fromStoredName(it) } ?: StreamQuality.STANDARD,
            spotifyAutoSyncPlaylists = prefs[Keys.SPOTIFY_AUTO_SYNC_PLAYLISTS] ?: false,
            youtubeMusicAutoSyncPlaylists = prefs[Keys.YOUTUBE_MUSIC_AUTO_SYNC_PLAYLISTS] ?: false,
            showAudioCodecBadge = prefs[Keys.SHOW_AUDIO_CODEC_BADGE] ?: false,
            storageVisibilityMode = StorageVisibilityMode.fromStoredName(prefs[Keys.STORAGE_VISIBILITY_MODE]),
            customDownloadFolderUri = prefs[Keys.CUSTOM_DOWNLOAD_FOLDER_URI]?.takeIf { it.isNotBlank() },
            customCacheFolderUri = prefs[Keys.CUSTOM_CACHE_FOLDER_URI]?.takeIf { it.isNotBlank() },
            downloadIncludeArt = prefs[Keys.DOWNLOAD_INCLUDE_ART] ?: true,
            downloadIncludeMetadata = prefs[Keys.DOWNLOAD_INCLUDE_METADATA] ?: true,
            downloadIncludeLyrics = prefs[Keys.DOWNLOAD_INCLUDE_LYRICS] ?: true,
            playerDockActionIds = PlayerDockAction.normalizeDockIds(
                cache.decode(prefs, Keys.PLAYER_DOCK_ACTIONS_JSON) { PlayerDockAction.DEFAULT_IDS },
            ),
            playerDockButtonScale = (prefs[Keys.PLAYER_DOCK_BUTTON_SCALE] ?: 1.0f).coerceIn(0.75f, 1.40f),
            uiSizeMode = app.dazzit.player.ui.theme.UiSizeMode.fromStoredName(prefs[Keys.UI_SIZE_MODE]),
            startupVolumeEnabled = device[Keys.STARTUP_VOLUME_ENABLED] == true &&
                device[Keys.STARTUP_VOLUME_PERCENT]?.let { it in 0..100 } == true,
            startupVolumePercent = device[Keys.STARTUP_VOLUME_PERCENT]?.takeIf { it in 0..100 } ?: 10,
            queueAutoContinueEnabled = prefs[Keys.QUEUE_AUTO_CONTINUE_ENABLED] ?: true,
            recentSearches = cache.decode(prefs, Keys.RECENT_SEARCHES_JSON) { emptyList<String>() }.take(12),
            gaplessPlaybackEnabled = prefs[Keys.GAPLESS_PLAYBACK_ENABLED] ?: true,
            replayGainMode = prefs[Keys.REPLAY_GAIN_MODE] ?: "OFF",
            replayGainPreampDb = (prefs[Keys.REPLAY_GAIN_PREAMP_DB] ?: 0.0f).coerceIn(-12.0f, 12.0f),
            replayGainFallbackDb = (prefs[Keys.REPLAY_GAIN_FALLBACK_DB] ?: 0.0f).coerceIn(-12.0f, 12.0f),
            replayGainPreventClipping = prefs[Keys.REPLAY_GAIN_PREVENT_CLIPPING] ?: true,
            spotifyUnofficialEnabled = prefs[Keys.SPOTIFY_UNOFFICIAL_ENABLED] ?: false,
            webModulesEnabled = prefs[Keys.WEB_MODULES_ENABLED] ?: false,
            subsonicServersJson = serverSecrets.read(Keys.SUBSONIC_SERVERS_JSON.name, prefs[Keys.SUBSONIC_SERVERS_JSON]),
            jellyfinServersJson = serverSecrets.read(Keys.JELLYFIN_SERVERS_JSON.name, prefs[Keys.JELLYFIN_SERVERS_JSON]),
            networkSharesJson = serverSecrets.read(Keys.NETWORK_SHARES_JSON.name, prefs[Keys.NETWORK_SHARES_JSON]),
            appleMusicPlayerConfig = cache.decode(prefs, Keys.APPLE_MUSIC_PLAYER_CONFIG_JSON) { AppleMusicPlayerConfig() }.clamped(),
            playerElementColorStyle = PlayerElementColorStyle.fromStoredName(prefs[Keys.PLAYER_ELEMENT_COLOR_STYLE]),
            playerBackgroundStyle = PlayerBackgroundStyle.fromStoredName(prefs[Keys.PLAYER_BACKGROUND_STYLE]),
            playerBackdropStyle = PlayerBackdropStyle.fromStoredName(prefs[Keys.PLAYER_BACKDROP_STYLE]),
            miniLyricsStyle = MiniLyricsStyle.fromStoredName(prefs[Keys.MINI_LYRICS_STYLE]),
            swapRomanizationAsMain = prefs[Keys.SWAP_ROMANIZATION_AS_MAIN] ?: true,
            displayRefreshRateTarget = DisplayRefreshRateTarget.fromStoredName(prefs[Keys.DISPLAY_REFRESH_RATE_TARGET]),
            playlistCoverOverrides = cache.decode(prefs, Keys.PLAYLIST_COVER_OVERRIDES_JSON) { emptyMap<String, String>() },
            detailSortOption = DetailSortOption.fromStoredName(prefs[Keys.DETAIL_SORT_OPTION]),
            librarySourceFilter = LibrarySourceFilter.fromStoredName(prefs[Keys.LIBRARY_SOURCE_FILTER]),
            activeThemePackName = prefs[Keys.ACTIVE_THEME_PACK_NAME]?.takeIf { it.isNotBlank() },
            previousThemeSnapshotJson = prefs[Keys.PREVIOUS_THEME_SNAPSHOT_JSON]?.takeIf { it.isNotBlank() },
            widditDisplayName = prefs[Keys.WIDDIT_DISPLAY_NAME]?.trim()?.take(32).orEmpty(),
            deepPerformanceMode = prefs[Keys.DEEP_PERFORMANCE_MODE] ?: false,
            lockscreenPlayer = prefs[Keys.LOCKSCREEN_PLAYER] ?: false,
            surfaceFinish = SurfaceFinish.fromName(prefs[Keys.FINISH]),
            woodSpecies = WoodSpecies.fromName(prefs[Keys.WOOD_SPECIES]),
            woodGrain = WoodGrain.fromName(prefs[Keys.WOOD_GRAIN]),
            woodTint = WoodTint.fromName(prefs[Keys.WOOD_TINT]),
            liquidGlassEnabled = prefs[Keys.LIQUID_GLASS_ENABLED] ?: false,
            coverColoursEnabled = prefs[Keys.COVER_COLOURS_ENABLED] ?: true,
            glassTransparency = (prefs[Keys.GLASS_TRANSPARENCY] ?: 0.7f).coerceIn(0.2f, 1.0f),
            waveStrength = (prefs[Keys.WAVE_STRENGTH] ?: 1f).coerceIn(MIN_WAVE_STRENGTH, MAX_WAVE_STRENGTH),
            wavesFollowMusic = prefs[Keys.WAVES_FOLLOW_MUSIC]
                ?: !app.dazzit.player.core.LowEndChipsetProfile.detect(context).isWeakChipset,
            cardTransparency = (prefs[Keys.CARD_TRANSPARENCY] ?: app.dazzit.player.ui.hig.DEFAULT_CARD_TRANSPARENCY)
                .coerceIn(0f, app.dazzit.player.ui.hig.MAX_CARD_TRANSPARENCY),
            seamlessQualityUpgradeEnabled = prefs[Keys.SEAMLESS_QUALITY_UPGRADE_ENABLED] ?: false,
            directSourceStreamEnabled = prefs[Keys.DIRECT_SOURCE_STREAM_ENABLED] ?: false,
            smartLyricSyncEnabled = prefs[Keys.SMART_LYRIC_SYNC_ENABLED] ?: false,
            smartLyricEnabledModels = cache.decode(prefs, Keys.SMART_LYRIC_ENABLED_MODELS_JSON) { emptyList<String>() }.toSet(),
            githubUpdaterRepoSlug = prefs[Keys.GITHUB_UPDATER_REPO_SLUG]?.trim()?.takeIf { it.isNotBlank() } ?: "androidoreo8/Dazz-It-",
            updaterNeverRemindVersion = prefs[Keys.UPDATER_NEVER_REMIND_VERSION].orEmpty().trim(),
            updaterSnoozedUntilMs = prefs[Keys.UPDATER_SNOOZED_UNTIL_MS] ?: 0L,
        )
    }

    private suspend fun <T> save(key: Preferences.Key<T>, value: T) {
        store.edit { prefs -> if (prefs[key] != value) prefs[key] = value }
    }

    private val glassTransparency by lazy { SliderWrites<Float> { save(Keys.GLASS_TRANSPARENCY, it) } }
    private val waveStrength by lazy { SliderWrites<Float> { save(Keys.WAVE_STRENGTH, it) } }
    private val cardTransparency by lazy { SliderWrites<Float> { save(Keys.CARD_TRANSPARENCY, it) } }
    private val animationSpeed by lazy { SliderWrites<Float> { save(Keys.ANIMATION_SPEED, it) } }
    private val soundVolume by lazy { SliderWrites<Float> { save(Keys.UI_SOUND_VOLUME, it) } }
    private val lyricsScale by lazy { SliderWrites<Float> { save(Keys.LYRICS_FONT_SCALE, it) } }
    private val canvasOpacity by lazy { SliderWrites<Float> { save(Keys.SPOTIFY_CANVAS_OPACITY, it) } }
    private val lyricsOffset by lazy { SliderWrites<Int> { save(Keys.LYRICS_OFFSET_MS, it) } }
    private val dockScale by lazy { SliderWrites<Float> { save(Keys.PLAYER_DOCK_BUTTON_SCALE, it) } }

    suspend fun setLibraryTheme(theme: LibraryTheme) {
        store.edit { prefs ->
            val old = prefs[Keys.LIBRARY_THEME]
            // Keep the style of a library saved before Wheel moved into Default.
            if (old == DefaultLibraryStyle.WHEEL.name) prefs[Keys.DEFAULT_LIBRARY_STYLE] = old
            if (old != theme.name) prefs[Keys.LIBRARY_THEME] = theme.name
        }
    }

    suspend fun setDefaultLibraryStyle(style: DefaultLibraryStyle) {
        store.edit { prefs ->
            if (prefs[Keys.LIBRARY_THEME] == DefaultLibraryStyle.WHEEL.name) {
                prefs[Keys.LIBRARY_THEME] = LibraryTheme.DEFAULT.name
            }
            prefs[Keys.DEFAULT_LIBRARY_STYLE] = style.name
        }
    }

    suspend fun setSeekbarStyle(style: SeekbarStyle) {
        save(Keys.SEEKBAR_STYLE, style.name)
    }

    suspend fun setPlaySwipeUpAction(action: PlaySwipeAction) {
        save(Keys.PLAY_SWIPE_UP, action.name)
    }

    suspend fun setPlaySwipeDownAction(action: PlaySwipeAction) {
        save(Keys.PLAY_SWIPE_DOWN, action.name)
    }

    suspend fun setModeSwipeLeftAction(action: ModeSwipeAction) {
        save(Keys.MODE_SWIPE_LEFT, action.name)
    }

    suspend fun setModeSwipeRightAction(action: ModeSwipeAction) {
        save(Keys.MODE_SWIPE_RIGHT, action.name)
    }

    suspend fun setQueueSwipeUpAction(action: QueueSwipeAction) {
        save(Keys.QUEUE_SWIPE_UP, action.name)
    }

    suspend fun setQueueSwipeDownAction(action: QueueSwipeAction) {
        save(Keys.QUEUE_SWIPE_DOWN, action.name)
    }

    suspend fun setQueueSwipeLeftAction(action: QueueSwipeAction) {
        save(Keys.QUEUE_SWIPE_LEFT, action.name)
    }

    suspend fun setQueueSwipeRightAction(action: QueueSwipeAction) {
        save(Keys.QUEUE_SWIPE_RIGHT, action.name)
    }

    suspend fun setShuffleTapAction(action: TransportTapAction) {
        save(Keys.SHUFFLE_TAP_ACTION, action.name)
    }

    suspend fun setQueueTapAction(action: TransportTapAction) {
        save(Keys.QUEUE_TAP_ACTION, action.name)
    }

    suspend fun setWidditDisplayName(name: String) {
        val clean = name.trim().take(32)
        save(Keys.WIDDIT_DISPLAY_NAME, clean)
    }

    suspend fun setControlsFadeSeconds(seconds: Int) {
        save(Keys.CONTROLS_FADE_SECONDS, seconds.coerceAtLeast(0))
    }

    suspend fun setFadeSeekbar(enabled: Boolean) {
        save(Keys.FADE_SEEKBAR, enabled)
    }

    suspend fun setFadeBottomButtons(enabled: Boolean) {
        save(Keys.FADE_BOTTOM_BUTTONS, enabled)
    }

    suspend fun setFadeTopButtons(enabled: Boolean) {
        save(Keys.FADE_TOP_BUTTONS, enabled)
    }

    suspend fun setFadeActionDock(enabled: Boolean) {
        save(Keys.FADE_ACTION_DOCK, enabled)
    }

    suspend fun setTextFadeSeconds(seconds: Int) {
        save(Keys.TEXT_FADE_SECONDS, seconds.coerceAtLeast(0))
    }

    suspend fun setHudFadeSeconds(seconds: Int) {
        save(Keys.HUD_FADE_SECONDS, seconds.coerceAtLeast(0))
    }

    suspend fun setHintHighlights(enabled: Boolean) {
        save(Keys.HINT_HIGHLIGHTS, enabled)
    }

    suspend fun setFadeGhostOpacity(enabled: Boolean) {
        save(Keys.FADE_GHOST_OPACITY, enabled)
    }

    suspend fun setShowRemainingTime(enabled: Boolean) {
        save(Keys.SHOW_REMAINING_TIME, enabled)
    }

    suspend fun setShowPlaybackNotes(enabled: Boolean) {
        save(Keys.SHOW_PLAYBACK_NOTES, enabled)
    }

    suspend fun setShowArtworkWaveOverlay(enabled: Boolean) {
        save(Keys.SHOW_ARTWORK_WAVE_OVERLAY, enabled)
    }

    private val bootPrefs: SharedPreferences by lazy {
        context.getSharedPreferences("dazzit_boot_nav", Context.MODE_PRIVATE)
    }

    fun readInitialBootTabName(): String {
        val mode = StartupPageMode.fromStoredName(bootPrefs.getString("startup_page_mode", null))
        return when (mode) {
            StartupPageMode.LAST_OPENED -> bootPrefs.getString("last_nav_tab", "HOME") ?: "HOME"
            StartupPageMode.HOME -> "HOME"
            StartupPageMode.LIBRARY, StartupPageMode.LIBRARY_PLACE -> "LIBRARY"
            StartupPageMode.SETTINGS -> "SETTINGS"
        }
    }

    fun recordStartupPageModeSync(mode: StartupPageMode) {
        if (bootPrefs.getString("startup_page_mode", null) != mode.name) {
            bootPrefs.edit().putString("startup_page_mode", mode.name).apply()
        }
    }

    fun recordLastNavTabSync(tabName: String) {
        if (bootPrefs.getString("last_nav_tab", null) != tabName) {
            bootPrefs.edit().putString("last_nav_tab", tabName).apply()
        }
    }

    // Shared by successive player owners. A slow write cannot finish after its replacement.
    private object CheckpointWriter {
        val pending = Channel<() -> Unit>(Channel.CONFLATED)
        init {
            CoroutineScope(Dispatchers.IO).launch {
                for (write in pending) runCatching { write() }
                    .onFailure { android.util.Log.w("DazzIt", "Checkpoint save failed", it) }
            }
        }
    }

    fun savePlaybackCheckpoint(checkpoint: PersistedPlaybackCheckpoint?) {
        CheckpointWriter.pending.trySend { writePlaybackCheckpoint(checkpoint) }
    }

    private fun writePlaybackCheckpoint(checkpoint: PersistedPlaybackCheckpoint?) {
        val key = "last_playback_checkpoint_json"
        val encoded = checkpoint?.let { ConfigJson.encodeToString(it) }
        if (bootPrefs.getString(key, null) != encoded) bootPrefs.edit().putString(key, encoded).apply()
    }

    fun readPlaybackCheckpointSync(): PersistedPlaybackCheckpoint? {
        val raw = bootPrefs.getString("last_playback_checkpoint_json", null) ?: return null
        return runCatching { ConfigJson.decodeFromString<PersistedPlaybackCheckpoint>(raw) }.getOrNull()
    }

    suspend fun setPlayerNavButtonTarget(target: PlayerNavButtonTarget) {
        save(Keys.PLAYER_NAV_BUTTON_TARGET, target.name)
    }

    suspend fun setStartupPageMode(mode: StartupPageMode) {
        recordStartupPageModeSync(mode)
        save(Keys.STARTUP_PAGE_MODE, mode.name)
    }

    suspend fun setStartPlace(place: StartPlace) {
        recordStartupPageModeSync(StartupPageMode.LIBRARY_PLACE)
        store.edit { prefs ->
            prefs[Keys.STARTUP_PAGE_MODE] = StartupPageMode.LIBRARY_PLACE.name
            prefs[Keys.START_PLACE] = ConfigJson.encodeToString(place)
        }
    }

    suspend fun setLastNavTab(tabName: String) {
        recordLastNavTabSync(tabName)
        save(Keys.LAST_NAV_TAB, tabName)
    }

    suspend fun setLastSettingsCategory(category: SettingsCategory) {
        save(Keys.LAST_SETTINGS_CATEGORY, category.name)
    }

    suspend fun setAnimationsEnabled(enabled: Boolean) {
        save(Keys.ANIMATIONS_ENABLED, enabled)
    }

    suspend fun setAnimationSpeed(speed: Float) {
        animationSpeed.save(speed.coerceIn(0.4f, 2.0f))
    }

    suspend fun setHideStatusBar(hidden: Boolean) {
        save(Keys.HIDE_STATUS_BAR, hidden)
    }

    suspend fun setLibraryScrollMode(mode: LibraryScrollMode) {
        save(Keys.LIBRARY_SCROLL_MODE, mode.name)
    }

    suspend fun setAutoPlayOnLibrarySelect(enabled: Boolean) {
        save(Keys.AUTO_PLAY_ON_LIBRARY_SELECT, enabled)
    }

    suspend fun setFirstTapInstaPlay(enabled: Boolean) {
        save(Keys.FIRST_TAP_INSTA_PLAY, enabled)
    }

    suspend fun setPlayerUiStyle(style: PlayerUiStyle) {
        store.edit { prefs ->
            val next = style.selectableOrDefault()
            // Remember an older Tray selection even if the first action is to leave CD Player.
            val deck = when (next) {
                PlayerUiStyle.CD_TRAY, PlayerUiStyle.CD_PLAYER -> next
                else -> PlayerUiStyle.fromStoredName(prefs[Keys.PLAYER_UI_STYLE])
            }
            if (deck == PlayerUiStyle.CD_TRAY || deck == PlayerUiStyle.CD_PLAYER) {
                val config = decodeOrDefault(prefs[Keys.CD_PLAYER_CONFIG_JSON]) { CdPlayerConfig() }
                val tray = deck == PlayerUiStyle.CD_TRAY
                if (config.tray != tray) prefs[Keys.CD_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.copy(tray = tray))
            }
            prefs[Keys.PLAYER_UI_STYLE] = next.name
        }
    }

    suspend fun setMiniplayerTransitionStyle(style: MiniplayerTransitionStyle) {
        save(Keys.MINIPLAYER_TRANSITION_STYLE, style.name)
    }

    suspend fun setMiniplayerManualToggleEnabled(enabled: Boolean) {
        save(Keys.MINIPLAYER_MANUAL_TOGGLE_ENABLED, enabled)
    }

    suspend fun setPerformanceTelemetryEnabled(enabled: Boolean) {
        save(Keys.PERFORMANCE_TELEMETRY_ENABLED, enabled)
    }

    suspend fun setRescanInterval(value: Int, unit: RescanIntervalUnit) {
        store.edit { prefs ->
            prefs[Keys.RESCAN_INTERVAL_VALUE] = value.coerceIn(0, 365)
            prefs[Keys.RESCAN_INTERVAL_UNIT] = unit.name
        }
    }

    suspend fun setSmartTransitions(enabled: Boolean) {
        save(Keys.SMART_TRANSITIONS, enabled)
    }

    suspend fun setSmartDjVoice(enabled: Boolean) {
        save(Keys.SMART_DJ_VOICE, enabled)
    }

    suspend fun setMergeListeningStats(enabled: Boolean) {
        save(Keys.MERGE_LISTENING_STATS, enabled)
    }

    suspend fun setDarkTheme(dark: Boolean) {
        save(Keys.DARK_THEME, dark)
    }

    suspend fun setArcConfig(config: ArcLibraryConfig) {
        store.edit { prefs ->
            prefs[Keys.ARC_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCardDeckConfig(config: CardDeckConfig) {
        store.edit { prefs ->
            prefs[Keys.CARD_DECK_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setClusterConfig(config: ClusterConfig) {
        store.edit { prefs ->
            prefs[Keys.CLUSTER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setDoorFlipConfig(config: DoorFlipConfig) {
        store.edit { prefs ->
            prefs[Keys.DOOR_FLIP_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setWall3DConfig(config: Wall3DConfig) {
        store.edit { prefs ->
            prefs[Keys.WALL_3D_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCoverFlowConfig(config: CoverFlowConfig) {
        store.edit { prefs ->
            prefs[Keys.COVER_FLOW_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun resetArcConfig() = setArcConfig(ArcLibraryConfig())
    suspend fun resetCardDeckConfig() = setCardDeckConfig(CardDeckConfig())
    suspend fun resetClusterConfig() = setClusterConfig(ClusterConfig())
    suspend fun resetDoorFlipConfig() = setDoorFlipConfig(DoorFlipConfig())
    suspend fun resetWall3DConfig() = setWall3DConfig(Wall3DConfig())
    suspend fun resetCoverFlowConfig() = setCoverFlowConfig(CoverFlowConfig())

    suspend fun setDefaultPlayerConfig(config: DefaultPlayerConfig) {
        store.edit { prefs ->
            prefs[Keys.DEFAULT_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCoverFlowPlayerConfig(config: CoverFlowPlayerConfig) {
        store.edit { prefs ->
            prefs[Keys.COVERFLOW_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCassettePlayerConfig(config: CassettePlayerConfig) {
        store.edit { prefs ->
            prefs[Keys.CASSETTE_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setVinylPlayerConfig(config: VinylPlayerConfig) {
        store.edit { prefs ->
            prefs[Keys.VINYL_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCdPlayerConfig(config: CdPlayerConfig) {
        store.edit { prefs ->
            prefs[Keys.CD_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCdTrayPlayerConfig(config: CdTrayPlayerConfig) {
        store.edit { prefs ->
            prefs[Keys.CD_TRAY_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun resetDefaultPlayerConfig() = setDefaultPlayerConfig(DefaultPlayerConfig())
    suspend fun resetCoverFlowPlayerConfig() = setCoverFlowPlayerConfig(CoverFlowPlayerConfig())
    suspend fun resetCassettePlayerConfig() = setCassettePlayerConfig(CassettePlayerConfig())
    suspend fun resetVinylPlayerConfig() = setVinylPlayerConfig(VinylPlayerConfig())
    suspend fun resetCdPlayerConfig() = setCdPlayerConfig(CdPlayerConfig())
    suspend fun resetCdTrayPlayerConfig() = setCdTrayPlayerConfig(CdTrayPlayerConfig())

    suspend fun setUiSoundsEnabled(enabled: Boolean) {
        setLibraryUiSoundsEnabled(enabled)
    }

    suspend fun setInterfaceSoundsEnabled(enabled: Boolean) {
        save(Keys.INTERFACE_SOUNDS_ENABLED, enabled)
    }

    suspend fun setLibraryUiSoundsEnabled(enabled: Boolean) {
        store.edit { prefs ->
            prefs[Keys.LIBRARY_UI_SOUNDS_ENABLED] = enabled
            prefs[Keys.UI_SOUNDS_ENABLED] = enabled
        }
    }

    suspend fun setLibraryUiSoundChannel(channel: UiSoundOutputChannel) {
        save(Keys.LIBRARY_UI_SOUND_CHANNEL, channel.name)
    }

    suspend fun setPlayerUiSoundsEnabled(enabled: Boolean) {
        save(Keys.PLAYER_UI_SOUNDS_ENABLED, enabled)
    }

    suspend fun setPlayerUiSoundChannel(channel: UiSoundOutputChannel) {
        save(Keys.PLAYER_UI_SOUND_CHANNEL, channel.name)
    }

    suspend fun setUiSoundPreset(preset: UiSoundPreset) {
        save(Keys.UI_SOUND_PRESET, preset.name)
    }

    suspend fun setUiSoundVolume(volume: Float) {
        soundVolume.save(volume.coerceIn(0.05f, 1.0f))
    }

    suspend fun setMuteUiSoundsWhilePlaying(muted: Boolean) {
        save(Keys.MUTE_UI_SOUNDS_WHILE_PLAYING, muted)
    }

    suspend fun setCustomUiSoundName(name: String?) {
        store.edit { prefs ->
            if (name.isNullOrBlank()) prefs.remove(Keys.CUSTOM_UI_SOUND_NAME)
            else prefs[Keys.CUSTOM_UI_SOUND_NAME] = name
        }
    }

    suspend fun setShowBottomLyricsCaption(enabled: Boolean) {
        save(Keys.SHOW_BOTTOM_LYRICS_CAPTION, enabled)
    }

    suspend fun setLyricsCanvasBackdrop(enabled: Boolean) {
        save(Keys.LYRICS_CANVAS_BACKDROP, enabled)
    }

    suspend fun setOnlineLyricsEnabled(enabled: Boolean) {
        save(Keys.ONLINE_LYRICS_ENABLED, enabled)
    }

    suspend fun setLyricTranslation(enabled: Boolean, language: String) {
        store.edit {
            it[Keys.TRANSLATE_LYRICS] = enabled
            it[Keys.LYRIC_LANGUAGE] = language
        }
    }

    suspend fun setAutoRomanizeLyrics(enabled: Boolean) {
        save(Keys.AUTO_ROMANIZE_LYRICS, enabled)
    }

    suspend fun setLyricsAnimationStyle(style: LyricsAnimationStyle) {
        save(Keys.LYRICS_ANIMATION_STYLE, style.name)
    }

    suspend fun setLyricsFontScale(scale: Float) {
        lyricsScale.save(scale.coerceIn(0.80f, 1.50f))
    }

    suspend fun setLyricsCenterAligned(centered: Boolean) {
        save(Keys.LYRICS_CENTER_ALIGNED, centered)
    }

    suspend fun saveCustomLrcUri(trackId: String, uriString: String) {
        store.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.CUSTOM_LRC_URIS_JSON]) { emptyMap<String, String>() }.toMutableMap()
            if (current[trackId] == uriString) return@edit
            current[trackId] = uriString
            prefs[Keys.CUSTOM_LRC_URIS_JSON] = ConfigJson.encodeToString(current)
        }
    }

    suspend fun setStemAnyTime(enabled: Boolean) {
        save(Keys.STEM_ANY_TIME, enabled)
    }

    suspend fun setAutoSwitchEqByDevice(enabled: Boolean) {
        save(Keys.AUTO_SWITCH_EQ_BY_DEVICE, enabled)
    }

    suspend fun saveDeviceEqBinding(deviceTypeKey: String, binding: DeviceEqBinding) {
        store.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.DEVICE_EQ_BINDINGS_JSON]) { emptyMap<String, DeviceEqBinding>() }.toMutableMap()
            if (current[deviceTypeKey] == binding) return@edit
            current[deviceTypeKey] = binding
            prefs[Keys.DEVICE_EQ_BINDINGS_JSON] = ConfigJson.encodeToString(current)
        }
    }

    suspend fun removeDeviceEqBinding(deviceTypeKey: String) {
        store.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.DEVICE_EQ_BINDINGS_JSON]) { emptyMap<String, DeviceEqBinding>() }.toMutableMap()
            if (current.remove(deviceTypeKey) == null) return@edit
            prefs[Keys.DEVICE_EQ_BINDINGS_JSON] = ConfigJson.encodeToString(current)
        }
    }

    suspend fun setTierABitPerfectEnabled(enabled: Boolean) {
        save(Keys.TIER_A_BIT_PERFECT_ENABLED, enabled)
    }

    suspend fun setTierBUsbExclusiveEnabled(enabled: Boolean) {
        save(Keys.TIER_B_USB_EXCLUSIVE_ENABLED, enabled)
    }

    suspend fun setUsbPolicy(policy: UsbPolicy) {
        store.edit {
            it[Keys.USB_AUTO_OPEN] = policy.autoOpen
            it[Keys.USB_PROMPT] = policy.prompt.name
            it[Keys.USB_RELEASE] = policy.release.name
            it[Keys.USB_DELAY] = policy.delaySeconds
        }
    }

    suspend fun setDsdOutputMode(mode: DsdOutputMode) {
        save(Keys.DSD_OUTPUT_MODE, mode.name)
    }

    /** Keep the gain stages together so observers never see half of a sound preset. */
    internal suspend fun savePresetSound(s: UserSettings, saveRooms: Boolean = false) {
        store.edit { prefs ->
            prefs[Keys.GRAPHIC_EQ_ENABLED] = s.graphicEqEnabled
            prefs[Keys.GRAPHIC_EQ_BANDS_JSON] = ConfigJson.encodeToString(s.graphicEqBandsDb)
            prefs[Keys.TONE_ENABLED] = s.toneEnabled
            prefs[Keys.BASS_DB] = s.bassDb
            prefs[Keys.TREBLE_DB] = s.trebleDb
            prefs[Keys.CROSSFEED] = s.crossfeed.name
            prefs[Keys.PURE_MODE] = s.pureMode
            prefs[Keys.TUNING_432_JSON] = ConfigJson.encodeToString(s.tuning432)
            prefs[Keys.TUBE_AMP_JSON] = ConfigJson.encodeToString(s.tubeAmp)
            prefs[Keys.R2R_DAC_JSON] = ConfigJson.encodeToString(s.r2rDac)
            if (saveRooms) prefs[Keys.HEADPHONE_ROOMS] = ConfigJson.encodeToString(s.headphoneRooms)
        }
    }

    suspend fun setGraphicEqEnabled(enabled: Boolean) {
        save(Keys.GRAPHIC_EQ_ENABLED, enabled)
    }

    suspend fun setGraphicEqBandsDb(bandsDb: List<Float>) {
        val clamped = DspToneAndGraphicState.sanitize(bandsDb)
        store.edit { prefs ->
            prefs[Keys.GRAPHIC_EQ_BANDS_JSON] = ConfigJson.encodeToString(clamped)
        }
    }

    suspend fun setToneEnabled(enabled: Boolean) {
        save(Keys.TONE_ENABLED, enabled)
    }

    suspend fun setBassDb(bassDb: Float) {
        save(Keys.BASS_DB, bassDb.coerceIn(-12.0f, 12.0f))
    }

    suspend fun setTrebleDb(trebleDb: Float) {
        save(Keys.TREBLE_DB, trebleDb.coerceIn(-12.0f, 12.0f))
    }

    suspend fun setChannelBalance(balance: Float) {
        save(Keys.CHANNEL_BALANCE, balance.coerceIn(-1.0f, 1.0f))
    }

    suspend fun setPureMode(enabled: Boolean) {
        save(Keys.PURE_MODE, enabled)
    }

    suspend fun setHeadphoneRooms(rooms: HeadphoneRooms) {
        save(Keys.HEADPHONE_ROOMS, ConfigJson.encodeToString(rooms))
    }

    suspend fun setCrossfeed(level: app.dazzit.player.core.dsp.CrossfeedLevel) {
        save(Keys.CROSSFEED, level.name)
    }

    suspend fun setImpulse(enabled: Boolean, name: String) {
        store.edit { prefs ->
            prefs[Keys.IMPULSE_ENABLED] = enabled
            prefs[Keys.IMPULSE_NAME] = name
        }
    }

    suspend fun setTranslationOnTop(enabled: Boolean) {
        save(Keys.TRANSLATION_ON_TOP, enabled)
    }

    suspend fun setDownloadFolders(enabled: Boolean) {
        save(Keys.DOWNLOAD_FOLDERS, enabled)
    }

    suspend fun setPreferCdQuality(enabled: Boolean) {
        save(Keys.PREFER_CD_QUALITY, enabled)
    }

    suspend fun setDitherMode(mode: DitherMode) {
        save(Keys.DITHER_MODE, mode.name)
    }

    suspend fun setVerificationCheckResult(itemId: String, result: CheckResult) {
        store.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.VERIFICATION_CHECKLIST_JSON]) {
                emptyMap<String, String>()
            }.toMutableMap()
            if (result == CheckResult.PENDING) {
                current.remove(itemId)
            } else {
                current[itemId] = result.name
            }
            prefs[Keys.VERIFICATION_CHECKLIST_JSON] = ConfigJson.encodeToString(current)
        }
    }

    suspend fun resetVerificationChecklist() {
        store.edit { prefs ->
            prefs.remove(Keys.VERIFICATION_CHECKLIST_JSON)
        }
    }

    suspend fun setHomeFeedMode(mode: HomeFeedMode) {
        save(Keys.HOME_FEED_MODE, mode.name)
    }

    suspend fun setLocalRecentlyAddedLimit(limit: Int) {
        save(Keys.LOCAL_RECENTLY_ADDED_LIMIT, limit.coerceIn(10, 500))
    }

    suspend fun setStreamingRecentlyAddedLimit(limit: Int) {
        save(Keys.STREAMING_RECENTLY_ADDED_LIMIT, limit.coerceIn(10, 500))
    }

    suspend fun setBatteryBarIndicatorEnabled(enabled: Boolean) {
        save(Keys.BATTERY_BAR_INDICATOR_ENABLED, enabled)
    }

    suspend fun toggleTrackLiked(trackId: String): Boolean {
        var nowLiked = false
        store.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.LIKED_TRACK_IDS_JSON]) { emptyList<String>() }.toMutableSet()
            nowLiked = if (trackId in current) {
                current.remove(trackId)
                false
            } else {
                current.add(trackId)
                true
            }
            prefs[Keys.LIKED_TRACK_IDS_JSON] = ConfigJson.encodeToString(current.toList())
        }
        app.dazzit.player.sync.profileEdited()
        return nowLiked
    }

    suspend fun addLikedTracks(trackIds: Collection<String>) {
        if (trackIds.isEmpty()) return
        store.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.LIKED_TRACK_IDS_JSON]) { emptyList<String>() }.toMutableSet()
            if (!current.addAll(trackIds)) return@edit
            prefs[Keys.LIKED_TRACK_IDS_JSON] = ConfigJson.encodeToString(current.toList())
        }
        app.dazzit.player.sync.profileEdited()
    }

    /** Device sync. Running it twice changes nothing more. */
    suspend fun changeLikedTracks(add: Set<String>, drop: Set<String>) {
        if (add.isEmpty() && drop.isEmpty()) return
        store.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.LIKED_TRACK_IDS_JSON]) { emptyList<String>() }
            prefs[Keys.LIKED_TRACK_IDS_JSON] = ConfigJson.encodeToString((current.filterNot { it in drop } + add).distinct())
        }
    }

    suspend fun setOnlineMetadataAndArtEnabled(enabled: Boolean) {
        save(Keys.ONLINE_METADATA_AND_ART_ENABLED, enabled)
    }

    suspend fun setLyricsSaveDestination(destination: LyricsSaveDestination) {
        save(Keys.LYRICS_SAVE_DESTINATION, destination.name)
    }

    suspend fun setLyricsProviders(config: LyricsProvidersConfig) {
        store.edit { prefs ->
            prefs[Keys.LYRICS_PROVIDERS_JSON] = ConfigJson.encodeToString(config)
        }
    }

    suspend fun setSpotifyCanvasEnabled(enabled: Boolean) {
        save(Keys.SPOTIFY_CANVAS_ENABLED, enabled)
    }

    suspend fun setSpotifyCanvasMatchAllTracks(enabled: Boolean) {
        save(Keys.SPOTIFY_CANVAS_MATCH_ALL_TRACKS, enabled)
    }

    suspend fun setSpotifyCanvasOpacity(opacity: Float) {
        canvasOpacity.save(opacity.coerceIn(0.10f, 0.90f))
    }

    suspend fun setSpotifyAutoSyncPlaylists(enabled: Boolean) {
        save(Keys.SPOTIFY_AUTO_SYNC_PLAYLISTS, enabled)
    }

    suspend fun setLyricsWindowStyle(
        style: LyricsWindowStyle,
        effect: LyricsAnimationStyle? = null,
        behavior: LyricsBehaviorConfig? = null,
    ) {
        store.edit { prefs ->
            prefs[Keys.LYRICS_WINDOW_STYLE] = style.name
            if (effect != null) prefs[Keys.LYRICS_ANIMATION_STYLE] = effect.name
            if (behavior != null) prefs[Keys.LYRICS_BEHAVIOR_JSON] = ConfigJson.encodeToString(behavior)
        }
    }

    suspend fun setLyricsBehavior(behavior: LyricsBehaviorConfig) {
        store.edit { prefs ->
            prefs[Keys.LYRICS_BEHAVIOR_JSON] = ConfigJson.encodeToString(behavior)
        }
    }

    suspend fun setLyricsOffsetMs(offsetMs: Int) {
        lyricsOffset.save(offsetMs.coerceIn(-5_000, 5_000))
    }

    suspend fun setAddonSources(config: AddonSourcesConfig) {
        store.edit { prefs ->
            prefs[Keys.ADDON_SOURCES_JSON] = ConfigJson.encodeToString(config.normalized())
        }
    }

    suspend fun setAllowLocalHttpForModules(enabled: Boolean) {
        save(Keys.ALLOW_LOCAL_HTTP_FOR_MODULES, enabled)
    }

    suspend fun setScrobbleConfig(config: ScrobbleConfig) {
        store.edit { prefs ->
            prefs[Keys.SCROBBLE_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setDiscordPresenceConfig(config: DiscordPresenceConfig) {
        store.edit { prefs ->
            prefs[Keys.DISCORD_PRESENCE_CONFIG_JSON] = ConfigJson.encodeToString(config)
        }
    }

    suspend fun setDitherSettings(settings: DitherSettings) {
        store.edit { prefs ->
            prefs[Keys.DITHER_SETTINGS_JSON] = ConfigJson.encodeToString(settings)
            prefs[Keys.DITHER_MODE] = settings.toLegacyMode().name
        }
    }

    suspend fun setTuning432(settings: Tuning432Settings) {
        store.edit { prefs ->
            prefs[Keys.TUNING_432_JSON] = ConfigJson.encodeToString(settings.clamped())
        }
    }

    suspend fun setTubeAmp(settings: TubeAmpSettings) {
        store.edit { prefs ->
            prefs[Keys.TUBE_AMP_JSON] = ConfigJson.encodeToString(settings.clamped())
        }
    }

    suspend fun setAppThemeStyle(style: AppThemeStyle) {
        save(Keys.APP_THEME_STYLE, style.name)
    }

    suspend fun setPlayerDockActionIds(ids: List<String>) {
        val normalized = PlayerDockAction.normalizeDockIds(ids)
        store.edit { prefs ->
            prefs[Keys.PLAYER_DOCK_ACTIONS_JSON] = ConfigJson.encodeToString(normalized)
        }
    }

    suspend fun setPlayerDockButtonScale(scale: Float) {
        dockScale.save(scale.coerceIn(0.75f, 1.40f))
    }

    suspend fun setUiSizeMode(mode: app.dazzit.player.ui.theme.UiSizeMode) {
        save(Keys.UI_SIZE_MODE, mode.name)
    }

    suspend fun setStartupVolume(enabled: Boolean?, percent: Int?) {
        startupStore.edit { local ->
            if (enabled == false) local[Keys.STARTUP_VOLUME_ENABLED] = false
            if (percent != null && percent !in 0..100) return@edit
            if (percent != null) local[Keys.STARTUP_VOLUME_PERCENT] = percent
            if (enabled == true) {
                val level = local[Keys.STARTUP_VOLUME_PERCENT]
                if (level == null || level !in 0..100) local[Keys.STARTUP_VOLUME_PERCENT] = 10
                local[Keys.STARTUP_VOLUME_ENABLED] = true
            }
        }
    }

    suspend fun setQueueAutoContinueEnabled(enabled: Boolean) {
        save(Keys.QUEUE_AUTO_CONTINUE_ENABLED, enabled)
    }

    suspend fun setRecentSearches(queries: List<String>) {
        val cleaned = queries.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(12)
        store.edit { prefs ->
            prefs[Keys.RECENT_SEARCHES_JSON] = ConfigJson.encodeToString(cleaned)
        }
    }

    suspend fun setShowAudioCodecBadge(enabled: Boolean) {
        save(Keys.SHOW_AUDIO_CODEC_BADGE, enabled)
    }

    suspend fun setStorageVisibilityMode(mode: StorageVisibilityMode) {
        save(Keys.STORAGE_VISIBILITY_MODE, mode.name)
    }

    suspend fun setCustomDownloadFolderUri(uri: String?) {
        store.edit { prefs ->
            if (uri.isNullOrBlank()) prefs.remove(Keys.CUSTOM_DOWNLOAD_FOLDER_URI)
            else prefs[Keys.CUSTOM_DOWNLOAD_FOLDER_URI] = uri
        }
    }

    suspend fun setCustomCacheFolderUri(uri: String?) {
        store.edit { prefs ->
            if (uri.isNullOrBlank()) prefs.remove(Keys.CUSTOM_CACHE_FOLDER_URI)
            else prefs[Keys.CUSTOM_CACHE_FOLDER_URI] = uri
        }
    }

    suspend fun setDownloadIncludeArt(enabled: Boolean) {
        save(Keys.DOWNLOAD_INCLUDE_ART, enabled)
    }

    suspend fun setDownloadIncludeMetadata(enabled: Boolean) {
        save(Keys.DOWNLOAD_INCLUDE_METADATA, enabled)
    }

    suspend fun setDownloadIncludeLyrics(enabled: Boolean) {
        save(Keys.DOWNLOAD_INCLUDE_LYRICS, enabled)
    }

    suspend fun setYoutubeMusicAutoSyncPlaylists(enabled: Boolean) {
        save(Keys.YOUTUBE_MUSIC_AUTO_SYNC_PLAYLISTS, enabled)
    }

    suspend fun setR2rDac(settings: app.dazzit.player.core.dsp.R2rDacSettings) {
        store.edit { prefs ->
            prefs[Keys.R2R_DAC_JSON] = ConfigJson.encodeToString(settings.clamped())
        }
    }

    suspend fun setXmbColorTheme(theme: app.dazzit.player.ui.theme.XmbColorTheme) {
        store.edit { prefs ->
            prefs[Keys.XMB_COLOR_THEME] = theme.name
            // Stored as 0 rather than removed, so a backup also carries "no custom accent".
            prefs[Keys.CUSTOM_ACCENT] = 0L
        }
    }

    suspend fun setCustomAccent(argb: Long) {
        save(Keys.CUSTOM_ACCENT, argb)
    }

    suspend fun setXmbGradientVariant(variant: app.dazzit.player.ui.theme.XmbGradientVariant) {
        save(Keys.XMB_GRADIENT_VARIANT, variant.name)
    }

    suspend fun setAppUiShell(shell: app.dazzit.player.ui.components.AppUiShell) {
        save(Keys.APP_UI_SHELL, shell.name)
    }

    suspend fun setLibrarySortBy(sortBy: LibrarySortBy) {
        save(Keys.LIBRARY_SORT_BY, sortBy.name)
    }

    suspend fun setCanvasOnNowPlayingPoster(enabled: Boolean) {
        save(Keys.CANVAS_ON_NOW_PLAYING_POSTER, enabled)
    }

    suspend fun setCanvasOnHomeHero(enabled: Boolean) {
        save(Keys.CANVAS_ON_HOME_HERO, enabled)
    }

    suspend fun setArtworkVideo(enabled: Boolean, preferMusicVideo: Boolean) {
        store.edit { prefs ->
            prefs[Keys.TRACK_ARTWORK_VIDEO_ENABLED] = enabled
            prefs[Keys.PREFER_MUSIC_VIDEO] = preferMusicVideo
        }
    }

    suspend fun setArtworkVideoNetworks(mobileData: Boolean, meteredWifi: Boolean) {
        store.edit { prefs ->
            prefs[Keys.ARTWORK_VIDEO_ON_MOBILE_DATA] = mobileData
            prefs[Keys.ARTWORK_VIDEO_ON_METERED_WIFI] = meteredWifi
        }
    }

    suspend fun setPlayAlongsideOtherApps(enabled: Boolean) {
        save(Keys.PLAY_ALONGSIDE_OTHER_APPS, enabled)
    }

    suspend fun setSeekbarFollowPlayhead(enabled: Boolean) {
        save(Keys.SEEKBAR_FOLLOW_PLAYHEAD, enabled)
    }

    suspend fun setStreamQualityWifi(quality: StreamQuality) {
        save(Keys.STREAM_QUALITY_WIFI, quality.name)
    }

    suspend fun setStreamQualityCellular(quality: StreamQuality) {
        save(Keys.STREAM_QUALITY_CELLULAR, quality.name)
    }

    suspend fun setDazuVisualizerConfig(config: DazuVisualizerConfig) {
        store.edit { prefs ->
            prefs[Keys.DAZU_VISUALIZER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun resetDazuVisualizerConfig() = setDazuVisualizerConfig(DazuVisualizerConfig())

    suspend fun setDazhuVisualizerConfig(config: DazhuVisualizerConfig) {
        store.edit { prefs ->
            prefs[Keys.DAZHU_VISUALIZER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun resetDazhuVisualizerConfig() = setDazhuVisualizerConfig(DazhuVisualizerConfig())

    suspend fun setGaplessPlaybackEnabled(enabled: Boolean) {
        save(Keys.GAPLESS_PLAYBACK_ENABLED, enabled)
    }

    suspend fun setReplayGain(
        mode: String,
        preampDb: Float,
        fallbackDb: Float,
        preventClipping: Boolean,
    ) {
        store.edit { prefs ->
            prefs[Keys.REPLAY_GAIN_MODE] = mode
            prefs[Keys.REPLAY_GAIN_PREAMP_DB] = preampDb.coerceIn(-12.0f, 12.0f)
            prefs[Keys.REPLAY_GAIN_FALLBACK_DB] = fallbackDb.coerceIn(-12.0f, 12.0f)
            prefs[Keys.REPLAY_GAIN_PREVENT_CLIPPING] = preventClipping
        }
    }

    suspend fun setSpotifyUnofficialEnabled(enabled: Boolean) {
        save(Keys.SPOTIFY_UNOFFICIAL_ENABLED, enabled)
    }

    suspend fun setWebModulesEnabled(enabled: Boolean) {
        save(Keys.WEB_MODULES_ENABLED, enabled)
    }

    suspend fun setSubsonicServersJson(json: String) {
        saveServers(Keys.SUBSONIC_SERVERS_JSON, json)
    }

    suspend fun setJellyfinServersJson(json: String) {
        saveServers(Keys.JELLYFIN_SERVERS_JSON, json)
    }

    suspend fun setNetworkSharesJson(json: String) {
        saveServers(Keys.NETWORK_SHARES_JSON, json)
    }

    suspend fun setAppleMusicPlayerConfig(config: AppleMusicPlayerConfig) {
        store.edit { prefs ->
            prefs[Keys.APPLE_MUSIC_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun resetAppleMusicPlayerConfig() = setAppleMusicPlayerConfig(AppleMusicPlayerConfig())

    suspend fun setPlayerElementColorStyle(style: PlayerElementColorStyle) {
        save(Keys.PLAYER_ELEMENT_COLOR_STYLE, style.name)
    }

    suspend fun setPlayerBackgroundStyle(style: PlayerBackgroundStyle) {
        save(Keys.PLAYER_BACKGROUND_STYLE, style.name)
    }

    suspend fun setPlayerBackdropStyle(style: PlayerBackdropStyle) {
        save(Keys.PLAYER_BACKDROP_STYLE, style.name)
    }

    suspend fun setMiniLyricsStyle(style: MiniLyricsStyle) {
        save(Keys.MINI_LYRICS_STYLE, style.name)
    }

    suspend fun setSwapRomanizationAsMain(enabled: Boolean) {
        save(Keys.SWAP_ROMANIZATION_AS_MAIN, enabled)
    }

    suspend fun setDisplayRefreshRateTarget(target: DisplayRefreshRateTarget) {
        save(Keys.DISPLAY_REFRESH_RATE_TARGET, target.name)
    }

    suspend fun setPlaylistCoverOverride(playlistId: String, uriString: String?) {
        if (playlistId.isBlank()) return
        store.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.PLAYLIST_COVER_OVERRIDES_JSON]) { emptyMap<String, String>() }
            if (current[playlistId] == uriString?.takeIf { it.isNotBlank() }) return@edit
            val next = current.toMutableMap()
            if (uriString.isNullOrBlank()) next.remove(playlistId) else next[playlistId] = uriString
            prefs[Keys.PLAYLIST_COVER_OVERRIDES_JSON] = ConfigJson.encodeToString(next)
        }
    }

    suspend fun setDetailSortOption(option: DetailSortOption) {
        save(Keys.DETAIL_SORT_OPTION, option.name)
    }

    suspend fun setLibrarySourceFilter(filter: LibrarySourceFilter) {
        save(Keys.LIBRARY_SOURCE_FILTER, filter.name)
    }

    suspend fun setActiveThemePackMeta(name: String?, previousSnapshotJson: String?) {
        store.edit { prefs ->
            if (name.isNullOrBlank()) prefs.remove(Keys.ACTIVE_THEME_PACK_NAME)
            else prefs[Keys.ACTIVE_THEME_PACK_NAME] = name
            if (previousSnapshotJson.isNullOrBlank()) prefs.remove(Keys.PREVIOUS_THEME_SNAPSHOT_JSON)
            else prefs[Keys.PREVIOUS_THEME_SNAPSHOT_JSON] = previousSnapshotJson
        }
    }

    suspend fun setLockscreenPlayer(enabled: Boolean) {
        save(Keys.LOCKSCREEN_PLAYER, enabled)
    }

    suspend fun setDeepPerformanceMode(enabled: Boolean) {
        save(Keys.DEEP_PERFORMANCE_MODE, enabled)
    }

    suspend fun setSurfaceFinish(finish: SurfaceFinish) {
        save(Keys.FINISH, finish.name)
    }

    suspend fun setWoodSpecies(species: WoodSpecies) {
        save(Keys.WOOD_SPECIES, species.name)
    }

    suspend fun setWoodGrain(grain: WoodGrain) {
        save(Keys.WOOD_GRAIN, grain.name)
    }

    suspend fun setWoodTint(tint: WoodTint) {
        save(Keys.WOOD_TINT, tint.name)
    }

    suspend fun setCoverColoursEnabled(enabled: Boolean) {
        save(Keys.COVER_COLOURS_ENABLED, enabled)
    }

    suspend fun setLiquidGlassEnabled(enabled: Boolean) {
        save(Keys.LIQUID_GLASS_ENABLED, enabled)
    }

    suspend fun setWaveStrength(value: Float) {
        waveStrength.save(value)
    }

    suspend fun setWavesFollowMusic(enabled: Boolean) {
        save(Keys.WAVES_FOLLOW_MUSIC, enabled)
    }

    suspend fun setCardTransparency(value: Float) {
        cardTransparency.save(value)
    }

    suspend fun setGlassTransparency(value: Float) {
        val clamped = value.coerceIn(0.2f, 1.0f)
        glassTransparency.save(clamped)
    }

    suspend fun setSeamlessQualityUpgradeEnabled(enabled: Boolean) {
        save(Keys.SEAMLESS_QUALITY_UPGRADE_ENABLED, enabled)
    }

    suspend fun setDirectSourceStreamEnabled(enabled: Boolean) {
        save(Keys.DIRECT_SOURCE_STREAM_ENABLED, enabled)
    }

    suspend fun setSmartLyricSyncEnabled(enabled: Boolean) {
        save(Keys.SMART_LYRIC_SYNC_ENABLED, enabled)
    }

    suspend fun setSmartLyricEnabledModels(modelIds: Set<String>) {
        store.edit { prefs ->
            prefs[Keys.SMART_LYRIC_ENABLED_MODELS_JSON] =
                ConfigJson.encodeToString(modelIds.toList().sorted())
        }
    }

    suspend fun setGithubUpdaterRepoSlug(slug: String) {
        save(Keys.GITHUB_UPDATER_REPO_SLUG, slug.trim().take(128))
    }

    suspend fun setUpdaterNeverRemindVersion(version: String) {
        save(Keys.UPDATER_NEVER_REMIND_VERSION, version.trim().take(64))
    }

    suspend fun setUpdaterSnoozedUntilMs(epochMs: Long) {
        save(Keys.UPDATER_SNOOZED_UNTIL_MS, epochMs.coerceAtLeast(0L))
    }
}
