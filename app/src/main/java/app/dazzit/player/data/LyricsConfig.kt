package app.dazzit.player.data

import kotlinx.serialization.Serializable

/**
 * Distinct full-stage Lyrics Window UI designs.
 * Default is [APPLE_MUSIC].
 */
enum class LyricsWindowStyle(
    val title: String,
    val badge: String,
    val subtitle: String,
) {
    APPLE_MUSIC(
        title = "Apple Music",
        badge = "Default",
        subtitle = "Blurred ambient mesh, bold left-aligned active lift & depth focus",
    ),
    APPLE_MUSIC_SIDE_BY_SIDE(
        title = "Apple Side-by-Side",
        badge = "New",
        subtitle = "Full-height Apple lyrics side-by-side with artwork, expanding top to bottom when controls fade",
    ),
    SPOTIFY(
        title = "Spotify",
        badge = "Contrast",
        subtitle = "Matte dominant color card, crisp white active text & snappy scroll",
    ),
    YOUTUBE_MUSIC(
        title = "YouTube Music",
        badge = "Editorial",
        subtitle = "Clean dark editorial column with active pill highlight & sub-line",
    ),
    KARAOKE_STAGE(
        title = "Karaoke Stage",
        badge = "Stage",
        subtitle = "Centered theatrical display with two-tone sweep & next-line cue",
    ),
    CINEMA(
        title = "Cinema",
        badge = "Widescreen",
        subtitle = "Lower-third film subtitle staging over atmospheric vignette",
    ),
    MINIMAL_SINGLE_LINE(
        title = "Minimal",
        badge = "Zen",
        subtitle = "Single active line floating cleanly in center focus",
    );

    companion object {
        fun fromStoredName(raw: String?): LyricsWindowStyle =
            entries.firstOrNull { it.name == raw } ?: APPLE_MUSIC
    }
}

/**
 * Primary motion/visibility behavior preset for the Lyrics Window.
 * Can also be fine-tuned via individual behavior toggles in [LyricsBehaviorConfig].
 */
enum class LyricsBehaviorMode(
    val title: String,
    val subtitle: String,
) {
    WORD_SWEEP("Word Scroll", "Progressive word-by-word illumination sweep"),
    LINE_SCROLL("Line Scroll", "Smooth spring tracking centered on active line"),
    SMOOTH_FADE("Smooth Fade", "Gentle cross-fade emphasis between lyrics lines"),
    LINE_DISAPPEAR("Line Disappear", "Sung lines dissolve smoothly as playback moves on"),
    PROGRESSIVE_FADE("Progressive Fade", "Distance-based opacity gradient from active line");

    companion object {
        fun fromStoredName(raw: String?): LyricsBehaviorMode {
            if (raw == "SINGLE_LINE_FOCUS") return LINE_SCROLL
            return entries.firstOrNull { it.name == raw } ?: LINE_SCROLL
        }
    }
}

@Serializable
data class LyricsBehaviorConfig(
    val mode: LyricsBehaviorMode = LyricsBehaviorMode.LINE_SCROLL,
    val wordSweepEnabled: Boolean = false,
    val lineDisappearPast: Boolean = false,
    val progressiveLineFade: Boolean = true,
    val singleLineOnly: Boolean = false,
    val blurInactiveLines: Boolean = true,
) {
    /**
     * Applies a primary [LyricsBehaviorMode] preset while syncing its defining flags so
     * selecting a behavior immediately produces a clear, unmistakable change.
     */
    fun withMode(newMode: LyricsBehaviorMode): LyricsBehaviorConfig = when (newMode) {
        LyricsBehaviorMode.WORD_SWEEP -> copy(
            mode = newMode,
            wordSweepEnabled = true,
            lineDisappearPast = false,
            progressiveLineFade = true,
            singleLineOnly = false,
        )
        LyricsBehaviorMode.LINE_SCROLL -> copy(
            mode = newMode,
            wordSweepEnabled = false,
            lineDisappearPast = false,
            progressiveLineFade = false,
            singleLineOnly = false,
        )
        LyricsBehaviorMode.SMOOTH_FADE -> copy(
            mode = newMode,
            wordSweepEnabled = false,
            lineDisappearPast = false,
            progressiveLineFade = true,
            singleLineOnly = false,
        )
        LyricsBehaviorMode.LINE_DISAPPEAR -> copy(
            mode = newMode,
            lineDisappearPast = true,
            singleLineOnly = false,
        )
        LyricsBehaviorMode.PROGRESSIVE_FADE -> copy(
            mode = newMode,
            lineDisappearPast = false,
            progressiveLineFade = true,
            singleLineOnly = false,
        )
    }
}

