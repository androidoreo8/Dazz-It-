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
        title = "Dazzle Scroll",
        badge = "",
        subtitle = "Blurred ambient mesh, bold left-aligned active lift & depth focus",
    ),
    APPLE_MUSIC_SIDE_BY_SIDE(
        title = "Dazzle Side-by-Side",
        badge = "",
        subtitle = "Full-height lyrics side-by-side with artwork, expanding top to bottom when controls fade",
    ),
    SPOTIFY(
        title = "Groove",
        badge = "",
        subtitle = "Matte dominant color card, crisp white active text & snappy scroll",
    ),
    YOUTUBE_MUSIC(
        title = "Editorial",
        badge = "",
        subtitle = "Compact lines with a quiet reading marker",
    ),
    KARAOKE_STAGE(
        title = "Karaoke Stage",
        badge = "",
        subtitle = "Centered theatrical display with two-tone sweep & next-line cue",
    ),
    CINEMA(
        title = "Cinema",
        badge = "",
        subtitle = "Lower-third film subtitle staging over atmospheric vignette",
    ),
    DUET("Duet", "", "Two tagged singers take opposite sides. Untagged tracks use Dazzle Scroll."),
    PAPER("Paper", "", "Warm ivory, book typography and quiet margins"),
    NOCTURNE("Nocturne", "", "Midnight gradient with a luminous current verse"),
    MINIMAL_SINGLE_LINE(
        title = "Minimal",
        badge = "",
        subtitle = "Single active line floating cleanly in center focus",
    ),
    CLASSIC_LEFT("Classic Left", "", "Steady left-aligned lines with gentle tracking"),
    CLASSIC_CENTERED("Classic Centered", "", "Centered lines with gentle tracking");

    val classic get() = this == CLASSIC_LEFT || this == CLASSIC_CENTERED

    companion object {
        val simplifiedEntries: List<LyricsWindowStyle> = entries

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
    LINE_DISAPPEAR("Line Disappear", "Sung lines dissolve smoothly as playback moves on"),
    PROGRESSIVE_FADE("Progressive Fade", "Smooth distance-based opacity cross-fade from active line");

    companion object {
        fun fromStoredName(raw: String?): LyricsBehaviorMode = entries.firstOrNull { it.name == raw } ?: LINE_SCROLL
    }
}

@Serializable
enum class MiniLyricLayout(val title: String) {
    FLOATING("Floating Caption"),
    NEXT("Next Cue"),
    ROMANIZED_STACK("Romanized Stack"),
    SPOTLIGHT("Mini Spotlight"),
    MINIMAL_LEFT("Minimal Caption · Left"),
    MINIMAL_CENTERED("Minimal Caption · Centered");

    val minimal get() = this == MINIMAL_LEFT || this == MINIMAL_CENTERED
}

@Serializable
data class LyricsBehaviorConfig(
    val mode: LyricsBehaviorMode = LyricsBehaviorMode.LINE_SCROLL,
    val wordSweepEnabled: Boolean = false,
    val lineDisappearPast: Boolean = false,
    val progressiveLineFade: Boolean = true,
    val singleLineOnly: Boolean = false,
    val blurInactiveLines: Boolean = true,
    val miniLayout: MiniLyricLayout = MiniLyricLayout.ROMANIZED_STACK,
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
        badge = "",
        subtitle = "Clean floating lyrics with no borders",
    ),
    BORDERED(
        title = "Bordered",
        badge = "",
        subtitle = "Hairline outline framing the lyric line",
    ),
    FROSTED_CARD(
        title = "Glass",
        badge = "",
        subtitle = "Translucent tinted pill surface with gentle contrast",
    ),
    ARTWORK_GRADIENT_PILL(
        title = "Artwork Gradient",
        badge = "",
        subtitle = "Pill softly tinted with the current track's artwork palette",
    ),
    ;

    companion object {
        fun fromStoredName(raw: String?): MiniLyricsStyle = entries.firstOrNull { it.name == raw } ?: SEAMLESS_BORDERLESS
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
        subtitle = "Classic Daxx appearance",
    );

    companion object {
        fun fromStoredName(raw: String?): AppThemeStyle =
            entries.firstOrNull { it.name == raw } ?: STANDARD
    }
}

internal val LyricsAnimationStyle.ownsLayout: Boolean
    get() = !isWordEffect && this != LyricsAnimationStyle.VINYL_SCROLL

internal fun LyricsWindowStyle.accepts(effect: LyricsAnimationStyle): Boolean = when (this) {
    LyricsWindowStyle.KARAOKE_STAGE -> effect == LyricsAnimationStyle.PLAIN_SWEEP || effect == LyricsAnimationStyle.SHIMMER_SWEEP
    LyricsWindowStyle.CLASSIC_LEFT, LyricsWindowStyle.CLASSIC_CENTERED,
    LyricsWindowStyle.YOUTUBE_MUSIC -> effect == LyricsAnimationStyle.VINYL_SCROLL
    LyricsWindowStyle.CINEMA -> effect == LyricsAnimationStyle.VINYL_SCROLL || effect == LyricsAnimationStyle.PLAIN_SWEEP
    else -> !effect.ownsLayout
}

internal fun LyricsWindowStyle.effectForSelection(current: LyricsAnimationStyle): LyricsAnimationStyle =
    when {
        accepts(current) -> current
        this == LyricsWindowStyle.KARAOKE_STAGE -> LyricsAnimationStyle.PLAIN_SWEEP
        else -> LyricsAnimationStyle.VINYL_SCROLL
    }

/** Apply legacy preferences at read time so opening Settings never rewrites saved styles. */
internal fun LyricsWindowStyle.displayEffect(
    stored: LyricsAnimationStyle,
    behavior: LyricsBehaviorConfig,
): LyricsAnimationStyle {
    if (stored.ownsLayout) return stored
    val mapped = when {
        stored == LyricsAnimationStyle.RISE_AND_GLOW -> LyricsAnimationStyle.APPLE_WORD_GLOW
        !stored.isWordEffect && (behavior.wordSweepEnabled || behavior.mode == LyricsBehaviorMode.WORD_SWEEP) ->
            LyricsAnimationStyle.PLAIN_SWEEP
        else -> stored
    }
    return effectForSelection(mapped)
}
