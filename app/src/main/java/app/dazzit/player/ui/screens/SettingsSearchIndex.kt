package app.dazzit.player.ui.screens

import app.dazzit.player.data.SettingsCategory
import java.util.Locale

enum class SettingsSearchAction {
    OPEN_CATEGORY,
    OPEN_MIXXIT,
    OPEN_PLAYER_UI_STUDIO,
    OPEN_USB_PROBE,
    OPEN_ADD_AND_SCAN,
    OPEN_LICENCES,
}

data class IndexedSetting(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: SettingsCategory,
    val keywords: List<String> = emptyList(),
    val action: SettingsSearchAction = SettingsSearchAction.OPEN_CATEGORY,
)

data class RankedSettingResult(
    val item: IndexedSetting,
    val score: Int,
)

/**
 * Clean, deterministic multi-token relevance search for Settings.
 * - Multi-word queries require ALL tokens to match (strict AND elimination).
 * - Exact/prefix title matches strongly outrank keyword/subtitle hits.
 * - Low-scoring tail hits are pruned relative to the top result so more specific
 *   queries return fewer, sharper matches.
 */
object SettingsSearchEngine {
    val index: List<IndexedSetting>
        get() = if (app.dazzit.player.core.stems.StemPacks.state.value.model == null) withoutStems else all

