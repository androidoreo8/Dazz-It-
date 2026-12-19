package app.dazzit.player.data

import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.XmbGradientVariant
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Strictly declarative, Play-Policy-compliant JSON Theme / Layout Pack schema.
 *
 * Only scalar appearance, layout preset, typography scale, player variation, artwork color mode,
 * and dock ordering fields are permitted. Executable code, URLs, or dynamic binaries are rejected.
 */
@Serializable
data class DeclarativeThemePack(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val name: String,
    val author: String = "",
    val description: String = "",
    // App chrome & theme
    val darkTheme: Boolean = true,
    val xmbColorTheme: String = XmbColorTheme.DEFAULT.name,
    val xmbGradientVariant: String = XmbGradientVariant.PS3_SILK_HORIZON.name,
    val appUiShell: String = AppUiShell.XROSS_MEDIA_BAR.name,
    // Library layout
    val libraryTheme: String = LibraryTheme.DEFAULT.name,
    val defaultLibraryStyle: String = DefaultLibraryStyle.RIGHT_ARC.name,
    // Player layout & styling
    val playerUiStyle: String = PlayerUiStyle.DEFAULT.name,
    val playerElementColorStyle: String = PlayerElementColorStyle.DEFAULT.name,
    val playerBackgroundStyle: String = PlayerBackgroundStyle.DEFAULT.name,
    val seekbarStyle: String = SeekbarStyle.CENTERED_WAVE.name,
    val playerDockActionIds: List<String> = PlayerDockAction.DEFAULT_IDS,
    // Optional player variation hints
    val vinylDeckVariation: String = VinylDeckVariation.STANDARD.name,
    val cassetteDeckLayout: String = CassetteDeckLayout.CLASSIC_DECK.name,
    // Lyrics look & typography scale
    val lyricsWindowStyle: String = LyricsWindowStyle.APPLE_MUSIC.name,
    val miniLyricsStyle: String = MiniLyricsStyle.SEAMLESS_BORDERLESS.name,
    val lyricsAnimationStyle: String = LyricsAnimationStyle.VINYL_SCROLL.name,
    val lyricsFontScale: Float = 1.0f,
    // Motion preference
    val animationSpeed: Float = 1.0f,
) {
    fun summary(): String = buildString {
        append(name.trim().ifBlank { "Untitled Theme" })
        if (author.isNotBlank()) append(" by ${author.trim()}")
        append(" · Player: ${PlayerUiStyle.fromStoredName(playerUiStyle).title}")
        append(" · Library: ${LibraryTheme.fromStoredName(libraryTheme).title}")
        append(" · BG: ${PlayerBackgroundStyle.fromStoredName(playerBackgroundStyle).title}")
        append(" · Controls: ${PlayerElementColorStyle.fromStoredName(playerElementColorStyle).title}")
        append(" · Dock: ${PlayerDockAction.normalizeDockIds(playerDockActionIds).size} actions")
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val MAX_JSON_BYTES = 64 * 1024

        private val ThemeJson = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }

        private val ForbiddenPatterns = listOf(
            ".dex",
            ".jar",
            ".so\"",
            "classloader",
            "dexclassloader",
            "javascript:",
            "<script",
        )

        fun fromCurrentSettings(
            settings: UserSettings,
            name: String = "My Dazz It! Pack",
            author: String = "Local Export",
        ): DeclarativeThemePack = DeclarativeThemePack(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            name = name.trim().take(48).ifBlank { "My Dazz It! Pack" },
            author = author.trim().take(40),
            darkTheme = settings.darkTheme,
            xmbColorTheme = settings.xmbColorTheme.name,
            xmbGradientVariant = settings.xmbGradientVariant.name,
            appUiShell = settings.appUiShell.name,
            libraryTheme = settings.libraryTheme.name,
            defaultLibraryStyle = settings.defaultLibraryStyle.name,
            playerUiStyle = settings.playerUiStyle.name,
            playerElementColorStyle = settings.playerElementColorStyle.name,
            playerBackgroundStyle = settings.playerBackgroundStyle.name,
            seekbarStyle = settings.seekbarStyle.name,
            playerDockActionIds = PlayerDockAction.normalizeDockIds(settings.playerDockActionIds),
            vinylDeckVariation = settings.vinylPlayerConfig.deckVariation.name,
            cassetteDeckLayout = settings.cassettePlayerConfig.deckLayout.name,
            lyricsWindowStyle = settings.lyricsWindowStyle.name,
            miniLyricsStyle = settings.miniLyricsStyle.name,
            lyricsAnimationStyle = settings.lyricsAnimationStyle.name,
            lyricsFontScale = settings.lyricsFontScale.coerceIn(0.80f, 1.50f),
            animationSpeed = settings.animationSpeed.coerceIn(0.4f, 2.0f),
        )

        fun exportJson(pack: DeclarativeThemePack): String = ThemeJson.encodeToString(pack)

        fun parseAndValidate(rawJson: String): Result<DeclarativeThemePack> {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("Theme JSON is empty."))
            }
            if (trimmed.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES) {
                return Result.failure(IllegalArgumentException("Theme pack exceeds 64 KB size limit."))
            }
            val lower = trimmed.lowercase()
            if (ForbiddenPatterns.any { lower.contains(it) }) {
                return Result.failure(IllegalArgumentException("Rejected: executable or script content is not allowed in declarative theme packs."))
            }
            val decoded = runCatching { ThemeJson.decodeFromString<DeclarativeThemePack>(trimmed) }
                .getOrElse { err ->
                    return Result.failure(IllegalArgumentException("Invalid theme JSON: ${err.message ?: "parse error"}"))
                }
            if (decoded.schemaVersion < 1 || decoded.schemaVersion > CURRENT_SCHEMA_VERSION) {
                return Result.failure(IllegalArgumentException("Unsupported schemaVersion ${decoded.schemaVersion}. Expected 1."))
            }
            if (decoded.name.isBlank()) {
                return Result.failure(IllegalArgumentException("Theme pack requires a non-empty 'name'."))
            }
            val sanitized = decoded.copy(
                name = decoded.name.trim().take(48),
                author = decoded.author.trim().take(40),
                description = decoded.description.trim().take(160),
                playerDockActionIds = PlayerDockAction.normalizeDockIds(decoded.playerDockActionIds),
                lyricsFontScale = decoded.lyricsFontScale.coerceIn(0.80f, 1.50f),
                animationSpeed = decoded.animationSpeed.coerceIn(0.4f, 2.0f),
                playerUiStyle = PlayerUiStyle.fromStoredName(decoded.playerUiStyle).name,
                libraryTheme = LibraryTheme.fromStoredName(decoded.libraryTheme).name,
                defaultLibraryStyle = DefaultLibraryStyle.fromStoredName(decoded.defaultLibraryStyle).name,
                playerElementColorStyle = PlayerElementColorStyle.fromStoredName(decoded.playerElementColorStyle).name,
                playerBackgroundStyle = PlayerBackgroundStyle.fromStoredName(decoded.playerBackgroundStyle).name,
                miniLyricsStyle = MiniLyricsStyle.fromStoredName(decoded.miniLyricsStyle).name,
                lyricsWindowStyle = LyricsWindowStyle.fromStoredName(decoded.lyricsWindowStyle).name,
                lyricsAnimationStyle = LyricsAnimationStyle.fromStoredName(decoded.lyricsAnimationStyle).name,
                xmbColorTheme = XmbColorTheme.fromStoredName(decoded.xmbColorTheme).name,
                xmbGradientVariant = XmbGradientVariant.fromStoredName(decoded.xmbGradientVariant).name,
                appUiShell = AppUiShell.fromStoredName(decoded.appUiShell).name,
            )
            return Result.success(sanitized)
        }
    }
}
