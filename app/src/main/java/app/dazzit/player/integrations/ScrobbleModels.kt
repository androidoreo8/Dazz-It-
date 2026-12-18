package app.dazzit.player.integrations

import kotlinx.serialization.Serializable

@Serializable
enum class ScrobbleServiceType(val displayName: String) {
    LAST_FM("Last.fm"),
    LIBRE_FM("Libre.fm"),
    LISTENBRAINZ("ListenBrainz"),
}

@Serializable
data class ScrobbleConfig(
    val lastFmEnabled: Boolean = false,
    val libreFmEnabled: Boolean = false,
    val listenBrainzEnabled: Boolean = false,
    val thresholdPercent: Int = 50,
    val sendNowPlaying: Boolean = true,
) {
    fun clamped(): ScrobbleConfig = copy(
        thresholdPercent = thresholdPercent.coerceIn(25, 90),
    )

    fun isServiceEnabled(service: ScrobbleServiceType): Boolean = when (service) {
        ScrobbleServiceType.LAST_FM -> lastFmEnabled
        ScrobbleServiceType.LIBRE_FM -> libreFmEnabled
        ScrobbleServiceType.LISTENBRAINZ -> listenBrainzEnabled
    }

    fun anyEnabled(): Boolean = lastFmEnabled || libreFmEnabled || listenBrainzEnabled
}

@Serializable
data class PendingScrobble(
    val id: String,
    val service: ScrobbleServiceType,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val timestampEpochSec: Long,
    val attempts: Int = 0,
    val lastError: String? = null,
)

data class ScrobbleAccountStatus(
    val service: ScrobbleServiceType,
    val username: String? = null,
    val connected: Boolean = false,
    val lastSyncedTitle: String? = null,
    val lastError: String? = null,
)

data class ScrobbleStatusSnapshot(
    val accounts: Map<ScrobbleServiceType, ScrobbleAccountStatus> = ScrobbleServiceType.entries.associateWith {
        ScrobbleAccountStatus(service = it)
    },
    val queuedCount: Int = 0,
    val lastScrobbleMessage: String? = null,
)
