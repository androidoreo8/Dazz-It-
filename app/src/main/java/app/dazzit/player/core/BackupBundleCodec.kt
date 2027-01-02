package app.dazzit.player.core

import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.LinkedTrack
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.SpeedDialState
import app.dazzit.player.stream.server.ServerLinks
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class BackupSection(val label: String) {
    LISTENING_HISTORY("Listening history"),
    APP_DATA("App data"),
    SETTINGS("Settings"),
    PLAYLISTS("Playlists"),
    EQUALIZER_SETTINGS("Equalizer"),
    THEMES("Themes"),
}

// Only schema 1 used these eight preferences.
@Serializable
data class BackupSettingsSnapshot(
    val deepPerformanceMode: Boolean? = null,
    val seamlessQualityUpgradeEnabled: Boolean? = null,
    val directSourceStreamEnabled: Boolean? = null,
    val smartLyricSyncEnabled: Boolean? = null,
    val smartLyricEnabledModels: List<String>? = null,
    val displayRefreshRateTarget: String? = null,
    val githubUpdaterRepoSlug: String? = null,
    val widditDisplayName: String? = null,
)

@Serializable
data class BackupThemeSnapshot(
    val activeThemePackName: String? = null,
    val themePackJson: String? = null,
)

@Serializable
data class BackupPreference(val type: String, val value: String)

@Serializable
data class BackupEqualizerSnapshot(
    val enabled: Boolean,
    val presetJson: String,
    val profiles: Map<String, String>,
    val bindings: Map<String, String>,
    val preferences: Map<String, BackupPreference>,
    val easy: EasyEqState,
    val speaker: SpeakerEqProfileState,
    // Optional for older backups. Saved listening presets (name -> share code).
    val listeningPresets: Map<String, String> = emptyMap(),
)

@Serializable
data class BackupAppData(
    val artists: Set<String>,
    val speedDial: SpeedDialState,
    val likedTrackIds: Set<String>,
    val starRatings: Map<String, Float> = emptyMap(),
)

@Serializable
data class BackupBundle(
    val schemaVersion: Int,
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
    val appVersion: String = "",
    val includedSections: List<String> = emptyList(),
    val history: ListeningStatsData? = null,
    val appData: BackupAppData? = null,
    val preferences: Map<String, BackupPreference>? = null,
    val playlists: List<CustomPlaylist>? = null,
    val linkedTracks: List<LinkedTrack> = emptyList(),
    val eq: BackupEqualizerSnapshot? = null,
    val themes: BackupThemeSnapshot? = null,
    // The other schema 1 fields were display strings or counts. Never import them.
    val settings: BackupSettingsSnapshot? = null,
    val pinnedArtistsJson: String? = null,
    // Optional for older backups. Only the listening history section may consume it.
    val historyProfile: String? = null,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
    }
}

data class BackupRestoreSummary(
    val restoredSections: List<BackupSection>,
    val skippedSections: List<BackupSection>,
    val failedSections: List<BackupSection>,
    val legacy: Boolean,
    val unusedSections: List<BackupSection> = emptyList(),
    val hasServerReferences: Boolean = false,
    val missingQuickAdd: Boolean = false,
    val missingPlaylistPins: Int = 0,
) {
    fun message(): String = buildList {
        if (restoredSections.isNotEmpty()) add("Restored: " + restoredSections.joinToString { section ->
            when {
                legacy && section == BackupSection.APP_DATA -> "Pinned artists"
                legacy && section == BackupSection.SETTINGS -> "Legacy settings"
                else -> section.label
            }
        })
        if (skippedSections.isNotEmpty()) add("Not in file: " + skippedSections.joinToString { it.label })
        if (unusedSections.isNotEmpty()) add("Nothing to import: " + unusedSections.joinToString { it.label })
        if (missingQuickAdd) add("Quick Add unchanged. Playlist missing.")
        if (missingPlaylistPins > 0) add("$missingPlaylistPins pinned playlists missing")
        if (hasServerReferences) add("After changing apps, add server songs again to play them.")
        if (failedSections.isNotEmpty()) add("Failed: " + failedSections.joinToString { it.label })
    }.joinToString("\n")
}

/**
 * Encodes and selectively restores a single portable JSON backup file chosen through
 * Android's zero-permission SAF document picker (`CreateDocument` / `OpenDocument`).
 */
