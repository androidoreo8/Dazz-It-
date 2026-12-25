package app.dazzit.player.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class BackupSection(val label: String) {
    LISTENING_HISTORY("Listening History"),
    APP_DATA("App Data"),
    SETTINGS("Settings"),
    PLAYLISTS("Playlists"),
    EQUALIZER_SETTINGS("Equalizer Settings"),
    THEMES("Themes"),
}

@Serializable
data class BackupSettingsSnapshot(
    val deepPerformanceMode: Boolean = false,
    val seamlessQualityUpgradeEnabled: Boolean = false,
    val directSourceStreamEnabled: Boolean = false,
    val smartLyricSyncEnabled: Boolean = false,
    val smartLyricEnabledModels: List<String> = emptyList(),
    val displayRefreshRateTarget: String = "AUTO",
    val githubUpdaterRepoSlug: String = "",
    val widditDisplayName: String = "",
)

@Serializable
data class BackupThemeSnapshot(
    val activeThemePackName: String? = null,
    val themePackJson: String? = null,
)

@Serializable
data class BackupEqualizerSnapshot(
    val eqEnabled: Boolean = false,
    val eqPresetJson: String = "",
)

@Serializable
data class BackupBundle(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
    val appVersion: String = "",
    val includedSections: List<String> = emptyList(),
    val listeningHistoryJson: String? = null,
    val appDataJson: String? = null,
    val settings: BackupSettingsSnapshot? = null,
    val playlistsJson: String? = null,
    val equalizer: BackupEqualizerSnapshot? = null,
    val themes: BackupThemeSnapshot? = null,
    val pinnedArtistsJson: String? = null,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class BackupRestoreSummary(
    val restoredSections: List<BackupSection>,
    val skippedSections: List<BackupSection>,
)

/**
 * Encodes and selectively restores a single portable JSON backup file chosen through
 * Android's zero-permission SAF document picker (`CreateDocument` / `OpenDocument`).
 */
object BackupBundleCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(
        selectedSections: Set<BackupSection>,
        appVersion: String,
        listeningHistoryJson: String? = null,
        appDataJson: String? = null,
        settings: BackupSettingsSnapshot? = null,
        playlistsJson: String? = null,
        equalizer: BackupEqualizerSnapshot? = null,
        themes: BackupThemeSnapshot? = null,
        pinnedArtistsJson: String? = null,
    ): String {
        val bundle = BackupBundle(
            schemaVersion = BackupBundle.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = System.currentTimeMillis(),
            appVersion = appVersion,
            includedSections = selectedSections.map { it.name }.sorted(),
            listeningHistoryJson = if (BackupSection.LISTENING_HISTORY in selectedSections) listeningHistoryJson else null,
            appDataJson = if (BackupSection.APP_DATA in selectedSections) appDataJson else null,
            settings = if (BackupSection.SETTINGS in selectedSections) settings else null,
            playlistsJson = if (BackupSection.PLAYLISTS in selectedSections) playlistsJson else null,
            equalizer = if (BackupSection.EQUALIZER_SETTINGS in selectedSections) equalizer else null,
            themes = if (BackupSection.THEMES in selectedSections) themes else null,
            pinnedArtistsJson = if (BackupSection.APP_DATA in selectedSections) pinnedArtistsJson else null,
        )
        return json.encodeToString(bundle)
    }

    fun decode(rawJson: String): Result<BackupBundle> = runCatching {
        require(rawJson.isNotBlank()) { "Selected backup file is empty." }
        val bundle = json.decodeFromString<BackupBundle>(rawJson)
        require(bundle.schemaVersion >= 1) { "Unsupported backup schema version." }
        bundle
    }

    fun availableSections(bundle: BackupBundle): Set<BackupSection> = buildSet {
        if (!bundle.listeningHistoryJson.isNullOrBlank()) add(BackupSection.LISTENING_HISTORY)
        if (!bundle.appDataJson.isNullOrBlank()) add(BackupSection.APP_DATA)
        if (bundle.settings != null) add(BackupSection.SETTINGS)
        if (!bundle.playlistsJson.isNullOrBlank()) add(BackupSection.PLAYLISTS)
        if (bundle.equalizer != null) add(BackupSection.EQUALIZER_SETTINGS)
        if (bundle.themes != null) add(BackupSection.THEMES)
    }

    fun summarizeRestore(
        bundle: BackupBundle,
        requested: Set<BackupSection>,
    ): BackupRestoreSummary {
        val present = availableSections(bundle)
        val restored = requested.filter { it in present }.sortedBy { it.ordinal }
        val skipped = requested.filter { it !in present }.sortedBy { it.ordinal }
        return BackupRestoreSummary(restoredSections = restored, skippedSections = skipped)
    }
}
