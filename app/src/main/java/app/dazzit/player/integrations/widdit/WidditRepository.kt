package app.dazzit.player.integrations.widdit

import android.content.Context
import kotlinx.coroutines.flow.filter
import com.google.firebase.firestore.MetadataChanges
import app.dazzit.player.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Firestore repository for Widdit rooms, directory lookup, and host join approval.
 * Always targets the provisioned named Firestore database (`R.string.firestore_database_id`)
 * and delegates authentication exclusively to the UI Credential Manager Google Sign-In layer.
 */
internal fun resolveWidditDisplayName(
    customOverride: String,
    accountDisplayName: String?,
): String {
    val custom = customOverride.trim().take(32)
    if (custom.isNotEmpty()) return custom
    return accountDisplayName?.trim()?.takeIf { it.isNotEmpty() }?.take(80)
        ?: "Listener"
}

internal fun guestLeaveFields(
    uid: String,
    hostUid: String,
    roomStatus: String,
    memberUids: List<String>,
    memberNames: Map<String, Any?>,
): Map<String, Any>? {
    if (roomStatus != "active" || uid == hostUid || uid !in memberUids) return null
    val remainingUids = memberUids.filterNot { it == uid }
    if (remainingUids.isEmpty() || remainingUids.size != memberUids.size - 1) return null
    val remainingNames = memberNames.filterKeys { it != uid }
    return mapOf(
        "memberUids" to remainingUids,
        "memberNames" to remainingNames,
    )
}

