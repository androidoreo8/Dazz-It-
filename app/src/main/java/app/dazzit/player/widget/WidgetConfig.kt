package app.dazzit.player.widget

import app.dazzit.player.data.CassetteDeckLayout
import app.dazzit.player.data.DazzleArtworkStyle
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.WoodFinishConfig
import app.dazzit.player.data.WoodGrain
import app.dazzit.player.data.WoodSpecies
import app.dazzit.player.data.WoodTint
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class WidgetKind(val title: String, val note: String) {
    PLAYER("Now Playing", "Song, artwork and controls"),
    LIBRARY("Library", "Covers that play or open"),
    CONTROLS("Controls", "Any buttons, any order"),
    STATS("Dazz Wazz It", "Your listening"),
    HOME("Home", "Song and quick jumps"),
    TRIP("Rive", "Song, time left and Rive"),
}

enum class WidgetFace(val title: String) {
    WHEEL("Wheel"),
    DAZZLE("Dazzle"),
    DAZZLE_FLOW("Dazzle Flow"),
    FLOW("Flow"),
    CASSETTE("Cassette"),
    PORTABLE("Portable"),
    VINYL("Vinyl"),
    CD("CD"),
    OPEN_REEL("Open Reel"),
    SPECTRUM("Spectrum"),
    CARD("Card"),
    MINIMAL("Minimal"),
}

enum class WidgetAccent(val title: String) { ARTWORK("Artwork"), APP_THEME("App theme"), CUSTOM("Custom") }

enum class WidgetBackdrop(val title: String) {
    SURFACE("Surface"),
    ARTWORK("Artwork"),
    BLURRED("Blurred"),
    NONE("None"),
}

enum class WidgetTone(val title: String) { AUTO("Auto"), DARK("Dark"), LIGHT("Light") }

enum class WidgetAlign(val title: String) { START("Left"), CENTER("Center"), END("Right") }

enum class WidgetArtShape(val title: String) { ROUNDED("Rounded"), SQUARE("Square"), CIRCLE("Circle") }

enum class WidgetLibraryLook(val title: String) {
    COVERS("Covers"),
    FLOW("Cover Flow"),
    STACK("Card stack"),
    ARC("Arc"),
    GRID("Grid"),
    LIST("List"),
}

enum class WidgetSource(val title: String) {
    RECENT("Recently played"),
    ADDED("Recently added"),
    MOST_PLAYED("Most played"),
    SPEED_DIAL("Speed Dial"),
    PLAYLIST("Playlist"),
    ARTISTS("Album artists"),
}

enum class WidgetTap(val title: String) { PLAY("Play"), OPEN("Open") }

enum class WidgetControls(val title: String) { BUTTONS("Buttons"), VOLUME("Volume") }

enum class WidgetStats(val title: String) { GAUGE("Gauge"), TILES("Tiles") }

/** Everything a widget can be asked to do. The id is what gets saved. */
enum class WidgetButton(val id: String, val title: String) {
    PREVIOUS("previous", "Previous"),
    PLAY("play", "Play"),
    NEXT("next", "Next"),
    MODE("mode", "Shuffle and repeat"),
    LIKE("like", "Like"),
    QUEUE("queue", "Queue"),
    LYRICS("lyrics", "Lyrics"),
    VOLUME_DOWN("volume_down", "Volume down"),
    VOLUME_UP("volume_up", "Volume up"),
    MUTE("mute", "Mute"),
    SEARCH("search", "Search"),
    RADIO("radio", "Radio"),
    SMART_DJ("smart_dj", "Smart DJ"),
    OUTPUT("output", "Output"),
    LIBRARY("library", "Library"),
    RECAP("recap", "Dazz Wazz It"),
    RIVE("rive", "Rive playlists"),
    ;

    companion object {
        fun byId(id: String): WidgetButton? = entries.firstOrNull { it.id == id }
    }
}

/**
 * How one placed widget looks and behaves. Every widget keeps its own copy, so nothing here follows
 * the app's settings unless [accent] asks for the app theme.
 */
