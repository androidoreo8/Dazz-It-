package app.dazzit.player.data

import kotlinx.serialization.Serializable

/**
 * Gradient / surface treatment overlaid over album artwork inside Library cards.
 */
enum class CardGradientStyle(val title: String) {
    DEFAULT("Default"),
    BLUR("Blur"),
    BLACK("Black"),
    WHITE("White"),
    PIXELATED("Pixelated"),
    FROSTED_GLASS("Frosted Glass"),
    LIQUID_GLASS("Liquid Glass"),
    ALBUM_COLOR("Album Color"),
}

/**
 * Independent artwork decode resolution per Library UI.
 */
enum class ArtResolution(
    val title: String,
    val maxDimPx: Int,
) {
    FAST("Fast", 140),
    BALANCED("Balanced", 280),
    CRISP("Crisp", 480),
    FULL("Full", 0);

    /** For a large card. More than this cannot be seen there and only costs memory and time. */
    val cardPx: Int get() = if (maxDimPx == 0) 1200 else maxDimPx
}

/**
 * Selectable Player UI layouts.
 */
enum class PlayerUiStyle(
    val title: String,
    val badge: String,
) {
    DEFAULT("Default", "Default"),
    APPLE_MUSIC("Dazzle", "Stage"),
    COVERFLOW("Flow", "Stage"),
    CASSETTE("Cassette Tape", "Analog"),
    VINYL("Vinyl Turntable", "Analog"),
    CD_PLAYER("CD Player", "Disc"),
    CD_TRAY("CD Tray", "Deck"),
    DAZU_OSU("dazu!", "Rhythm"),
    /** Retired Player UI. Stable ID kept so old saves, backups and share links still parse; never selectable. */
    DAZHU_GD("dazhu", "Dash"),
    SPECTRUM("Spectrum", "Visual"),
    ;

    val isMechanicalGateStyle: Boolean
        get() = this == VINYL || this == CASSETTE || this == CD_PLAYER || this == CD_TRAY

    fun mechanicalMiniplayerLeadInMs(): Long = when (this) {
        VINYL -> 360L
        CASSETTE -> 220L
        CD_PLAYER -> 240L
        CD_TRAY -> 280L
        else -> 0L
    }

    /** True for Player UIs that were removed from the app and must never be shown or routed. */
    val isRetired: Boolean
        get() = this == DAZHU_GD

    /** Maps a retired style to the designated fallback; live styles pass through unchanged. */
    fun selectableOrDefault(): PlayerUiStyle = if (isRetired) DEFAULT else this

    companion object {
        /** Player UIs the user can pick. Retired styles are excluded. */
        val selectable: List<PlayerUiStyle> = entries.filterNot { it.isRetired }

        /** Shown as buttons. CD Tray is a variation inside CD Player, with its own saved settings. */
        val buttons: List<PlayerUiStyle> = selectable - CD_TRAY

        fun fromStoredName(raw: String?): PlayerUiStyle {
            if (raw == "VINYL_EDGE") return VINYL
            return (entries.firstOrNull { it.name == raw } ?: DEFAULT).selectableOrDefault()
        }
    }
}

@Serializable
data class ArcLibraryConfig(
    val curvature: Float = 1.0f,
    val offsetXDp: Float = 0f,
    val offsetYDp: Float = 0f,
    val horizontalReach: Float = 1.0f,
    val verticalSpacing: Float = 1.0f,
    val cardScale: Float = 1.0f,
    val cardWidthDp: Float = 282f,
    val cardLengthDp: Float = 148f,
    val focusScale: Float = 1.08f,
    val focusDepthDp: Float = 14f,
    val swipeSensitivity: Float = 0.68f,
    val gradientStyle: CardGradientStyle = CardGradientStyle.DEFAULT,
    val artResolution: ArtResolution = ArtResolution.FULL,
    val showArcPath: Boolean = false,
    val showBackgroundGuideArcs: Boolean = false,
    val showGlow: Boolean = true,
) {
    fun clamped(): ArcLibraryConfig = copy(
        curvature = curvature.coerceIn(0.25f, 2.2f),
        offsetXDp = offsetXDp.coerceIn(-80f, 80f),
        offsetYDp = offsetYDp.coerceIn(-80f, 80f),
        horizontalReach = horizontalReach.coerceIn(0.45f, 1.85f),
        verticalSpacing = verticalSpacing.coerceIn(0.55f, 1.75f),
        cardScale = cardScale.coerceIn(0.65f, 1.45f),
        cardWidthDp = cardWidthDp.coerceIn(170f, 380f),
        cardLengthDp = cardLengthDp.coerceIn(80f, 250f),
        focusScale = focusScale.coerceIn(0.85f, 1.45f),
        focusDepthDp = focusDepthDp.coerceIn(0f, 36f),
        swipeSensitivity = swipeSensitivity.coerceIn(0.25f, 1.80f),
    )
}

