package app.dazzit.player.integrations.widdit

import android.content.Context
import android.os.SystemClock
import app.dazzit.player.ui.LibraryTrack
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

private val widditLeaveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private const val WIDDIT_LEAVE_TIMEOUT_MS = 10_000L

internal fun launchDetachedWidditLeave(
    scope: CoroutineScope,
    timeoutMs: Long = WIDDIT_LEAVE_TIMEOUT_MS,
    action: suspend () -> Unit,
): Job = scope.launch {
    withTimeoutOrNull(timeoutMs) { action() }
}

internal fun rememberInitialWidditPlayback(
    history: WidditPlaybackHistory,
    echo: WidditPlaybackEcho,
    room: WidditRoom,
    nowElapsedMs: Long,
) {
    history.accept(room)
    echo.received(
        WidditLocalPlayback(room.trackId, room.trackTitle, room.trackArtist, room.playing, room.positionMs),
        nowElapsedMs,
    )
}

internal class WidditSharedQueueState {
    private var pending: WidditRoom? = null
    private var confirmed: List<Map<String, Any>>? = null

    @Synchronized fun beginEdit(previous: WidditRoom, updated: WidditRoom) {
        if (pending == null) confirmed = previous.sharedQueue
        pending = updated
    }

    @Synchronized fun onSnapshot(room: WidditRoom): WidditRoom {
        confirmed = room.sharedQueue
        return pending?.let { room.copy(sharedQueue = it.sharedQueue) } ?: room
    }

    @Synchronized fun onEditSuccess(expected: WidditRoom, serverQueue: List<Map<String, Any>>): List<Map<String, Any>>? {
        if (pending !== expected) return null
        pending = null
        confirmed = serverQueue
        return serverQueue
    }

    @Synchronized fun onEditFailure(expected: WidditRoom): List<Map<String, Any>>? {
        if (pending !== expected) return null
        pending = null
        return confirmed ?: expected.sharedQueue
    }

    @Synchronized fun reset() {
        pending = null
        confirmed = null
    }
}

/**
 * Coordinates Widdit cloud Firestore & optional custom WebSocket sessions,
 * preserving each listener's personal queue when entering a room and restoring it on leave.
 */
