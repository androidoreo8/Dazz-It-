package app.dazzit.player.integrations.widdit

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.security.SecureRandom
import kotlin.math.abs

enum class WidditSyncTransport(val label: String) {
    FIRESTORE_CLOUD("Cloud Sync"),
    CUSTOM_WEBSOCKET("Custom Server"),
}

enum class WidditRoomRole {
    NONE,
    HOST,
    GUEST,
}

@Keep
@IgnoreExtraProperties
data class WidditQueueItem(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artworkUrl: String = "",
    val durationMs: Long = 0L,
    val source: String = "stream",
    val addedByUid: String = "",
    val addedByName: String = "",
) {
    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "id" to id.take(160),
        "title" to title.take(200),
        "artist" to artist.take(200),
        "album" to album.take(200),
        "artworkUrl" to artworkUrl.take(500),
        "durationMs" to durationMs.coerceIn(0L, 86_400_000L),
        "source" to if (source in ALLOWED_TRACK_SOURCES) source else "stream",
        "addedByUid" to addedByUid.take(128),
        "addedByName" to addedByName.take(80),
    )

    companion object {
        val ALLOWED_TRACK_SOURCES = setOf("none", "stream", "local")

        fun fromRawMap(raw: Map<*, *>): WidditQueueItem = WidditQueueItem(
            id = (raw["id"] as? String).orEmpty(),
            title = (raw["title"] as? String).orEmpty(),
            artist = (raw["artist"] as? String).orEmpty(),
            album = (raw["album"] as? String).orEmpty(),
            artworkUrl = (raw["artworkUrl"] as? String).orEmpty(),
            durationMs = (raw["durationMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
            source = (raw["source"] as? String)?.takeIf { it in ALLOWED_TRACK_SOURCES } ?: "stream",
            addedByUid = (raw["addedByUid"] as? String).orEmpty(),
            addedByName = (raw["addedByName"] as? String).orEmpty(),
        )
    }
}

@Keep
@IgnoreExtraProperties
data class WidditRoom(
    @DocumentId val roomCode: String = "",
    val hostUid: String = "",
    val hostName: String = "",
    val roomStatus: String = "active",
    val allowGuestControl: Boolean = false,
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val trackId: String = "",
    val trackTitle: String = "",
    val trackArtist: String = "",
    val trackAlbum: String = "",
    val trackArtworkUrl: String = "",
    val trackDurationMs: Long = 0L,
    val trackSource: String = "none",
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val playbackEpochMs: Long = 0L,
    val sharedQueue: List<Map<String, Any>> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun typedSharedQueue(): List<WidditQueueItem> =
        sharedQueue.map { WidditQueueItem.fromRawMap(it) }

    fun activeRoom(): Boolean = roomStatus == "active"

    fun canUserControl(uid: String?): Boolean {
        if (uid.isNullOrBlank() || !activeRoom()) return false
        return uid == hostUid || (allowGuestControl && uid in memberUids)
    }
}

@Keep
@IgnoreExtraProperties
data class WidditJoinRequest(
    @DocumentId val id: String = "",
    val requesterUid: String = "",
    val requesterName: String = "",
    val hostUid: String = "",
    val requestStatus: String = "pending",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

data class WidditSessionUiState(
    val transport: WidditSyncTransport = WidditSyncTransport.FIRESTORE_CLOUD,
    val customServerUrl: String = "",
    val room: WidditRoom? = null,
    val role: WidditRoomRole = WidditRoomRole.NONE,
    val pendingRoomCode: String? = null,
    val pendingHostName: String? = null,
    val incomingRequests: List<WidditJoinRequest> = emptyList(),
    val busy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val personalQueuePreservedCount: Int = 0,
) {
    val active: Boolean
        get() = room != null && room.activeRoom() && role != WidditRoomRole.NONE
}

/** Compare by occurrence, so repeated requests survive one another. */
internal fun List<WidditQueueItem>.afterWidditPrefix(prefix: List<WidditQueueItem>): List<WidditQueueItem> =
    if (take(prefix.size) == prefix) drop(prefix.size) else this

object WidditProtocol {
    const val MAX_MEMBERS = 5
    const val MAX_SHARED_QUEUE = 50
    const val DRIFT_RESYNC_THRESHOLD_MS = 1_200L
    private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val rng = SecureRandom()

    fun generateRoomCode(): String = buildString(6) {
        repeat(6) { append(CODE_ALPHABET[rng.nextInt(CODE_ALPHABET.length)]) }
    }

    fun normalizeRoomCode(raw: String): String =
        raw.trim().uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(6)

    fun isValidRoomCode(code: String): Boolean =
        code.length == 6 && code.all { it in 'A'..'Z' || it in '0'..'9' }

    fun computeExpectedPositionMs(
        basePositionMs: Long,
        playbackEpochMs: Long,
        playing: Boolean,
        durationMs: Long,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Long {
        val elapsed = if (playing && playbackEpochMs > 0L) {
            (nowEpochMs - playbackEpochMs).coerceAtLeast(0L)
        } else {
            0L
        }
        val raw = (basePositionMs + elapsed).coerceAtLeast(0L)
        return if (durationMs > 0L) raw.coerceAtMost(durationMs) else raw
    }

    fun shouldResyncPosition(localPositionMs: Long, expectedPositionMs: Long): Boolean =
        abs(localPositionMs - expectedPositionMs) > DRIFT_RESYNC_THRESHOLD_MS

    fun sanitizeQueueForFirestore(items: List<WidditQueueItem>): List<Map<String, Any>> =
        items.take(MAX_SHARED_QUEUE).map { it.toFirestoreMap() }
}