object BackupBundleCodec {
    const val MAX_BYTES = 8 * 1024 * 1024
    private const val TOO_LARGE = "Backup exceeds 8 MB."
    private val privateLink = Regex("""(?i)://[^\s/"<>]*@|[?&](?:cookie|session|credential|secret|auth|signature|sig|x-amz-signature|x-goog-signature)=""")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun read(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(count > 0 && bytes.size() + count <= MAX_BYTES) { TOO_LARGE }
            bytes.write(buffer, 0, count)
        }
        return bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
    }

    internal fun hasPrivateLink(text: String): Boolean =
        privateLink.containsMatchIn(text) || ServerLinks.redact(text) != text

    fun encode(bundle: BackupBundle): String {
        val raw = json.encodeToString(bundle)
        require(raw.length <= MAX_BYTES && raw.toByteArray().size <= MAX_BYTES) { TOO_LARGE }
        // Also guard legacy track references and metadata containing signed server links.
        require(!hasPrivateLink(raw)) {
            "Remove private links before exporting."
        }
        checkStructure(raw)
        return raw
    }

    // Limit both nesting and collection expansion before allocating the decoded object graph.
    internal fun checkStructure(text: String) {
        var depth = 0
        var separators = 0
        var quoted = false
        var escaped = false
        for (c in text) {
            when {
                escaped -> escaped = false
                quoted && c == '\\' -> escaped = true
                c == '"' -> quoted = !quoted
                quoted -> continue
                c == '{' || c == '[' -> require(++depth <= 32) { "Invalid backup structure." }
                c == '}' || c == ']' -> require(--depth >= 0) { "Invalid backup structure." }
                c == ',' -> require(++separators < 500_000) { "Too many backup entries." }
            }
        }
        require(depth == 0 && !quoted) { "Invalid or incomplete backup." }
    }

    @Serializable
    private data class Header(val schemaVersion: Int)

    fun decode(rawJson: String): Result<BackupBundle> = runCatching {
        require(rawJson.length <= MAX_BYTES && rawJson.toByteArray().size <= MAX_BYTES) { TOO_LARGE }
        require(rawJson.isNotBlank()) { "Selected backup file is empty." }
        checkStructure(rawJson)
        try {
            val version = json.decodeFromString<Header>(rawJson).schemaVersion
            require(version in 1..BackupBundle.CURRENT_SCHEMA_VERSION) {
                "Unsupported backup version $version. Update Dazz It! to open newer backups."
            }
            json.decodeFromString<BackupBundle>(rawJson)
        } catch (_: SerializationException) {
            throw IllegalArgumentException("Invalid or incomplete backup.")
        }
    }

    fun availableSections(bundle: BackupBundle): Set<BackupSection> = buildSet {
        if (!bundle.themes?.themePackJson.isNullOrBlank()) add(BackupSection.THEMES)
        if (bundle.schemaVersion == 1) {
            if (bundle.settings != null && bundle.settings != BackupSettingsSnapshot()) add(BackupSection.SETTINGS)
            if (!bundle.pinnedArtistsJson.isNullOrBlank()) add(BackupSection.APP_DATA)
        } else {
            if (bundle.playlists != null) add(BackupSection.PLAYLISTS)
            if (bundle.appData != null) add(BackupSection.APP_DATA)
            if (bundle.history != null) add(BackupSection.LISTENING_HISTORY)
            if (bundle.preferences != null) add(BackupSection.SETTINGS)
            if (bundle.eq != null) add(BackupSection.EQUALIZER_SETTINGS)
        }
    }

    /** Apply playlists before pins so a conflicting playlist ID can be remapped. */
    suspend fun restore(
        bundle: BackupBundle,
        requested: Set<BackupSection>,
        apply: suspend (BackupSection) -> Boolean,
    ): BackupRestoreSummary {
        val present = availableSections(bundle)
        val restored = mutableListOf<BackupSection>()
        val failed = mutableListOf<BackupSection>()
        for (section in present) {
            if (section !in requested) continue
            try {
                if (apply(section)) restored.add(section)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed.add(section)
            }
        }
        val serverPlaylists = BackupSection.PLAYLISTS in restored &&
            bundle.playlists.orEmpty().any { it.trackIds.any(ServerLinks::isServerTrack) }
        val serverAppData = BackupSection.APP_DATA in restored && bundle.appData?.let { data ->
            data.likedTrackIds.any(ServerLinks::isServerTrack) ||
                data.starRatings.keys.any(ServerLinks::isServerTrack) ||
                data.speedDial.pins.any { ServerLinks.isServerTrack(it.id) }
        } == true
        return BackupRestoreSummary(
            restored, requested.filterNot { it in present }, failed, bundle.schemaVersion == 1,
            unusedSections = requested.filter { it in present && it !in restored && it !in failed },
            hasServerReferences = serverPlaylists || serverAppData,
        )
    }
}