    private val all = listOf(
        // PLAYER UI
        IndexedSetting("player_ui_studio", "Player UI Studio", "Switch player decks, edit layout & preview styles", SettingsCategory.PLAYER_UI, listOf("studio", "deck", "style", "theme", "player", "preview", "customize", "edit layout", "freeform", "stack"), SettingsSearchAction.OPEN_PLAYER_UI_STUDIO),
        IndexedSetting("ui_size", "Size", "Normal, Large or Larger for wheel lists and the player", SettingsCategory.PLAYER_UI, listOf("size", "scale", "text size", "bigger", "large", "larger", "small screen", "dap", "wheel", "density", "zoom")),
        IndexedSetting("startup_page", "Start page", "Open to Home, Library or a playlist, folder, album or artist", SettingsCategory.PLAYER_UI, listOf("startup page", "startup", "default page", "open app", "launch", "home page", "opening page")),
        IndexedSetting("open_transition", "Miniplayer Open Transition", "Paint droplet or behind miniplayer transition", SettingsCategory.PLAYER_UI, listOf("miniplayer", "transition", "droplet", "paint", "morph", "open")),
        IndexedSetting("mixxit", "MixxIt!", "Live automix, BPM & Camelot key transitions, loudness match, silence skip", SettingsCategory.AUDIO_DAC, listOf("automix", "dixxit", "mix", "crossfade", "fade", "bpm", "key", "camelot", "harmonic", "loudness", "silence", "bass swap", "echo drop", "filter ride"), SettingsSearchAction.OPEN_MIXXIT),
        IndexedSetting("custom_volume_hud", "Custom Volume HUD (Replace System Popup)", "Show the in-app volume bar when pressing the volume keys", SettingsCategory.PLAYER_UI, listOf("volume", "volume bar", "volume pill", "volume popup", "volume hud", "system popup", "hijack", "hardware volume", "replace")),
        IndexedSetting("gaming_mode", "Gaming Mode", "Adjust music during games", SettingsCategory.DSP_PEQ, listOf("game", "gaming", "duck", "fps")),
        IndexedSetting("play_counts", "Play counts", "Show play counts in the player", SettingsCategory.PLAYER_UI, listOf("play count", "pill", "badge")),
        IndexedSetting("dazzer_points", "Dazzer Points Badge", "Composite audio quality score pill on Now Playing", SettingsCategory.PLAYER_UI, listOf("dazzer", "dazzer points", "points", "score", "badge", "quality", "rating", "audio score")),
        IndexedSetting("volume_position", "Volume Bar and Button Positions", "Move the bar and the volume key bulges", SettingsCategory.PLAYER_UI, listOf("volume", "position", "location", "rocker", "bulge", "side", "left", "right", "height")),
        IndexedSetting("volume_bar_finish", "Volume Bar Surface Texture", "Choose a glass finish for the in-app volume pill", SettingsCategory.PLAYER_UI, listOf("volume", "volume bar", "volume hud", "surface", "texture", "glass", "liquid glass", "translucent", "acrylic", "frosted", "prism")),
        IndexedSetting("drag_only_volume", "Drag-Only Volume Sliders", "Require horizontal drag on volume sliders to ignore stray taps", SettingsCategory.PLAYER_UI, listOf("volume", "slider", "drag", "tap", "accidental")),
        IndexedSetting("seekbar_style", "Seekbar", "Choose how the progress bar looks", SettingsCategory.PLAYER_UI, listOf("seekbar", "progress bar", "scrubber", "timeline", "dazzle", "groove", "pulse")),
        IndexedSetting("seekbar_volume_dist", "Seekbar Volume Drag Distance", "Sensitivity for dragging volume on the player seekbar", SettingsCategory.PLAYER_UI, listOf("volume", "seekbar", "drag", "distance", "sensitivity")),
        IndexedSetting("artwork_video", "Track Artwork Video", "Short clip or music video", SettingsCategory.PLAYER_UI, listOf("video", "music video", "short clip", "video mode", "canvas", "moving artwork", "animated cover", "mobile data", "metered", "wifi")),
        IndexedSetting("fit_artwork", "Fit Artwork (No Crop)", "Show full album cover without cropping edges", SettingsCategory.PLAYER_UI, listOf("artwork", "cover", "crop", "fit", "aspect ratio", "full artwork")),
        IndexedSetting("controls_fade", "Controls Auto-Fade", "Fade playback controls after inactivity", SettingsCategory.PLAYER_UI, listOf("fade", "auto-fade", "timer", "controls", "hide")),
        IndexedSetting("text_fade", "Track Text Auto-Fade", "Fade title and artist text after inactivity", SettingsCategory.PLAYER_UI, listOf("fade", "auto-fade", "text", "title", "artist", "timer")),
        IndexedSetting("hud_fade", "Status HUD Auto-Fade", "Fade top status HUD after inactivity", SettingsCategory.PLAYER_UI, listOf("fade", "auto-fade", "hud", "status", "timer")),
        IndexedSetting("hint_highlights", "Hint Highlights", "Faintly outline what brings hidden controls back", SettingsCategory.PLAYER_UI, listOf("hint", "highlight", "glow", "outline", "tonearm", "immersive")),
        IndexedSetting("ghost_fade", "Ghost Fade", "Dim faded controls instead of hiding them completely", SettingsCategory.PLAYER_UI, listOf("fade", "ghost", "opacity", "dim")),
        IndexedSetting("gestures", "Transport Gestures", "Customize play and mode button swipe actions", SettingsCategory.PLAYER_UI, listOf("gesture", "swipe", "play up", "play down", "mode left", "mode right", "transport")),
        IndexedSetting("animations", "Animations", "Enable smooth spring transitions and motion", SettingsCategory.PLAYER_UI, listOf("animation", "motion", "speed", "smooth", "reduced motion")),
        IndexedSetting("hide_status_bar", "Hide Status Bar", "Immersive full-screen player UI", SettingsCategory.PLAYER_UI, listOf("status bar", "fullscreen", "immersive", "hide")),
        IndexedSetting("battery_bar", "Battery Indicator", "Show slim battery bar indicator", SettingsCategory.PLAYER_UI, listOf("battery", "indicator", "power", "bar")),
        IndexedSetting("remaining_time", "Remaining Time", "Display countdown instead of total duration", SettingsCategory.PLAYER_UI, listOf("remaining", "time", "duration", "countdown", "clock")),
        IndexedSetting("playback_notes", "Playback Notes", "Show routine notes such as the format a song locked to", SettingsCategory.PLAYER_UI, listOf("pill", "notification", "alert", "locking", "notes", "toast")),
        IndexedSetting("wave_overlay", "Background Waves", "Turn the flowing waves on or off, set their opacity and let them follow the beat", SettingsCategory.PLAYER_UI, listOf("wave", "beat", "bpm", "waveform", "overlay", "visualizer", "artwork")),
        IndexedSetting("codec_badge", "Audio Codec Logo", "Show the FLAC, Hi-Res or DSD badge on Now Playing", SettingsCategory.PLAYER_UI, listOf("codec", "logo", "badge", "hi-res", "hires", "flac", "dsd")),
        IndexedSetting("auto_play_select", "Auto-Play Select", "Start playback immediately when picking a track", SettingsCategory.PLAYER_UI, listOf("auto play", "autoplay", "select", "library", "start")),
        IndexedSetting("first_tap_play", "First-Tap Play", "Play songs on single tap", SettingsCategory.PLAYER_UI, listOf("first tap", "single tap", "insta play", "play")),
        IndexedSetting("smart_transitions", "Smart Transitions", "Smooth visual transitions between tracks", SettingsCategory.PLAYER_UI, listOf("smart", "transitions", "crossfade", "blend")),
        IndexedSetting("smart_dj_voice", "Smart DJ Voice", "Spoken intros between Smart DJ tracks", SettingsCategory.PLAYER_UI, listOf("smart dj", "voice", "tts", "intro", "radio")),
        IndexedSetting("keep_screen_on", "Keep Screen On", "Prevent screen sleep during playback", SettingsCategory.PLAYER_UI, listOf("keep screen on", "sleep", "awake", "prevent sleep", "display")),
        IndexedSetting("auto_pause_resume", "Auto pause and resume", "Respond to wired, Bluetooth & DAC disconnect", SettingsCategory.PLAYER_UI, listOf("auto pause", "auto resume", "bluetooth", "wired", "disconnect", "headphone")),

        // AUDIO & DAC
        IndexedSetting("cast_speakers", "Cast to speaker", "Play on a Google Cast, UPnP or DLNA speaker", SettingsCategory.AUDIO_DAC, listOf("cast", "google cast", "chromecast", "nest", "google home", "upnp", "dlna", "speaker", "receiver", "renderer", "wireless")),
        IndexedSetting("usb_auto_open", "Open on Connect", "Open Dazz It! when a USB DAC connects", SettingsCategory.AUDIO_DAC, listOf("open connect", "attach", "auto open", "permission", "usb", "dac")),
        IndexedSetting("startup_volume", "Startup Volume", "Android media level on cold launch", SettingsCategory.AUDIO_DAC, listOf("launch", "start", "media volume")),
        IndexedSetting("dac_app_volume", "Use App Volume", "Volume for a USB DAC without its own knob", SettingsCategory.AUDIO_DAC, listOf("dac", "usb", "volume", "direct", "software volume", "hardware volume")),
        IndexedSetting("usb_dac_probe", "USB DAC Probe", "Inspect connected USB DAC sample rates & formats", SettingsCategory.AUDIO_DAC, listOf("usb", "dac", "probe", "bit-perfect", "exclusive", "direct", "sample rate"), SettingsSearchAction.OPEN_USB_PROBE),
        IndexedSetting("gapless", "Gapless Playback", "Stream consecutive same-format tracks with zero gap", SettingsCategory.AUDIO_DAC, listOf("gapless", "seamless", "continuous", "zero gap")),
        IndexedSetting("replaygain", "ReplayGain", "Normalize loudness using track or album tags", SettingsCategory.DSP_PEQ, listOf("replaygain", "loudness", "normalize", "gain", "volume")),
        IndexedSetting("dsd_output", "DSD Output Mode", "DoP or PCM decimation for DSD files", SettingsCategory.AUDIO_DAC, listOf("dsd", "dop", "dsf", "dff", "native", "direct")),
        IndexedSetting("bit_perfect", "Bit-Perfect USB Output", "Bypass Android mixer when using a supported USB DAC", SettingsCategory.AUDIO_DAC, listOf("bit-perfect", "bitperfect", "exclusive", "direct usb", "mixer", "resample")),

        // DSP & PEQ
        IndexedSetting("peq", "Parametric EQ (PEQ)", "Import PEQ and manage saved profiles", SettingsCategory.DSP_PEQ, listOf("import", "peace", "json", "autoeq", "profiles", "eq", "peq", "parametric", "equalizer", "filter", "band")),
        IndexedSetting("geq", "10-Band Graphic EQ", "Classic slider equalizer", SettingsCategory.DSP_PEQ, listOf("eq", "geq", "graphic", "10-band", "slider", "equalizer")),
        IndexedSetting("pure_mode", "Pure Mode", "Turns off everything that changes the sound. Your settings come back when you turn it off.", SettingsCategory.DSP_PEQ, listOf("pure", "pure mode", "bypass", "direct", "effects off", "original sound", "clean")),
        IndexedSetting("crossfeed", "Crossfeed", "Make headphones sound more like speakers", SettingsCategory.DSP_PEQ, listOf("crossfeed", "headphones", "speakers", "bs2b", "soundstage", "stereo width", "spatial")),
        IndexedSetting("dazzmosphere", "Dazzmosphere", "Place virtual speakers for headphones", SettingsCategory.DSP_PEQ, listOf("listening room", "headphones", "iem", "spatial", "head size", "match my ears", "reflections")),
        IndexedSetting("dazzhhh", "Dazzhhh", "Dynamic Noise Compensation", SettingsCategory.DSP_PEQ, listOf("microphone", "iem", "quiet", "isolation", "tips", "tap test", "dynamic nc")),
        IndexedSetting("correction_file", "Correction file", "Use a headphone or room correction WAV", SettingsCategory.DSP_PEQ, listOf("impulse response", "impulse", "ir", "convolution", "convolver", "room correction", "headphone correction", "wav")),
        IndexedSetting("dazzu", "DazzU", "Correct your IEM and find your sound by ear", SettingsCategory.DSP_PEQ, listOf("dazzu", "udazz", "sound profile", "hearing", "blind test", "ab test", "a/b", "iem", "target", "personal")),
        IndexedSetting("easyeq", "EasyEQ & Compressor", "Sound Dial, mood presets, compressor & limiter", SettingsCategory.DSP_PEQ, listOf("easyeq", "sound dial", "fuller", "punchier", "airier", "softer", "vocal forward", "compressor", "night", "limiter", "mood", "agc", "speaker", "calm")),
        IndexedSetting("tone", "Tone Controls", "Quick bass and treble shelves", SettingsCategory.DSP_PEQ, listOf("tone", "bass", "treble", "shelf")),
        IndexedSetting("dither", "TPDF Dither & Noise Shaping", "Clean bit-depth reduction when DSP is active", SettingsCategory.DSP_PEQ, listOf("dither", "tpdf", "noise", "shaping", "16-bit", "24-bit")),
        IndexedSetting("tuning_432", "Speed & Pitch", "Concert tuning, tempo lock and varispeed", SettingsCategory.DSP_PEQ, listOf("528", "432", "speed", "tempo", "tuning", "pitch", "varispeed", "hz")),
        IndexedSetting("tube_amp", "Tube Amp Simulation", "Warm even and odd harmonic saturation", SettingsCategory.DSP_PEQ, listOf("tube", "amp", "warmth", "harmonic", "saturation")),
        IndexedSetting("r2r_dac", "R2R Ladder Filter", "Subtle ladder voicing", SettingsCategory.DSP_PEQ, listOf("r2r", "nos", "ladder", "dac", "filter")),

        // LIBRARY UI
        IndexedSetting("add_scan", "Add & Scan Music", "Scan local folders and SD cards for audio files", SettingsCategory.LIBRARY_UI, listOf("scan", "add", "folder", "sd card", "storage", "library", "index", "local"), SettingsSearchAction.OPEN_ADD_AND_SCAN),
        IndexedSetting("ui_sounds", "Library UI Sounds", "Clicks and snaps while browsing", SettingsCategory.LIBRARY_UI, listOf("sound", "sfx", "click", "haptic", "feedback", "ui sound")),
        IndexedSetting("other_ui_sounds", "Other UI Sounds", "Sounds for switches, buttons and menus", SettingsCategory.PLAYER_UI, listOf("sound", "sfx", "interface sounds", "control sounds", "button", "menu", "ui sound")),
        IndexedSetting("library_view", "Library UI Studio", "Views, sorting and folders", SettingsCategory.LIBRARY_UI, listOf("library", "folder", "album", "artist", "playlist", "view", "cover flow", "sort")),
        IndexedSetting("flow_style", "Flow style", "Covers or vinyl discs", SettingsCategory.LIBRARY_UI, listOf("flow", "cover flow", "disc", "discs", "vinyl", "records", "library")),
        IndexedSetting("library_health", "Library health", "Find extra copies, missing covers and bad tags", SettingsCategory.LIBRARY_UI, listOf("potential duplicates", "differing metadata", "add lyrics", "conflicting tags", "batch", "health", "duplicate", "duplicates", "copies", "missing cover", "missing covers", "bad tags", "tags", "repair", "fix", "clean up", "undo")),
        IndexedSetting("online_art", "Online Metadata & Artwork", "Fill missing tags and cover art automatically", SettingsCategory.LIBRARY_UI, listOf("metadata", "artwork", "cover", "online", "enrich", "missing", "tags", "repair")),
        IndexedSetting("content_and_background", "Filter AI music", "Manage the artist allowlist", SettingsCategory.LIBRARY_UI, listOf("ai", "artist", "allowlist", "content")),

        // WIDGETS UI
        IndexedSetting("widgets", "Widgets", "Change how each home-screen widget looks", SettingsCategory.WIDGETS_UI, listOf("widget", "home screen", "launcher", "face", "surface", "texture", "wood", "accent", "opacity", "corners", "buttons")),
        IndexedSetting("widgets_add", "Add widget", "Put a widget on the home screen", SettingsCategory.WIDGETS_UI, listOf("widget", "home screen", "pin", "place", "now playing", "library", "controls", "volume", "stats", "rive")),
        IndexedSetting("widgets_looks", "Saved widget looks", "Reuse a look on another widget", SettingsCategory.WIDGETS_UI, listOf("widget", "preset", "look", "style", "reuse", "match the app")),
        IndexedSetting("lyrics", "Lyrics & Romanization", "Translation, language, captions and reading styles", SettingsCategory.PLAYER_UI, listOf("lyrics", "translation", "translation on top", "translate", "romanized", "karaoke", "paper", "nocturne")),
        IndexedSetting("smart_lyric_sync", "Smart lyric sync", "Use song audio for line and word timing", SettingsCategory.PLAYER_UI, listOf("lyrics", "lyric", "sync", "audio", "timing", "offset", "words", "lrc", "estimate")),

        // STREAMING
        IndexedSetting("youtube_likes", "Sync likes", "Send likes and unlikes to YouTube Music", SettingsCategory.STREAMING, listOf("youtube", "ytm", "like", "unlike", "heart", "favorites")),
        IndexedSetting("streaming_account", "YouTube Music & Spotify", "Connect streaming accounts & playlist sync", SettingsCategory.STREAMING, listOf("youtube", "ytm", "spotify", "sync", "playlist", "streaming", "account", "login")),
        IndexedSetting("stream_quality", "Streaming quality", "Sound quality on Wi-Fi and mobile data", SettingsCategory.STREAMING, listOf("quality", "bitrate", "stream", "wifi", "mobile data", "cellular")),
        IndexedSetting("music_servers", "Music servers", "Connect Navidrome, Subsonic or Jellyfin", SettingsCategory.STREAMING, listOf("server", "servers", "navidrome", "subsonic", "jellyfin", "self-hosted", "home server", "nas", "smb", "network share")),
        IndexedSetting("youtube_addon", "YouTube Add-on", "Optional backup for YouTube songs", SettingsCategory.STREAMING, listOf("youtube", "addon", "add-on", "music", "stream", "install")),
        IndexedSetting("source_status", "Source status", "See which music sources are working", SettingsCategory.STREAMING, listOf("source", "sources", "status", "test", "working", "offline", "connection", "server status", "modules")),
        IndexedSetting("download_folders", "Album & Playlist Folders", "Save downloads in folders with a playlist file", SettingsCategory.STREAMING, listOf("download", "downloads", "folder", "folders", "m3u", "m3u8", "playlist file", "album folder", "storage")),
        IndexedSetting("cd_quality", "Prefer CD Quality", "Download smaller 16-bit lossless files", SettingsCategory.STREAMING, listOf("cd", "cd quality", "download", "quality", "16-bit", "44.1", "small files", "save space", "lossless")),
        IndexedSetting("quality_upgrade", "Better copies (Pidazz It!)", "Check the current song for a better local copy", SettingsCategory.AUDIO_DAC, listOf("upgrade", "quality", "pidazz", "lossless", "flac", "direct source stream")),
        IndexedSetting("merge_stats", "Merge Listening Stats", "Combine local and streaming play counts", SettingsCategory.STREAMING, listOf("stats", "merge", "scrobble", "last.fm", "discord", "history")),
        IndexedSetting("secure_dns", "Secure DNS", "Encrypt DNS lookups", SettingsCategory.STREAMING, listOf("dns", "doh", "https", "privacy", "cloudflare", "quad9", "adguard")),
        IndexedSetting("recent_limit", "Streaming Recently Added Limit", "Cap number of recent online tracks shown", SettingsCategory.STREAMING, listOf("recent", "limit", "streaming", "added")),

        // ADVANCED
        IndexedSetting("surface_theme", "Theme Colors", "App shell, dark surfaces, accents and backgrounds", SettingsCategory.ADVANCED, listOf("theme", "color", "accent", "daxx", "obby", "oled", "dark", "shell", "gradient", "background", "custom", "hex")),
        IndexedSetting("cover_colours", "Cover Colours", "Tint the bars with the album cover", SettingsCategory.ADVANCED, listOf("cover", "color", "colour", "album", "art", "tint", "bar", "mini player", "navigation")),
        IndexedSetting("my_devices", "My devices", "One profile on all your devices", SettingsCategory.ADVANCED, listOf("sync", "pair", "phone", "tablet", "transfer", "profile", "likes", "playlists", "play counts")),
        IndexedSetting("backup", "Backup & Restore", "Export or import settings, playlists, EQ & themes", SettingsCategory.ADVANCED, listOf("backup", "restore", "export", "import", "json", "save")),
        IndexedSetting("updates", "App Updates & Release Channel", "Choose nightly, beta or stable", SettingsCategory.ADVANCED, listOf("update", "updater", "release", "nightly", "beta", "stable", "version", "download")),
        IndexedSetting("repair_tracks", "Repair unavailable tracks", "Find YouTube Music matches", SettingsCategory.ADVANCED, listOf("spotify", "match", "retry")),
        IndexedSetting("lockscreen_player", "Lockscreen player", "Controls over the lock screen", SettingsCategory.PLAYER_UI, listOf("lock", "screen off")),
        IndexedSetting("background_playback", "Keep playing in the background", "Check battery limits", SettingsCategory.ADVANCED, listOf("battery", "unrestricted", "screen off")),
        IndexedSetting("card_transparency", "Card transparency", "How much shows through cards, popups and glass", SettingsCategory.ADVANCED, listOf("transparency", "opacity", "glass", "translucent", "readable", "blur", "popup")),
        IndexedSetting("performance_mode", "Deep Performance Mode", "Disable blurs and heavy animations for weak DAPs", SettingsCategory.ADVANCED, listOf("performance", "lag", "battery", "weak", "dap", "blur", "fast")),
        IndexedSetting("telemetry", "Diagnostics & Telemetry", "Frame pacing, audio pipeline & probe logs", SettingsCategory.ADVANCED, listOf("diagnostics", "telemetry", "log", "probe", "debug", "fps")),
        IndexedSetting("open_source_licences", "Open-source licences", "Third-party components and licence texts", SettingsCategory.ADVANCED, listOf("licenses", "licences", "open source", "third party", "notices", "copyright", "about", "legal", "gpl", "apache", "mit", "ofl"), SettingsSearchAction.OPEN_LICENCES),
        IndexedSetting(
            "stem_any_time", "Mixxit+", "Prepare songs on battery", SettingsCategory.AUDIO_DAC,
            listOf("stem mixer", "charging", "vocals", "drums", "bass"),
        ),
    ).map { item ->
        val legacy = when (item.category) {
            SettingsCategory.PLAYER_UI -> listOf("player ui")
            SettingsCategory.LIBRARY_UI -> listOf("library interface")
            SettingsCategory.WIDGETS_UI -> listOf("widgets ui", "widget ui")
            else -> emptyList()
        }
        if (legacy.isEmpty()) item else item.copy(keywords = item.keywords + legacy)
    }