class WidditFirestoreRepository(
    private val db: FirebaseFirestore,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id),
        ),
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Sign in with Google to use cloud Widdit rooms.")

    @Volatile
    var displayNameOverride: String = ""

    fun currentDisplayName(): String =
        resolveWidditDisplayName(displayNameOverride, auth.currentUser?.displayName)

    suspend fun createRoom(
        initialTrackId: String = "",
        initialTrackTitle: String = "",
        initialTrackArtist: String = "",
        initialTrackAlbum: String = "",
        initialTrackArtworkUrl: String = "",
        initialTrackDurationMs: Long = 0L,
        initialTrackSource: String = "none",
        playing: Boolean = false,
        positionMs: Long = 0L,
        playbackEpochMs: Long = System.currentTimeMillis(),
    ): Result<String> {
        var activePath = "widdit_rooms"
        return try {
            val uid = requireUserId()
            val hostName = currentDisplayName()
            val roomCode = WidditProtocol.generateRoomCode()
            val safeSource = if (initialTrackSource in WidditQueueItem.ALLOWED_TRACK_SOURCES) {
                initialTrackSource
            } else {
                "none"
            }

            val dirPath = "widdit_directory/$roomCode"
            activePath = dirPath
            db.collection("widdit_directory").document(roomCode).set(
                mapOf(
                    "hostUid" to uid,
                    "hostName" to hostName,
                    "roomStatus" to "active",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()

            val roomPath = "widdit_rooms/$roomCode"
            activePath = roomPath
            db.collection("widdit_rooms").document(roomCode).set(
                mapOf(
                    "hostUid" to uid,
                    "hostName" to hostName,
                    "roomStatus" to "active",
                    "allowGuestControl" to false,
                    "memberUids" to listOf(uid),
                    "memberNames" to mapOf(uid to hostName),
                    "trackId" to initialTrackId.take(160),
                    "trackTitle" to initialTrackTitle.take(200),
                    "trackArtist" to initialTrackArtist.take(200),
                    "trackAlbum" to initialTrackAlbum.take(200),
                    "trackArtworkUrl" to initialTrackArtworkUrl.take(500),
                    "trackDurationMs" to initialTrackDurationMs.coerceIn(0L, 86_400_000L),
                    "trackSource" to safeSource,
                    "playing" to playing,
                    "positionMs" to positionMs.coerceIn(0L, 86_400_000L),
                    "playbackEpochMs" to playbackEpochMs.coerceAtLeast(0L),
                    "sharedQueue" to emptyList<Map<String, Any>>(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(roomCode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, activePath)
            Result.failure(e)
        }
    }

    data class JoinTarget(val code: String, val hostName: String, val asHost: Boolean)

    suspend fun requestJoinRoom(rawRoomCode: String): Result<JoinTarget> {
        val code = WidditProtocol.normalizeRoomCode(rawRoomCode)
        if (!WidditProtocol.isValidRoomCode(code)) {
            return Result.failure(IllegalArgumentException("Enter a valid 6-character Widdit code."))
        }
        var activePath = "widdit_directory/$code"
        return try {
            val uid = requireUserId()
            val requesterName = currentDisplayName()
            val dirSnap = db.collection("widdit_directory").document(code).get().await()
            if (!dirSnap.exists()) {
                return Result.failure(IllegalStateException("Room $code was not found."))
            }
            val roomStatus = dirSnap.getString("roomStatus").orEmpty()
            val hostUid = dirSnap.getString("hostUid").orEmpty()
            val hostName = dirSnap.getString("hostName").orEmpty().ifBlank { "Host" }
            if (roomStatus != "active" || hostUid.isBlank()) {
                return Result.failure(IllegalStateException("Room $code has already ended."))
            }
            if (hostUid == uid) {
                return Result.success(JoinTarget(code, hostName, asHost = true))
            }

            activePath = "widdit_rooms/$code/join_requests/$uid"
            val request = db.collection("widdit_rooms")
                .document(code)
                .collection("join_requests")
                .document(uid)
            // An answered request cannot be changed by its sender, only removed and sent again.
            request.delete().await()
            request.set(
                    mapOf(
                        "requesterUid" to uid,
                        "requesterName" to requesterName,
                        "hostUid" to hostUid,
                        "requestStatus" to "pending",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(JoinTarget(code, hostName, asHost = false))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, activePath)
            Result.failure(e)
        }
    }

    /** Takes back a request. If the host approved it at the same moment, this leaves the room too. */
    suspend fun cancelJoinRequest(roomCode: String): Result<Unit> {
        val activePath = "widdit_rooms/$roomCode/join_requests"
        return try {
            val uid = requireUserId()
            val roomRef = db.collection("widdit_rooms").document(roomCode)
            val requestRef = roomRef.collection("join_requests").document(uid)
            db.runTransaction { tx ->
                val request = tx.get(requestRef)
                if (request.exists()) {
                    if (request.getString("requestStatus") == "approved") {
                        val room = tx.get(roomRef)
                        val members = (room.get("memberUids") as? List<*>).orEmpty()
                        if (uid in members && room.getString("roomStatus") == "active") {
                            val names = (room.get("memberNames") as? Map<*, *>).orEmpty()
                            tx.update(
                                roomRef,
                                mapOf(
                                    "memberUids" to members.filter { it != uid },
                                    "memberNames" to names.filterKeys { it != uid },
                                    "updatedAt" to FieldValue.serverTimestamp(),
                                ),
                            )
                        }
                    }
                    tx.delete(requestRef)
                }
                null
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, activePath)
            Result.failure(e)
        }
    }

    suspend fun approveJoinRequest(room: WidditRoom, request: WidditJoinRequest): Result<Unit> {
        val code = room.roomCode
        val activePath = "widdit_rooms/$code"
        return try {
            val uid = requireUserId()
            require(room.hostUid == uid) { "Only the host can approve join requests." }
            val roomRef = db.collection("widdit_rooms").document(code)
            val requestRef = roomRef.collection("join_requests").document(request.requesterUid)
            // Membership and the answer land together. A request taken back meanwhile fails both.
            val full = db.runTransaction { tx ->
                val live = tx.get(roomRef)
                val members = (live.get("memberUids") as? List<*>).orEmpty().filterIsInstance<String>()
                if (members.size >= WidditProtocol.MAX_MEMBERS && request.requesterUid !in members) return@runTransaction true
                val names = (live.get("memberNames") as? Map<*, *>).orEmpty().filterKeys { it in members } +
                    (request.requesterUid to request.requesterName.take(80).ifBlank { "Listener" })
                tx.update(
                    roomRef,
                    mapOf(
                        "memberUids" to (members + request.requesterUid).distinct(),
                        "memberNames" to names,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                )
                tx.update(
                    requestRef,
                    mapOf("requestStatus" to "approved", "updatedAt" to FieldValue.serverTimestamp()),
                )
                false
            }.await()
            if (full) {
                return Result.failure(IllegalStateException("Room is full (max ${WidditProtocol.MAX_MEMBERS} listeners)."))
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, activePath)
            Result.failure(e)
        }
    }

    suspend fun declineJoinRequest(roomCode: String, requesterUid: String): Result<Unit> {
        val activePath = "widdit_rooms/$roomCode/join_requests/$requesterUid"
        return try {
            requireUserId()
            db.collection("widdit_rooms")
                .document(roomCode)
                .collection("join_requests")
                .document(requesterUid)
                .update(
                    mapOf(
                        "requestStatus" to "declined",
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, activePath)
            Result.failure(e)
        }
    }

    suspend fun updatePlaybackState(
        roomCode: String,
        trackId: String,
        trackTitle: String,
        trackArtist: String,
        trackAlbum: String,
        trackArtworkUrl: String,
        trackDurationMs: Long,
        trackSource: String,
        playing: Boolean,
        positionMs: Long,
        playbackEpochMs: Long = System.currentTimeMillis(),
    ): Result<Unit> {
        val activePath = "widdit_rooms/$roomCode"
        return try {
            requireUserId()
            val safeSource = if (trackSource in WidditQueueItem.ALLOWED_TRACK_SOURCES) trackSource else "stream"
            db.collection("widdit_rooms").document(roomCode).update(
                mapOf(
                    "trackId" to trackId.take(160),
                    "trackTitle" to trackTitle.take(200),
                    "trackArtist" to trackArtist.take(200),
                    "trackAlbum" to trackAlbum.take(200),
                    "trackArtworkUrl" to trackArtworkUrl.take(500),
                    "trackDurationMs" to trackDurationMs.coerceIn(0L, 86_400_000L),
                    "trackSource" to safeSource,
                    "playing" to playing,
                    "positionMs" to positionMs.coerceIn(0L, 86_400_000L),
                    "playbackEpochMs" to playbackEpochMs.coerceAtLeast(0L),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, activePath)
            Result.failure(e)
        }
    }

    suspend fun updateSharedQueue(
        roomCode: String,
        change: (List<WidditQueueItem>) -> List<WidditQueueItem>,
    ): Result<List<Map<String, Any>>> {
        val activePath = "widdit_rooms/$roomCode"
        return try {
            requireUserId()
            val ref = db.collection("widdit_rooms").document(roomCode)
            val result = db.runTransaction { tx ->
                val raw = tx.get(ref).get("sharedQueue") as? List<*>
                val items = raw.orEmpty().filterIsInstance<Map<*, *>>().map { WidditQueueItem.fromRawMap(it) }
                val updated = WidditProtocol.sanitizeQueueForFirestore(change(items))
                tx.update(ref, mapOf("sharedQueue" to updated, "updatedAt" to FieldValue.serverTimestamp()))
                updated
            }.await()
            Result.success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, activePath)
            Result.failure(e)
        }
    }

    suspend fun setAllowGuestControl(roomCode: String, allow: Boolean): Result<Unit> {
        val activePath = "widdit_rooms/$roomCode"
        return try {
            requireUserId()
            db.collection("widdit_rooms").document(roomCode).update(
                mapOf(
                    "allowGuestControl" to allow,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, activePath)
            Result.failure(e)
        }
    }

    suspend fun leaveRoom(room: WidditRoom): Result<Unit> {
        val code = room.roomCode
        val activePath = "widdit_rooms/$code"
        return try {
            val uid = requireUserId()
            if (room.hostUid == uid) {
                return closeRoom(code)
            }
            val roomRef = db.collection("widdit_rooms").document(code)
            db.runTransaction { tx ->
                val live = tx.get(roomRef)
                if (!live.exists()) return@runTransaction null
                val members = (live.get("memberUids") as? List<*>).orEmpty().filterIsInstance<String>()
                val names = (live.get("memberNames") as? Map<*, *>).orEmpty()
                    .entries
                    .mapNotNull { (k, v) -> (k as? String)?.let { it to v } }
                    .toMap()
                val update = guestLeaveFields(
                    uid = uid,
                    hostUid = live.getString("hostUid").orEmpty(),
                    roomStatus = live.getString("roomStatus").orEmpty(),
                    memberUids = members,
                    memberNames = names,
                ) ?: return@runTransaction null
                tx.update(
                    roomRef,
                    update + ("updatedAt" to FieldValue.serverTimestamp()),
                )
                null
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, activePath)
            Result.failure(e)
        }
    }

    suspend fun closeRoom(roomCode: String): Result<Unit> {
        var activePath = "widdit_rooms/$roomCode"
        return try {
            requireUserId()
            db.collection("widdit_rooms").document(roomCode).update(
                mapOf(
                    "roomStatus" to "closed",
                    "playing" to false,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            activePath = "widdit_directory/$roomCode"
            runCatching {
                db.collection("widdit_directory").document(roomCode).update(
                    mapOf(
                        "roomStatus" to "closed",
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, activePath)
            Result.failure(e)
        }
    }

    fun observeRoom(roomCode: String): Flow<WidditRoom?> = flow {
        val uid = requireUserId()
        val path = "widdit_rooms/$roomCode"
        emitAll(
            db.collection("widdit_rooms").document(roomCode)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(WidditRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                },
        )
    }

    fun observeJoinRequests(roomCode: String): Flow<List<WidditJoinRequest>> = flow {
        val uid = requireUserId()
        val path = "widdit_rooms/$roomCode/join_requests"
        emitAll(
            db.collection("widdit_rooms")
                .document(roomCode)
                .collection("join_requests")
                .whereEqualTo("hostUid", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        WidditJoinRequest::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).filter { it.requestStatus == "pending" }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    fun observeMyJoinRequest(roomCode: String): Flow<WidditJoinRequest?> = flow {
        val uid = requireUserId()
        val path = "widdit_rooms/$roomCode/join_requests/$uid"
        emitAll(
            db.collection("widdit_rooms")
                .document(roomCode)
                .collection("join_requests")
                .document(uid)
                .snapshots(MetadataChanges.INCLUDE)
                // The phone may still remember the previous request being deleted. Only the server can say it is gone.
                .filter { it.exists() || !it.metadata.isFromCache }
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(WidditJoinRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                },
        )
    }
}
