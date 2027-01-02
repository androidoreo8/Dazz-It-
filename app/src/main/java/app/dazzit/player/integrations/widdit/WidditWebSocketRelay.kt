package app.dazzit.player.integrations.widdit

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal fun widditRelayRequest(raw: String): Request? {
    val url = raw.trim()
    if (!url.startsWith("ws://") && !url.startsWith("wss://")) return null
    return try {
        Request.Builder().url(url).build()
    } catch (_: IllegalArgumentException) {
        null
    }
}

/**
 * Lightweight optional WebSocket party relay client for self-hosted Widdit servers.
 * Mirrors the same room/playback/shared-queue contract as Firestore cloud rooms.
 */
class WidditWebSocketRelay(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(app.dazzit.player.net.SecureDns)
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build(),
) {
    private var socket: WebSocket? = null
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun connect(
        request: Request,
        roomCode: String,
        userId: String,
        displayName: String,
        asHost: Boolean,
        onRoomSync: (WidditRoom) -> Unit,
        onStatus: (String) -> Unit,
        initialRoom: WidditRoom? = null,
    ) {
        disconnect()
        _lastError.value = null
        socket = httpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    _connected.value = true
                    val hello = JSONObject().apply {
                        put("type", if (asHost) "host_room" else "join_room")
                        put("roomCode", roomCode)
                        put("userId", userId)
                        put("displayName", displayName)
                    }
                    webSocket.send(hello.toString())
                    initialRoom?.let { sendPlaybackUpdate(it, webSocket) }
                    onStatus("Connected to custom Widdit server")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val json = JSONObject(text)
                        when (json.optString("type")) {
                            "room_state", "sync" -> {
                                val membersArr = json.optJSONArray("memberUids") ?: JSONArray()
                                val memberUids = (0 until membersArr.length()).mapNotNull {
                                    membersArr.optString(it).takeIf { s -> s.isNotBlank() }
                                }.take(WidditProtocol.MAX_MEMBERS)
                                val namesObj = json.optJSONObject("memberNames")
                                val memberNames = buildMap<String, String> {
                                    namesObj?.keys()?.forEach { key ->
                                        put(key, namesObj.optString(key, "Listener"))
                                    }
                                }
                                val queueArr = json.optJSONArray("sharedQueue") ?: JSONArray()
                                val sharedQueue = (0 until queueArr.length()).mapNotNull { idx ->
                                    val item = queueArr.optJSONObject(idx) ?: return@mapNotNull null
                                    WidditQueueItem(
                                        id = item.optString("id"),
                                        title = item.optString("title"),
                                        artist = item.optString("artist"),
                                        album = item.optString("album"),
                                        artworkUrl = item.optString("artworkUrl"),
                                        durationMs = item.optLong("durationMs", 0L),
                                        source = item.optString("source", "stream"),
                                        addedByUid = item.optString("addedByUid"),
                                        addedByName = item.optString("addedByName"),
                                    ).toFirestoreMap()
                                }
                                val room = WidditRoom(
                                    roomCode = json.optString("roomCode", roomCode),
                                    hostUid = json.optString("hostUid", userId),
                                    hostName = json.optString("hostName", displayName),
                                    roomStatus = json.optString("roomStatus", "active"),
                                    allowGuestControl = json.optBoolean("allowGuestControl", false),
                                    memberUids = memberUids.ifEmpty { listOf(userId) },
                                    memberNames = memberNames.ifEmpty { mapOf(userId to displayName) },
                                    trackId = json.optString("trackId"),
                                    trackTitle = json.optString("trackTitle"),
                                    trackArtist = json.optString("trackArtist"),
                                    trackAlbum = json.optString("trackAlbum"),
                                    trackArtworkUrl = json.optString("trackArtworkUrl"),
                                    trackDurationMs = json.optLong("trackDurationMs", 0L),
                                    trackSource = json.optString("trackSource", "none"),
                                    playing = json.optBoolean("playing", false),
                                    positionMs = json.optLong("positionMs", 0L),
                                    playbackEpochMs = json.optLong("playbackEpochMs", System.currentTimeMillis()),
                                    sharedQueue = sharedQueue,
                                )
                                onRoomSync(room)
                            }
                            "error" -> {
                                _lastError.value = json.optString("message", "Relay server error")
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    _connected.value = false
                    _lastError.value = t.localizedMessage ?: "WebSocket connection failed"
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    _connected.value = false
                }
            },
        )
    }

    fun sendPlaybackUpdate(room: WidditRoom) {
        sendPlaybackUpdate(room, socket ?: return)
    }

    private fun sendPlaybackUpdate(room: WidditRoom, ws: WebSocket) {
        val payload = JSONObject().apply {
            put("type", "sync")
            put("roomCode", room.roomCode)
            put("hostUid", room.hostUid)
            put("hostName", room.hostName)
            put("roomStatus", room.roomStatus)
            put("allowGuestControl", room.allowGuestControl)
            put("trackId", room.trackId)
            put("trackTitle", room.trackTitle)
            put("trackArtist", room.trackArtist)
            put("trackAlbum", room.trackAlbum)
            put("trackArtworkUrl", room.trackArtworkUrl)
            put("trackDurationMs", room.trackDurationMs)
            put("trackSource", room.trackSource)
            put("playing", room.playing)
            put("positionMs", room.positionMs)
            put("playbackEpochMs", room.playbackEpochMs)
            put("sharedQueue", JSONArray(room.sharedQueue.map { JSONObject(it) }))
        }
        ws.send(payload.toString())
    }

    fun disconnect() {
        runCatching { socket?.close(1000, "Left Widdit room") }
        socket = null
        _connected.value = false
        _lastError.update { null }
    }
}