@Serializable
data class CardDeckConfig(
    val cardWidthDp: Float = 284f,
    val cardHeightDp: Float = 392f,
    val stackLayers: Int = 8,
    val stackSpread: Float = 1.0f,
    val throwSensitivity: Float = 0.68f,
    val gradientStyle: CardGradientStyle = CardGradientStyle.DEFAULT,
    val artResolution: ArtResolution = ArtResolution.FULL,
    val showGlow: Boolean = true,
) {
    fun clamped(): CardDeckConfig = copy(
        cardWidthDp = cardWidthDp.coerceIn(180f, 360f),
        cardHeightDp = cardHeightDp.coerceIn(220f, 480f),
        stackLayers = stackLayers.coerceIn(1, 14),
        stackSpread = stackSpread.coerceIn(0.4f, 2.0f),
        throwSensitivity = throwSensitivity.coerceIn(0.25f, 1.80f),
    )
}

@Serializable
data class ClusterConfig(
    val nodeSizeDp: Float = 132f,
    val hexSpacing: Float = 1.0f,
    val zoomEnabled: Boolean = true,
    val minZoom: Float = 0.55f,
    val maxZoom: Float = 1.85f,
    val fisheyeStrength: Float = 1.0f,
    val swipeSensitivity: Float = 0.68f,
    val gradientStyle: CardGradientStyle = CardGradientStyle.DEFAULT,
    val artResolution: ArtResolution = ArtResolution.FULL,
    val showGlow: Boolean = true,
) {
    fun clamped(): ClusterConfig {
        val safeMin = minZoom.coerceIn(0.30f, 1.0f)
        val safeMax = maxZoom.coerceIn(maxOf(safeMin + 0.15f, 1.05f), 3.0f)
        return copy(
            nodeSizeDp = nodeSizeDp.coerceIn(72f, 190f),
            hexSpacing = hexSpacing.coerceIn(0.65f, 1.55f),
            minZoom = safeMin,
            maxZoom = safeMax,
            fisheyeStrength = fisheyeStrength.coerceIn(0f, 1.8f),
            swipeSensitivity = swipeSensitivity.coerceIn(0.25f, 1.80f),
        )
    }
}

@Serializable
data class DoorFlipConfig(
    val doorWidthDp: Float = 318f,
    val doorHeightDp: Float = 440f,
    val hallwayDepth: Int = 4,
    val doorWeight: Float = 1.0f,
    val continuousScroll: Boolean = true,
    val swipeSensitivity: Float = 0.68f,
    val cameraShake: Boolean = true,
    val shakeIntensity: Float = 1.0f,
    val gradientStyle: CardGradientStyle = CardGradientStyle.DEFAULT,
    val artResolution: ArtResolution = ArtResolution.FULL,
    val showHallwayLines: Boolean = true,
) {
    fun clamped(): DoorFlipConfig = copy(
        doorWidthDp = doorWidthDp.coerceIn(200f, 380f),
        doorHeightDp = doorHeightDp.coerceIn(260f, 520f),
        hallwayDepth = hallwayDepth.coerceIn(2, 7),
        doorWeight = doorWeight.coerceIn(0.5f, 2.0f),
        swipeSensitivity = swipeSensitivity.coerceIn(0.25f, 1.80f),
        shakeIntensity = shakeIntensity.coerceIn(0.2f, 2.0f),
    )
}

/**
 * Low-latency tactile UI sound presets for Library card navigation.
 * All built-in presets are authentic recordings (user Deck WAV + CC0 open library assets).
 */
