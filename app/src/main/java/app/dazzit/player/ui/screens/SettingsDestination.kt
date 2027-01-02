package app.dazzit.player.ui.screens

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import kotlinx.coroutines.delay

// Group offsets exclude the optional large header. The two-argument constructor targets the sheet heading.
internal data class SettingsDestination(val group: Int, val sheet: String?, val row: String) {
    constructor(group: Int, sheet: String) : this(group, sheet, "sheet:$sheet")
}

internal fun settingsDestination(id: String): SettingsDestination? {
    fun row(group: Int, tag: String, sheet: String? = null) = SettingsDestination(group, sheet, tag)
    fun display(tag: String) = row(0, tag, "player_display")
    return when (id) {
        "custom_volume_hud", "fit_artwork", "drag_only_volume", "hide_status_bar", "battery_bar", "remaining_time", "playback_notes", "wave_overlay" -> display("settings_${id}_toggle")
        "codec_badge" -> display("settings_audio_codec_badge_toggle")
        "artwork_video" -> display("settings_track_artwork_video")
        "volume_position" -> display("volume_bar_side")
        "volume_bar_finish" -> display("settings_volume_hud_finish_picker")
        "seekbar_volume_dist" -> display(id)
        "open_transition" -> SettingsDestination(0, "miniplayer_transition")
        "gestures" -> SettingsDestination(1, id)
        "ui_size" -> row(1, "settings_ui_size")
        "controls_fade", "text_fade", "hud_fade" -> row(1, "settings_$id", "autofade")
        "ghost_fade" -> row(1, "settings_ghost_fade_toggle", "autofade")
        "hint_highlights" -> row(1, "settings_hint_highlights_toggle", "autofade")
        "other_ui_sounds" -> row(1, "settings_interface_sounds_toggle")
        "lyrics", "smart_lyric_sync" -> SettingsDestination(2, id)
        "startup_page" -> SettingsDestination(3, "start_page")
        "auto_pause_resume" -> SettingsDestination(3, "auto_pause")
        "keep_screen_on" -> SettingsDestination(3, id)
        "animations" -> row(3, "settings_animations_toggle", "motion")
        "auto_play_select" -> row(3, "settings_auto_play_library_toggle", "behavior")
        "first_tap_play" -> row(3, "settings_first_tap_insta_play_toggle", "behavior")
        "smart_transitions", "smart_dj_voice" -> row(3, "settings_${id}_toggle", "behavior")
        "lockscreen_player" -> row(4, "settings_lockscreen_player")
        "surface_theme" -> SettingsDestination(0, "appearance_status")
        "cover_colours" -> row(0, "settings_cover_colours_toggle", "appearance_status")
        "performance_mode" -> row(0, "deep_performance_mode_toggle", "perf_and_fps")
        "card_transparency" -> row(0, "card_transparency_slider", "perf_and_fps")
        "content_and_background", "repair_tracks", "background_playback" -> row(1, id)
        "my_devices" -> row(2, "my_devices_row")
        "backup", "updates" -> SettingsDestination(2, id)
        "telemetry" -> row(2, "settings_telemetry_toggle", "diagnostics")
        "dazzer_points" -> display("settings_dazzer_points_mode_btn")
        "play_counts" -> display("settings_play_counts_pill_switch")
        "gaming_mode" -> row(4, "settings_gaming_mode_card")
        "tuning_432" -> SettingsDestination(2, "dsp_432")
        "quality_upgrade" -> row(1, "seamless_quality_upgrade_toggle", id)
        "gapless" -> row(1, "settings_gapless_toggle", id)
        "replaygain" -> row(3, "settings_replaygain_status", "replaygain")
        "dsd_output" -> SettingsDestination(2, "dsd_mode")
        "usb_auto_open" -> row(2, id, "dac_routing")
        "startup_volume" -> row(2, "settings_startup_volume")
        "dac_app_volume" -> row(2, "settings_dac_app_volume", "dac_routing")
        "bit_perfect" -> row(2, "settings_tier_a_toggle", "dac_routing")
        "cast_speakers" -> row(3, id)
        "pure_mode" -> row(1, "pure_mode_toggle")
        "crossfeed", "dazzmosphere", "dazzhhh", "correction_file" -> row(1, "${id}_row")
        "dither" -> SettingsDestination(2, "dsp_dither")
        "tube_amp" -> SettingsDestination(2, "dsp_tube")
        "r2r_dac" -> SettingsDestination(2, "dsp_r2r")
        "ui_sounds" -> row(0, "settings_ui_sounds_toggle", id)
        "online_art" -> row(0, "settings_online_metadata_art_toggle", "indexing")
        "library_health" -> row(0, "settings_open_library_health")
        "stream_quality" -> SettingsDestination(0, id)
        "merge_stats" -> row(0, "settings_merge_stats_toggle", "stream_stats")
        "recent_limit" -> row(0, "settings_streaming_recently_added_limit", "stream_stats")
        "streaming_account" -> row(1, "spotify_streaming_card")
        "music_servers" -> row(1, "settings_network_servers_card")
        "source_status", "youtube_addon", "youtube_likes" -> row(1, id)
        "download_folders" -> row(1, "settings_dl_folders_toggle")
        "cd_quality" -> row(1, "settings_dl_prefer_cd_toggle")
        "secure_dns" -> row(2, "settings_secure_dns_toggle")
        "widgets" -> row(0, "On your home screen")
        "widgets_add" -> row(0, "Add widget")
        "widgets_looks" -> row(0, "Saved looks")
        else -> null
    }
}

internal val LocalSearchRow = compositionLocalOf<String?> { null }

internal fun Modifier.searchTarget(tag: String): Modifier = composed {
    if (LocalSearchRow.current != tag) return@composed this
    val requester = remember { BringIntoViewRequester() }
    val accent = MaterialTheme.colorScheme.primary
    var highlighted by remember { mutableStateOf(false) }
    LaunchedEffect(tag) {
        withFrameNanos { }
        requester.bringIntoView()
        highlighted = true
        delay(3000)
        highlighted = false
    }
    bringIntoViewRequester(requester).drawWithContent {
        drawContent()
        if (highlighted) drawRect(accent.copy(alpha = 0.21f))
    }
}