@Serializable
data class WidgetConfig(
    val face: WidgetFace = WidgetFace.VINYL,
    val finish: SurfaceFinish = SurfaceFinish.LIQUID,
    val woodSpecies: WoodSpecies = WoodSpecies.WALNUT,
    val woodGrain: WoodGrain = WoodGrain.MEDIUM,
    val woodTint: WoodTint = WoodTint.NATURAL,
    val accent: WidgetAccent = WidgetAccent.ARTWORK,
    val accentArgb: Long = 0xFF7FD1E8L,
    val backdrop: WidgetBackdrop = WidgetBackdrop.SURFACE,
    val opacity: Float = 0.92f,
    val cornerDp: Int = 26,
    val paddingDp: Int = 12,
    val tone: WidgetTone = WidgetTone.DARK,
    val textScale: Float = 1f,
    val showTitle: Boolean = true,
    val showArtist: Boolean = true,
    val showAlbum: Boolean = false,
    val showTime: Boolean = false,
    val showFileType: Boolean = false,
    val align: WidgetAlign = WidgetAlign.START,
    val buttons: List<String> = PLAYER_BUTTONS,
    val buttonScale: Float = 1f,
    val artShape: WidgetArtShape = WidgetArtShape.ROUNDED,
    val artScale: Float = 1f,
    val showProgress: Boolean = true,
    val progress: SeekbarStyle = SeekbarStyle.DAZZLE,
    val library: WidgetLibraryLook = WidgetLibraryLook.COVERS,
    val source: WidgetSource = WidgetSource.RECENT,
    val playlistId: String = "",
    val playlistName: String = "",
    val tap: WidgetTap = WidgetTap.PLAY,
    val controls: WidgetControls = WidgetControls.BUTTONS,
    val stats: WidgetStats = WidgetStats.GAUGE,
) {
    val wood: WoodFinishConfig get() = WoodFinishConfig(woodSpecies, woodGrain, woodTint)

    fun actions(): List<WidgetButton> = buttons.mapNotNull(WidgetButton::byId).distinct()

    fun clamped(): WidgetConfig = copy(
        accentArgb = accentArgb or 0xFF000000L,
        opacity = opacity.finiteOr(0.92f).coerceIn(0.1f, 1f),
        cornerDp = cornerDp.coerceIn(0, 48),
        paddingDp = paddingDp.coerceIn(4, 28),
        textScale = textScale.finiteOr(1f).coerceIn(0.8f, 1.5f),
        buttonScale = buttonScale.finiteOr(1f).coerceIn(0.75f, 1.35f),
        artScale = artScale.finiteOr(1f).coerceIn(0.6f, 1.2f),
        buttons = buttons.filter { WidgetButton.byId(it) != null }.distinct().take(MAX_WIDGET_BUTTONS),
        playlistId = playlistId.take(200),
        playlistName = playlistName.take(120),
    )
}

internal const val MAX_WIDGET_BUTTONS = 8

internal val PLAYER_BUTTONS = listOf("previous", "play", "next")

private fun Float.finiteOr(fallback: Float) = if (isFinite()) this else fallback

/** A saved look that can be put on another widget. */
@Serializable
data class WidgetPreset(val name: String, val kind: WidgetKind, val config: WidgetConfig)

internal object WidgetConfigs {
    // An option from a newer version falls back to its default instead of losing the whole look.
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    fun default(kind: WidgetKind): WidgetConfig = when (kind) {
        WidgetKind.PLAYER -> WidgetConfig(backdrop = WidgetBackdrop.BLURRED)
        WidgetKind.LIBRARY -> WidgetConfig(showProgress = false)
        WidgetKind.CONTROLS -> WidgetConfig(
            buttons = listOf("previous", "play", "next", "mode", "like"),
            showTitle = false,
            showArtist = false,
            showProgress = false,
        )
        WidgetKind.STATS -> WidgetConfig(accent = WidgetAccent.APP_THEME, showProgress = false)
        WidgetKind.HOME -> WidgetConfig(
            face = WidgetFace.DAZZLE,
            buttons = listOf("play", "library", "search", "recap"),
            showProgress = false,
        )
        WidgetKind.TRIP -> WidgetConfig(
            face = WidgetFace.CARD,
            buttons = listOf("play", "next", "rive"),
            showTime = true,
            progress = SeekbarStyle.GROOVE,
        )
    }