enum class UiSoundPreset(
    val title: String,
    val badge: String,
) {
    DECK_CLICK("Deck Click", "Default"),
    ROTARY_CLICK("Rotary Click", "Dial"),
    TACTILE_SWITCH("Tactile Detent", "CC0"),
    XMB_CRYSTAL("Daxx Crystal", "CC0"),
    SNAP_TOGGLE("Snap Toggle", "CC0"),
    SOFT_PLUCK("Soft Pluck", "CC0"),
    CUSTOM("Custom File", "Imported"),
    ;

    companion object {
        fun fromStoredName(raw: String?): UiSoundPreset {
            return entries.firstOrNull { it.name == raw } ?: DECK_CLICK
        }
    }
}

/**
 * Output audio stream routing for Library and Player UI sound effects.
 */
enum class UiSoundOutputChannel(
    val title: String,
    val badge: String,
) {
    MEDIA("Media", "Media"),
    NOTIFICATION_SYSTEM("System", "System"),
    ;

    companion object {
        fun fromStoredName(raw: String?): UiSoundOutputChannel {
            return entries.firstOrNull { it.name == raw } ?: MEDIA
        }

        fun fromLibraryStoredName(raw: String?): UiSoundOutputChannel {
            return entries.firstOrNull { it.name == raw } ?: NOTIFICATION_SYSTEM
        }
    }
}

/**
 * Selectable lyrics animation presets for the Now Playing Canvas & synced lyrics stage.
 */
enum class LyricsAnimationStyle(
    val title: String,
    val badge: String,
    val isWordEffect: Boolean = false,
) {
    SPOTLIGHT("Spotlight", "Main"),
    VINYL_SCROLL("None", ""),
    BIG_WORDS("Kinetic Poster", "Phrase"),
    GHOSTLIGHT("Ghostlight", "Sweep"),
    APPLE_WORD_GLOW("Dazzle Flow", "Smooth", isWordEffect = true),
    RISE_AND_GLOW("Rise and glow", "Glow", isWordEffect = true),
    SHIMMER_SWEEP("Shimmer sweep", "Shimmer", isWordEffect = true),
    WORD_LIFT("Word lift", "Lift", isWordEffect = true),
    PLAIN_SWEEP("Plain sweep", "Sweep", isWordEffect = true),
    CUE_CARDS("Cue Cards", "Next"),
    TELETYPE("Teletype", "Type"),
    JAPANESE_KARAOKE("Karaoke", "Ball"),
    MELODY_KARAOKE("Rhythm Bars", "Timing"),
    ;

    companion object {
        fun fromStoredName(raw: String?): LyricsAnimationStyle {
            return when (raw) {
                "STAGE_OVERLAP" -> CUE_CARDS
                "TYPEWRITER_PULSE" -> TELETYPE
                "PER_LINE_LIFT", "GLOW_RISE", "PER_WORD_LIFT", "KARAOKE_WIPE" -> APPLE_WORD_GLOW
                else -> entries.firstOrNull { it.name == raw } ?: SPOTLIGHT
            }
        }
    }
}

enum class Wall3DOrientation(val title: String) {
    HORIZONTAL("Horizontal"),
    VERTICAL("Vertical"),
}

@Serializable
data class Wall3DConfig(
    val orientation: Wall3DOrientation = Wall3DOrientation.HORIZONTAL,
    val rows: Int = 3,
    val columns: Int = 6,
    val tileSizeDp: Float = 104f,
    val tileSpacing: Float = 1.28f,
    val minZoom: Float = 0.45f,
    val maxZoom: Float = 2.40f,
    val restingSkewDeg: Float = 0f,
    val skewIntensity: Float = 1.15f,
    val swipeSensitivity: Float = 0.68f,
    val cameraShake: Boolean = false,
    val shakeIntensity: Float = 0.85f,
    val showDetailsPanel: Boolean = true,
    val showFloorReflection: Boolean = true,
    val gradientStyle: CardGradientStyle = CardGradientStyle.DEFAULT,
    val artResolution: ArtResolution = ArtResolution.FULL,
) {
    fun clamped(): Wall3DConfig {
        val safeMin = minZoom.coerceIn(0.25f, 1.0f)
        val safeMax = maxZoom.coerceIn(maxOf(safeMin + 0.15f, 1.10f), 3.5f)
        return copy(
            rows = rows.coerceIn(1, 8),
            columns = columns.coerceIn(2, 12),
            tileSizeDp = tileSizeDp.coerceIn(56f, 148f),
            tileSpacing = tileSpacing.coerceIn(1.04f, 1.85f),
            minZoom = safeMin,
            maxZoom = safeMax,
            restingSkewDeg = restingSkewDeg.coerceIn(0f, 32f),
            skewIntensity = skewIntensity.coerceIn(0f, 1.8f),
            swipeSensitivity = swipeSensitivity.coerceIn(0.25f, 1.80f),
            shakeIntensity = shakeIntensity.coerceIn(0.2f, 2.0f),
        )
    }
}