/**
 * Visual framing look for the inline Mini-Lyrics pill in Player UIs.
 * Default is [SEAMLESS_BORDERLESS] (Apple-like clean floating text with zero chrome).
 */
enum class MiniLyricsStyle(
    val title: String,
    val badge: String,
    val subtitle: String,
) {
    SEAMLESS_BORDERLESS(
        title = "Seamless",
        badge = "Default",
        subtitle = "Clean Apple-like floating lyrics with no borders",
    ),
    BORDERED(
        title = "Bordered",
        badge = "Crisp",
        subtitle = "Hairline outline framing the lyric line",
    ),
    TRANSLUCENT_GLASS(
        title = "Translucent Glass",
        badge = "Glass",
        subtitle = "Subtle tinted translucent glass capsule",
    ),
    FROSTED_CARD(
        title = "Frosted Card",
        badge = "Soft",
        subtitle = "Soft matte pill surface with gentle contrast",
    ),
    ARTWORK_GRADIENT_PILL(
        title = "Artwork Gradient",
        badge = "Color",
        subtitle = "Pill softly tinted with the current track's artwork palette",
    ),
    ;

    companion object {
        fun fromStoredName(raw: String?): MiniLyricsStyle =
            entries.firstOrNull { it.name == raw } ?: SEAMLESS_BORDERLESS
    }
}

@Serializable
data class CustomLyricProvider(
    val id: String,
    val name: String,
    val baseUrl: String,
    val enabled: Boolean = true,
)

/**
 * Built-in lyric provider identifiers and user-facing labels.
 */
object BuiltInLyricProviders {
    const val LRCLIB = "lrclib"
    const val KARALYR = "karalyr"
    const val NETEASE = "netease"
    const val KUGOU = "kugou"
    const val QQ_MUSIC = "qqmusic"
    const val LYRICS_OVH = "lyrics_ovh"

    val DEFAULT_ORDER: List<String> = listOf(
        LRCLIB,
        NETEASE,
        KARALYR,
        KUGOU,
        QQ_MUSIC,
        LYRICS_OVH,
    )

    fun displayTitle(id: String): String = when (id) {
        LRCLIB -> "LRCLIB"
        KARALYR -> "Karalyr"
        NETEASE -> "NetEase Cloud"
        KUGOU -> "Kugou Lyrics"
        QQ_MUSIC -> "QQ Lyrics (Open)"
        LYRICS_OVH -> "Lyrics.ovh"
        else -> id
    }

    fun displaySubtitle(id: String): String = when (id) {
        LRCLIB -> "Open synced LRC & plain lyrics database"
        KARALYR -> "Community synced LRC + word timing"
        NETEASE -> "Synced CJK & global LRC catalog"
        KUGOU -> "Synced KRC/LRC catalog with strong CJK coverage"
        QQ_MUSIC -> "Open CJK & pop synced LRC mirror"
        LYRICS_OVH -> "Plain text lyrics fallback"
        else -> "Custom HTTP / LRCLIB-compatible endpoint"
    }
}

/**
 * Lightweight additive theme-style seam prepared for the upcoming Universal App Theme phase.
 * Defaults to [STANDARD], leaving both existing light and dark Material 3 palettes untouched.
 */
enum class AppThemeStyle(
    val title: String,
    val subtitle: String,
) {
    STANDARD(
        title = "Standard",
        subtitle = "Current Material 3 & XMB appearance",
    );

    companion object {
        fun fromStoredName(raw: String?): AppThemeStyle =
            entries.firstOrNull { it.name == raw } ?: STANDARD
    }
}