    /** What a volume widget placed before this version turns into. */
    val oldVolume: WidgetConfig = default(WidgetKind.CONTROLS).copy(controls = WidgetControls.VOLUME)

    fun encode(config: WidgetConfig): String = json.encodeToString(config.clamped())

    fun decode(text: String?): WidgetConfig? {
        if (text.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<WidgetConfig>(text).clamped() }.getOrNull()
    }

    fun encodePresets(presets: List<WidgetPreset>): String = json.encodeToString(presets)

    fun decodePresets(text: String?): List<WidgetPreset> {
        if (text.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<WidgetPreset>>(text) }.getOrDefault(emptyList())
            .map { it.copy(config = it.config.clamped()) }
    }

    /** A name is used once per kind of widget; saving it again replaces the look. */
    fun withPreset(presets: List<WidgetPreset>, preset: WidgetPreset): List<WidgetPreset> {
        val name = preset.name.trim().take(40)
        if (name.isEmpty()) return presets
        val clean = preset.copy(name = name, config = preset.config.clamped())
        val at = presets.indexOfFirst { it.kind == clean.kind && it.name.equals(name, ignoreCase = true) }
        return if (at >= 0) presets.toMutableList().also { it[at] = clean } else (presets + clean).takeLast(40)
    }

    /** The whole look on the same kind of widget; only colours, surface and sizes on another kind. */
    fun applyPreset(preset: WidgetPreset, kind: WidgetKind, current: WidgetConfig): WidgetConfig {
        if (preset.kind == kind) return preset.config
        return withStyle(current, preset.config)
    }

    private fun withStyle(onto: WidgetConfig, from: WidgetConfig) = onto.copy(
        finish = from.finish,
        woodSpecies = from.woodSpecies,
        woodGrain = from.woodGrain,
        woodTint = from.woodTint,
        accent = from.accent,
        accentArgb = from.accentArgb,
        backdrop = from.backdrop,
        opacity = from.opacity,
        cornerDp = from.cornerDp,
        paddingDp = from.paddingDp,
        tone = from.tone,
        textScale = from.textScale,
        align = from.align,
        buttonScale = from.buttonScale,
        artShape = from.artShape,
        artScale = from.artScale,
        progress = from.progress,
    )

    /** Copies the look the app has right now. The widget keeps it when the app changes later. */
    fun matchApp(config: WidgetConfig, settings: UserSettings): WidgetConfig = config.copy(
        face = faceFor(
            settings.playerUiStyle,
            settings.cassettePlayerConfig.deckLayout,
            settings.appleMusicPlayerConfig.artworkStyle,
        ),
        finish = settings.surfaceFinish,
        woodSpecies = settings.woodSpecies,
        woodGrain = settings.woodGrain,
        woodTint = settings.woodTint,
        accent = WidgetAccent.APP_THEME,
        backdrop = WidgetBackdrop.SURFACE,
        tone = if (settings.darkTheme) WidgetTone.DARK else WidgetTone.LIGHT,
        progress = settings.seekbarStyle,
    )

    fun faceFor(style: PlayerUiStyle, deck: CassetteDeckLayout, dazzle: DazzleArtworkStyle): WidgetFace = when (style) {
        PlayerUiStyle.APPLE_MUSIC ->
            if (dazzle == DazzleArtworkStyle.FLOW) WidgetFace.DAZZLE_FLOW else WidgetFace.DAZZLE
        PlayerUiStyle.COVERFLOW -> WidgetFace.FLOW
        PlayerUiStyle.CASSETTE -> when (deck) {
            CassetteDeckLayout.CLASSIC_DECK -> WidgetFace.CASSETTE
            CassetteDeckLayout.PORTABLE_WALKMAN -> WidgetFace.PORTABLE
            CassetteDeckLayout.OPEN_REEL -> WidgetFace.OPEN_REEL
        }
        PlayerUiStyle.VINYL -> WidgetFace.VINYL
        PlayerUiStyle.CD_PLAYER, PlayerUiStyle.CD_TRAY -> WidgetFace.CD
        PlayerUiStyle.SPECTRUM -> WidgetFace.SPECTRUM
        else -> WidgetFace.WHEEL
    }
}