/** Looks of the Flow library theme (stored as `COVER_FLOW`). */
@Serializable
enum class FlowVariant(val title: String) {
    COVERS("Covers"),
    DISCS("Discs"),
}

@Serializable
enum class FlowDiscFinish(val title: String) {
    OPAQUE("Solid"),
    TRANSLUCENT("Tinted"),
}

@Serializable
data class CoverFlowConfig(
    val coverSizeDp: Float = 244f,
    val sideTiltDeg: Float = 54f,
    val sideSpacing: Float = 1.0f,
    val swipeSensitivity: Float = 0.68f,
    val reflectionAlpha: Float = 0.34f,
    val showReflection: Boolean = true,
    val showTrackMetadata: Boolean = true,
    val gradientStyle: CardGradientStyle = CardGradientStyle.DEFAULT,
    val artResolution: ArtResolution = ArtResolution.FULL,
    val showGlow: Boolean = true,
    val variant: FlowVariant = FlowVariant.COVERS,
    val discFinish: FlowDiscFinish = FlowDiscFinish.OPAQUE,
    val translucentMatchesArtwork: Boolean = true,
) {
    fun clamped(): CoverFlowConfig = copy(
        coverSizeDp = coverSizeDp.coerceIn(120f, 340f),
        sideTiltDeg = sideTiltDeg.coerceIn(20f, 75f),
        sideSpacing = sideSpacing.coerceIn(0.65f, 1.55f),
        swipeSensitivity = swipeSensitivity.coerceIn(0.25f, 1.80f),
        reflectionAlpha = reflectionAlpha.coerceIn(0f, 0.70f),
    )
}

/**
 * Expanded Sort-By modes available via long-pressing the Library Sort button.
 * Short tap continues to toggle ascending/descending order cleanly.
 */
enum class LibrarySortBy(
    val title: String,
    val subtitle: String,
) {
    TITLE("Title", "Alphabetical"),
    ARTIST("Artist", "Group and order by artist name"),
    ALBUM("Album", "Order by album title"),
    DATE_ADDED("Date Added", "Newest or oldest additions first"),
    DURATION("Duration", "Shortest or longest runtime"),
    SAMPLE_RATE("Sample Rate", "Hi-Res kHz rate order"),
    BITRATE("Bitrate", "Audio kbps throughput"),
    CODEC("Codec", "Format family (FLAC, DSD, ALAC, WAV...)"),
    TRACK_COUNT("Track Count", "Size of album, artist, or playlist"),
    PLAY_COUNT("Play Count", "Local + duplicate-merged plays"),
    ;

    companion object {
        fun fromStoredName(raw: String?): LibrarySortBy =
            entries.firstOrNull { it.name == raw } ?: TITLE
    }
}

/**
 * Sorting choices for Album Detail, Artist Detail, and Search Results pages.
 * Play Count uses silent tracking data without surfacing play-count badges or albums.
 */
enum class DetailSortOption(
    val title: String,
    val badge: String,
) {
    RELEVANCE("Relevance", "Match"),
    ALPHABET("Alphabet", "A–Z"),
    DATE_ADDED("Date Added", "Recent"),
    YEAR("Year", "Release"),
    PLAY_COUNT("Play Count", "Silent"),
    ;

    companion object {
        fun fromStoredName(raw: String?): DetailSortOption =
            entries.firstOrNull { it.name == raw } ?: ALPHABET
    }
}

/**
 * Source filter chips used on Library sections when Mixed or Online mode is active.
 */
enum class LibrarySourceFilter(val title: String) {
    ALL("All"),
    LOCAL("Local"),
    YOUTUBE("YouTube"),
    SPOTIFY("Spotify"),
    ;

    companion object {
        fun fromStoredName(raw: String?): LibrarySourceFilter =
            entries.firstOrNull { it.name == raw } ?: ALL
    }
}