    private val withoutStems = all.filterNot { it.id == "stem_any_time" }

    fun search(rawQuery: String): List<RankedSettingResult> {
        val q = rawQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) return emptyList()
        val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()

        val scored = ArrayList<RankedSettingResult>()
        for (item in index) {
            val titleLower = item.title.lowercase(Locale.US)
            val subLower = item.subtitle.lowercase(Locale.US)
            val catLower = item.category.label.lowercase(Locale.US)
            val kwLower = item.keywords.map { it.lowercase(Locale.US) }
            val titleWords = titleLower.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }

            // Strict AND requirement across multi-word queries so more specific searches eliminate noise
            val haystack = buildString {
                append(titleLower).append(' ')
                append(subLower).append(' ')
                append(catLower).append(' ')
                kwLower.forEach { append(it).append(' ') }
            }
            if (!tokens.all { haystack.contains(it) }) continue

            var score = 0
            when {
                titleLower == q -> score += 1000
                titleLower.startsWith(q) -> score += 700
                tokens.all { t -> titleLower.contains(t) } -> score += 520
                titleLower.contains(q) -> score += 420
            }

            if (kwLower.any { it == q }) score += 460
            else if (kwLower.any { it.startsWith(q) }) score += 260

            for (t in tokens) {
                score += when {
                    titleWords.any { it == t } -> 85
                    titleWords.any { it.startsWith(t) } -> 55
                    titleLower.contains(t) -> 35
                    kwLower.any { it == t } -> 45
                    kwLower.any { it.contains(t) } -> 24
                    subLower.contains(t) -> 16
                    else -> 8
                }
            }

            // Reward tighter title match on ties
            score -= (titleLower.length / 10)
            scored.add(RankedSettingResult(item, score))
        }

        if (scored.isEmpty()) return emptyList()
        scored.sortWith(compareByDescending<RankedSettingResult> { it.score }.thenBy { it.item.title.length })
        val topScore = scored.first().score
        val cutoff = maxOf(60, (topScore * 0.42f).toInt())
        return scored.filter { it.score >= cutoff }.take(15)
    }
}