class WidditSessionController(
    context: Context,
    private val scope: CoroutineScope,
    private val getCurrentTrack: () -> LibraryTrack?,
    private val getIsPlaying: () -> Boolean,
    private val getPositionMs: () -> Long,
    private val personalQueueSize: () -> Int,
    private val onRoomChanged: (WidditSessionUiState) -> Unit,
    private val playRequest: (WidditQueueItem) -> Unit,
    private val applyRemoteSync: (WidditRoom) -> Unit,
    private val getDisplayNameOverride: () -> String = { "" },
    private val leaveScope: CoroutineScope = widditLeaveScope,
) {
    private val appContext = context.applicationContext
    private val repo by lazy { WidditFirestoreRepository(appContext) }

    private fun resolvedDisplayName(fallback: String): String {
        val custom = getDisplayNameOverride().trim().take(32)
        if (custom.isNotEmpty()) return custom
        return runCatching { Firebase.auth.currentUser?.displayName }.getOrNull()
            ?.trim()?.takeIf { it.isNotEmpty() } ?: fallback
    }

    fun syncDisplayName(name: String) {
        repo.displayNameOverride = name.trim().take(32)
    }
    private val wsRelay = WidditWebSocketRelay()

    private val _state = MutableStateFlow(WidditSessionUiState())
    val state: StateFlow<WidditSessionUiState> = _state.asStateFlow()

    private var roomJob: Job? = null
    private var requestsJob: Job? = null
    private var joinWatchJob: Job? = null
    private var cancelJoinJob: Job? = null

    private val playbackHistory = WidditPlaybackHistory()
    private var relayVersion = 0L
    private val echo = WidditPlaybackEcho()

    init {
        scope.launch {
            _state.map { it.active && it.role == WidditRoomRole.HOST }.distinctUntilChanged().collectLatest { active ->
                while (active) {
                    sharePlayback()
                    delay(500)
                }
            }
        }
    }

    /** Guests send explicit commands only. */
    private fun sharePlayback() {
        if (_state.value.role != WidditRoomRole.HOST) return
        val track = getCurrentTrack() ?: return
        val local = WidditLocalPlayback(track.id, track.title, track.artist, getIsPlaying(), getPositionMs())
        if (echo.sample(local, SystemClock.elapsedRealtime(), host = true)) {
            broadcastLocalPlaybackState(track, local.playing, local.positionMs)
        }
    }

    private fun sharedId(track: LibraryTrack?): String {
        if (track == null || track.id.startsWith("peer:") || track.isReferenceTone) return ""
        // A download's own id means nothing on another device.
        if (track.id.startsWith("dl:")) track.videoId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }?.let { return "yt:$it" }
        val id = track.id
        if ("://" !in id && '?' !in id && '@' !in id && '/' !in id) return id.take(160)
        val tags = listOf(track.title, track.artist, track.album).joinToString("\u0000")
        return "song:" + java.util.UUID.nameUUIDFromBytes(tags.toByteArray())
    }

    /** Server and file covers can carry sign-ins or private paths. Only public song covers leave the phone. */
    private fun sharedCover(track: LibraryTrack?): String =
        track?.coverUrl?.takeIf { !track.videoId.isNullOrBlank() && it.startsWith("https://") && '?' !in it && '@' !in it }.orEmpty()

    fun selectTransport(transport: WidditSyncTransport) {
        val current = _state.value
        if (current.transport == transport || current.busy) return
        if (current.role != WidditRoomRole.NONE || current.pendingRoomCode != null) {
            leaveOrEndRoom()
        }
        _state.update { it.copy(transport = transport, errorMessage = null, statusMessage = null) }
    }

    fun setCustomServerUrl(url: String) {
        _state.update { it.copy(customServerUrl = url, errorMessage = null) }
    }

    fun startHostRoom() {
        val st = _state.value
        if (st.busy) return
        val track = getCurrentTrack()
        val playing = getIsPlaying()
        val posMs = getPositionMs()

        if (st.transport == WidditSyncTransport.CUSTOM_WEBSOCKET) {
            val request = widditRelayRequest(st.customServerUrl)
            if (request == null) {
                _state.update { it.copy(errorMessage = "Enter a valid ws:// or wss:// server URL.") }
                return
            }
            val code = WidditProtocol.generateRoomCode()
            val uid = java.util.UUID.randomUUID().toString()
            val name = resolvedDisplayName("Host")
            val initialRoom = WidditRoom(
                roomCode = code,
                hostUid = uid,
                hostName = name,
                roomStatus = "active",
                allowGuestControl = false,
                memberUids = listOf(uid),
                memberNames = mapOf(uid to name),
                trackId = sharedId(track),
                trackTitle = track?.title.orEmpty(),
                trackArtist = track?.artist.orEmpty(),
                trackAlbum = track?.album.orEmpty(),
                trackArtworkUrl = sharedCover(track),
                trackDurationMs = track?.durationMs ?: 0L,
                trackSource = if (track == null) "none" else if (!track.videoId.isNullOrBlank()) "stream" else "local",
                playing = playing,
                positionMs = posMs,
                playbackEpochMs = System.currentTimeMillis(),
                sharedQueue = emptyList(),
            )
            rememberInitialWidditPlayback(playbackHistory, echo, initialRoom, SystemClock.elapsedRealtime())
            val version = ++relayVersion
            _state.update {
                it.copy(
                    room = initialRoom,
                    personalQueuePreservedCount = personalQueueSize(),
                    role = WidditRoomRole.HOST,
                    errorMessage = null,
                    statusMessage = "Hosting Widdit room $code on custom server",
                )
            }
            onRoomChanged(_state.value)
            wsRelay.connect(
                request = request,
                roomCode = code,
                userId = uid,
                displayName = name,
                asHost = true,
                initialRoom = initialRoom,
                onRoomSync = { receiveRelayRoom(version, code, it) },
                onStatus = { relayStatus(version, it) },
            )
            return
        }

        val initialTrackId = sharedId(track).take(160)
        val initialTitle = track?.title.orEmpty()
        val initialArtist = track?.artist.orEmpty()
        val initialAlbum = track?.album.orEmpty()
        val initialArtwork = sharedCover(track)
        val initialDurationMs = (track?.durationMs ?: 0L).coerceIn(0L, 86_400_000L)
        val initialSource = if (track == null) "none" else if (!track.videoId.isNullOrBlank()) "stream" else "local"
        val initialPositionMs = posMs.coerceIn(0L, 86_400_000L)
        val initialEpochMs = System.currentTimeMillis().coerceAtLeast(0L)
        val initialElapsedMs = SystemClock.elapsedRealtime()
        syncDisplayName(getDisplayNameOverride())
        _state.update { it.copy(busy = true, errorMessage = null, statusMessage = null) }
        scope.launch {
            val result = repo.createRoom(
                initialTrackId = initialTrackId,
                initialTrackTitle = initialTitle,
                initialTrackArtist = initialArtist,
                initialTrackAlbum = initialAlbum,
                initialTrackArtworkUrl = initialArtwork,
                initialTrackDurationMs = initialDurationMs,
                initialTrackSource = initialSource,
                playing = playing,
                positionMs = initialPositionMs,
                playbackEpochMs = initialEpochMs,
            )
            result.onSuccess { code ->
                val initialRoom = WidditRoom(
                    roomCode = code,
                    trackId = initialTrackId,
                    trackTitle = initialTitle,
                    trackArtist = initialArtist,
                    trackAlbum = initialAlbum,
                    trackArtworkUrl = initialArtwork,
                    trackDurationMs = initialDurationMs,
                    trackSource = initialSource,
                    playing = playing,
                    positionMs = initialPositionMs,
                    playbackEpochMs = initialEpochMs,
                )
                rememberInitialWidditPlayback(playbackHistory, echo, initialRoom, initialElapsedMs)
                _state.update {
                    it.copy(
                        busy = false,
                        role = WidditRoomRole.HOST,
                        pendingRoomCode = null,
                        pendingHostName = null,
                        statusMessage = "Widdit party $code is live",
                    )
                }
                attachRoomListener(code, WidditRoomRole.HOST)
                attachJoinRequestsListener(code)
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        busy = false,
                        errorMessage = err.localizedMessage ?: "Unable to start Widdit room.",
                    )
                }
            }
        }
    }

    fun joinRoom(rawCode: String) {
        val code = WidditProtocol.normalizeRoomCode(rawCode)
        if (!WidditProtocol.isValidRoomCode(code)) {
            _state.update { it.copy(errorMessage = "Enter a valid 6-character Widdit code.") }
            return
        }
        val st = _state.value
        if (st.busy) return

        if (st.transport == WidditSyncTransport.CUSTOM_WEBSOCKET) {
            val request = widditRelayRequest(st.customServerUrl)
            if (request == null) {
                _state.update { it.copy(errorMessage = "Enter a valid ws:// or wss:// server URL.") }
                return
            }
            val uid = java.util.UUID.randomUUID().toString()
            val name = resolvedDisplayName("Guest")
            val version = ++relayVersion
            _state.update {
                it.copy(
                    role = WidditRoomRole.GUEST,
                    pendingRoomCode = null,
                    errorMessage = null,
                    statusMessage = "Connecting to custom Widdit room $code...",
                )
            }
            wsRelay.connect(
                request = request,
                roomCode = code,
                userId = uid,
                displayName = name,
                asHost = false,
                onRoomSync = { receiveRelayRoom(version, code, it) },
                onStatus = { relayStatus(version, it) },
            )
            return
        }

        syncDisplayName(getDisplayNameOverride())
        _state.update { it.copy(busy = true, errorMessage = null, statusMessage = null) }
        scope.launch {
            // A transaction retry for the previous request must not delete the new one.
            cancelJoinJob?.join()
            val result = repo.requestJoinRoom(code)
            result.onSuccess { (roomCode, hostName, asHost) ->
                if (asHost) {
                    _state.update { it.copy(busy = false, role = WidditRoomRole.HOST) }
                    attachRoomListener(roomCode, WidditRoomRole.HOST)
                    attachJoinRequestsListener(roomCode)
                    return@onSuccess
                }
                _state.update {
                    it.copy(
                        busy = false,
                        pendingRoomCode = roomCode,
                        pendingHostName = hostName,
                        statusMessage = "Join request sent to $hostName",
                    )
                }
                watchMyJoinApproval(roomCode)
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        busy = false,
                        errorMessage = err.localizedMessage ?: "Could not request to join room $code.",
                    )
                }
            }
        }
    }

    fun cancelPendingJoin() {
        val code = _state.value.pendingRoomCode ?: return
        joinWatchJob?.cancel()
        joinWatchJob = null
        _state.update {
            it.copy(
                pendingRoomCode = null,
                pendingHostName = null,
                statusMessage = "Join request cancelled",
            )
        }
        cancelJoinJob = scope.launch {
            repo.cancelJoinRequest(code).onFailure {
                _state.update { it.copy(statusMessage = null, errorMessage = "Couldn't reach the room. The host may still see your request.") }
            }
        }
    }

    fun approveJoinRequest(request: WidditJoinRequest) {
        val room = _state.value.room ?: return
        scope.launch {
            repo.approveJoinRequest(room, request).onSuccess {
                _state.update { it.copy(statusMessage = "${request.requesterName} joined the party") }
            }.onFailure { err ->
                _state.update { it.copy(errorMessage = if (err is IllegalStateException) err.localizedMessage else "Couldn't add ${request.requesterName}. They may have cancelled.") }
            }
        }
    }

    fun declineJoinRequest(request: WidditJoinRequest) {
        val code = _state.value.room?.roomCode ?: return
        scope.launch {
            repo.declineJoinRequest(code, request.requesterUid).onSuccess {
                _state.update { it.copy(statusMessage = "Declined ${request.requesterName}") }
            }.onFailure { err ->
                _state.update { it.copy(errorMessage = err.localizedMessage ?: "Failed to decline request.") }
            }
        }
    }

    fun setAllowGuestControl(allow: Boolean) {
        val room = _state.value.room ?: return
        if (_state.value.role != WidditRoomRole.HOST) return
        if (_state.value.transport == WidditSyncTransport.CUSTOM_WEBSOCKET) {
            val updated = room.copy(allowGuestControl = allow)
            _state.update { it.copy(room = updated) }
            wsRelay.sendPlaybackUpdate(updated)
            return
        }
        scope.launch {
            repo.setAllowGuestControl(room.roomCode, allow).onFailure { err ->
                _state.update { it.copy(errorMessage = err.localizedMessage ?: "Failed to update guest permission.") }
            }
        }
    }

    private fun canControl(st: WidditSessionUiState, room: WidditRoom): Boolean {
        if (!st.active) return false
        return when (st.transport) {
            WidditSyncTransport.CUSTOM_WEBSOCKET -> st.role == WidditRoomRole.HOST || room.allowGuestControl
            WidditSyncTransport.FIRESTORE_CLOUD -> room.canUserControl(runCatching { Firebase.auth.currentUser?.uid }.getOrNull())
        }
    }

    fun addTrackToSharedQueue(track: LibraryTrack) {
        val st = _state.value
        val room = st.room ?: return
        if (!canControl(st, room)) return
        val displayName = resolvedDisplayName("Listener")
        val nextItem = WidditQueueItem(
            id = sharedId(track).ifBlank { return },
            title = track.title,
            artist = track.artist,
            album = track.album,
            artworkUrl = sharedCover(track),
            durationMs = track.durationMs,
            source = if (!track.videoId.isNullOrBlank()) "stream" else "local",
            addedByUid = "",
            addedByName = displayName,
        )
        editSharedQueue(room) { (it + nextItem).take(WidditProtocol.MAX_SHARED_QUEUE) }
    }

    fun removeFromSharedQueue(index: Int) {
        val st = _state.value
        val room = st.room ?: return
        if (!canControl(st, room)) return
        val expected = room.typedSharedQueue().getOrNull(index) ?: return
        editSharedQueue(room) { current ->
            if (current.getOrNull(index) == expected) current.filterIndexed { i, _ -> i != index } else current
        }
    }

    fun playFromSharedQueue(item: WidditQueueItem) {
        val st = _state.value
        val room = st.room ?: return
        if (canControl(st, room) && item in room.typedSharedQueue()) playRequest(item)
    }

    /** Called on the player thread only at a committed skip or handoff, never by a preload. */
    internal fun consumeSharedPrefix(count: Int) {
        val st = _state.value
        val room = st.room ?: return
        if (st.role != WidditRoomRole.HOST || count <= 0) return
        val prefix = room.typedSharedQueue().take(count)
        editSharedQueue(room) { it.afterWidditPrefix(prefix) }
    }

    internal fun publishCommand() {
        val track = getCurrentTrack() ?: return
        val local = WidditLocalPlayback(track.id, track.title, track.artist, getIsPlaying(), getPositionMs())
        echo.committed(local, SystemClock.elapsedRealtime())
        broadcastLocalPlaybackState(track, local.playing, local.positionMs)
    }

    private fun broadcastLocalPlaybackState(track: LibraryTrack?, playing: Boolean, positionMs: Long) {
        val st = _state.value
        val room = st.room ?: return
        if (!canControl(st, room)) return

        val trackId = sharedId(track).take(160)
        val epoch = System.currentTimeMillis()
        val position = positionMs.coerceIn(0L, 86_400_000L)
        playbackHistory.remember("$trackId|$playing|$position|$epoch")

        if (st.transport == WidditSyncTransport.CUSTOM_WEBSOCKET) {
            val updated = room.copy(
                trackId = trackId,
                trackTitle = track?.title.orEmpty(),
                trackArtist = track?.artist.orEmpty(),
                trackAlbum = track?.album.orEmpty(),
                trackArtworkUrl = sharedCover(track),
                trackDurationMs = track?.durationMs ?: 0L,
                trackSource = if (track == null) "none" else if (!track.videoId.isNullOrBlank()) "stream" else "local",
                playing = playing,
                positionMs = position,
                playbackEpochMs = epoch,
            )
            _state.update { it.copy(room = updated) }
            wsRelay.sendPlaybackUpdate(updated)
            return
        }

        scope.launch {
            repo.updatePlaybackState(
                roomCode = room.roomCode,
                trackId = trackId,
                trackTitle = track?.title.orEmpty(),
                trackArtist = track?.artist.orEmpty(),
                trackAlbum = track?.album.orEmpty(),
                trackArtworkUrl = sharedCover(track),
                trackDurationMs = track?.durationMs ?: 0L,
                trackSource = if (track == null) "none" else if (!track.videoId.isNullOrBlank()) "stream" else "local",
                playing = playing,
                positionMs = position,
                playbackEpochMs = epoch,
            )
        }
    }

    fun leaveOrEndRoom() {
        val st = _state.value
        if (st.pendingRoomCode != null) return cancelPendingJoin()
        val room = st.room
        detachAllListeners()
        wsRelay.disconnect()

        if (room != null && st.transport == WidditSyncTransport.FIRESTORE_CLOUD) {
            val repository = repo
            launchDetachedWidditLeave(leaveScope) { repository.leaveRoom(room) }
        }
        if (st.active) onRoomChanged(WidditSessionUiState())
        _state.update {
            it.copy(
                room = null,
                role = WidditRoomRole.NONE,
                pendingRoomCode = null,
                pendingHostName = null,
                incomingRequests = emptyList(),
                busy = false,
                statusMessage = "Left Widdit room — personal queue restored",
                personalQueuePreservedCount = 0,
            )
        }
    }

    suspend fun cleanupBeforeSignOut() {
        val st = _state.value
        val room = st.room
        detachAllListeners()
        wsRelay.disconnect()
        if (st.active) onRoomChanged(WidditSessionUiState())
        _state.update {
            it.copy(
                busy = true,
                room = null,
                role = WidditRoomRole.NONE,
                pendingRoomCode = null,
                pendingHostName = null,
                incomingRequests = emptyList(),
                statusMessage = null,
                personalQueuePreservedCount = 0,
            )
        }
        try {
            cancelJoinJob?.join()
            st.pendingRoomCode?.let { repo.cancelJoinRequest(it) }
            if (room != null && st.transport == WidditSyncTransport.FIRESTORE_CLOUD) {
                repo.leaveRoom(room)
            }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    private val queueWrites = Mutex()
    private val queueState = WidditSharedQueueState()

    private fun editSharedQueue(room: WidditRoom, change: (List<WidditQueueItem>) -> List<WidditQueueItem>) {
        val updated = room.copy(sharedQueue = WidditProtocol.sanitizeQueueForFirestore(change(room.typedSharedQueue())))
        if (updated.sharedQueue == room.sharedQueue) return
        // Advance locally before another Next press. Serialize cloud transactions so a
        // concurrent append survives, even if the host takes two requests in a row.
        val cloud = _state.value.transport == WidditSyncTransport.FIRESTORE_CLOUD
        if (cloud) queueState.beginEdit(room, updated)
        acceptRoom(updated, _state.value.role)
        if (!cloud) {
            wsRelay.sendPlaybackUpdate(updated)
            return
        }
        val version = relayVersion
        scope.launch {
            queueWrites.withLock {
                if (version != relayVersion) return@withLock
                val result = repo.updateSharedQueue(room.roomCode, change)
                if (version != relayVersion) return@withLock
                val confirmedQueue = result.getOrNull()
                if (confirmedQueue != null) {
                    val applied = queueState.onEditSuccess(updated, confirmedQueue) ?: return@withLock
                    val live = _state.value.room ?: return@withLock
                    acceptRoom(live.copy(sharedQueue = applied), _state.value.role)
                } else {
                    val reverted = queueState.onEditFailure(updated) ?: return@withLock
                    val live = _state.value.room ?: return@withLock
                    acceptRoom(live.copy(sharedQueue = reverted), _state.value.role)
                    _state.update { it.copy(errorMessage = "Could not sync the shared queue.") }
                }
            }
        }
    }

    private fun attachRoomListener(roomCode: String, role: WidditRoomRole) {
        roomJob?.cancel()
        roomJob = scope.launch {
            repo.observeRoom(roomCode)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _state.update {
                        it.copy(errorMessage = (firestoreError ?: error).localizedMessage ?: "Widdit room sync error")
                    }
                    // A terminal listener failure must also stop the playback publisher.
                    emit(null)
                }
                .collectLatest { room ->
                    if (room == null || !room.activeRoom()) {
                        detachAllListeners()
                        if (_state.value.active) onRoomChanged(WidditSessionUiState())
                        _state.update {
                            it.copy(
                                room = null,
                                role = WidditRoomRole.NONE,
                                incomingRequests = emptyList(),
                                statusMessage = "Widdit party ended — personal queue restored",
                                personalQueuePreservedCount = 0,
                            )
                        }
                        return@collectLatest
                    }
                    acceptRoom(queueState.onSnapshot(room), role)
                    applyRemoteSyncIfNew(room)
                }
        }
    }

    private fun attachJoinRequestsListener(roomCode: String) {
        requestsJob?.cancel()
        requestsJob = scope.launch {
            repo.observeJoinRequests(roomCode)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _state.update {
                        it.copy(errorMessage = (firestoreError ?: error).localizedMessage ?: "Join request listener error")
                    }
                }
                .collectLatest { requests ->
                    _state.update { it.copy(incomingRequests = requests) }
                }
        }
    }

    private fun watchMyJoinApproval(roomCode: String) {
        joinWatchJob?.cancel()
        joinWatchJob = scope.launch {
            repo.observeMyJoinRequest(roomCode)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _state.update {
                        it.copy(
                            pendingRoomCode = null,
                            pendingHostName = null,
                            errorMessage = (firestoreError ?: error).localizedMessage ?: "Join approval error",
                        )
                    }
                }
                .collectLatest { req ->
                    when (req?.requestStatus) {
                        "approved" -> {
                            joinWatchJob?.cancel()
                            _state.update {
                                it.copy(
                                    pendingRoomCode = null,
                                    pendingHostName = null,
                                    role = WidditRoomRole.GUEST,
                                    statusMessage = "Approved! Joined Widdit room $roomCode",
                                )
                            }
                            attachRoomListener(roomCode, WidditRoomRole.GUEST)
                        }
                        "declined" -> {
                            joinWatchJob?.cancel()
                            _state.update {
                                it.copy(
                                    pendingRoomCode = null,
                                    pendingHostName = null,
                                    errorMessage = "Host declined your request to join $roomCode.",
                                    personalQueuePreservedCount = 0,
                                )
                            }
                        }
                        null -> {
                            joinWatchJob?.cancel()
                            _state.update { it.copy(pendingRoomCode = null, pendingHostName = null, statusMessage = null) }
                        }
                    }
                }
        }
    }

    // OkHttp callbacks may arrive after disconnect. Apply them on the player's scope only for this room.
    private fun receiveRelayRoom(version: Long, code: String, room: WidditRoom) {
        scope.launch {
            if (version != relayVersion || room.roomCode != code) return@launch
            if (!room.activeRoom()) return@launch leaveOrEndRoom()
            if (playbackHistory.stale(room)) return@launch
            acceptRoom(room, _state.value.role)
            applyRemoteSyncIfNew(room)
        }
    }

    private fun relayStatus(version: Long, message: String) {
        scope.launch {
            if (version == relayVersion) _state.update { it.copy(statusMessage = message) }
        }
    }

    private fun applyRemoteSyncIfNew(room: WidditRoom) {
        // Restarting the same song or seeking to the same timestamp again is a new command.
        if (!playbackHistory.accept(room)) return
        val position = WidditProtocol.computeExpectedPositionMs(
            room.positionMs, room.playbackEpochMs, room.playing, room.trackDurationMs,
        )
        echo.received(
            WidditLocalPlayback(room.trackId, room.trackTitle, room.trackArtist, room.playing, position),
            SystemClock.elapsedRealtime(),
        )
        applyRemoteSync(room)
    }

    private fun acceptRoom(room: WidditRoom, role: WidditRoomRole) {
        _state.update {
            it.copy(room = room, role = role, errorMessage = null,
                personalQueuePreservedCount = if (it.active) it.personalQueuePreservedCount else personalQueueSize())
        }
        onRoomChanged(_state.value)
    }

    private fun detachAllListeners() {
        relayVersion++
        queueState.reset()
        // Reset synchronously here: the active collector can start after the first room snapshot.
        echo.reset()
        playbackHistory.reset()
        roomJob?.cancel()
        roomJob = null
        requestsJob?.cancel()
        requestsJob = null
        joinWatchJob?.cancel()
        joinWatchJob = null
    }
}
