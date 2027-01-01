package app.dazzit.player.integrations

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.util.concurrent.TimeUnit

@Serializable
enum class DiscordOnlineStatus(
    val wireValue: String?,
    val label: String,
) {
    ONLINE("online", "Online"),
    IDLE("idle", "Idle"),
    DND("dnd", "Do Not Disturb"),
    INVISIBLE("invisible", "Invisible"),
    UNCHANGED(null, "Unchanged"),
}

@Serializable
data class DiscordPresenceConfig(
    val enabled: Boolean = false,
    val appName: String = "Dazz It!",
    val detailsTemplate: String = "{title}",
    val stateTemplate: String = "{artist}",
    val largeTextTemplate: String = "{album}, {codec} {sampleRate}",
    val showTimestamps: Boolean = true,
    val showCodecBadge: Boolean = true,
    val playingStatus: DiscordOnlineStatus = DiscordOnlineStatus.ONLINE,
    val pausedStatus: DiscordOnlineStatus = DiscordOnlineStatus.IDLE,
    val clearActivityOnPause: Boolean = false,
    val applicationId: String = DEFAULT_APPLICATION_ID,
) {
    companion object {
        const val DEFAULT_APPLICATION_ID = "1585184957175963750"
        const val OAUTH2_REDIRECT_URI = "discord-$DEFAULT_APPLICATION_ID:/authorize/callback"

        private val oauthStateGuard = app.dazzit.player.stream.OAuthStateGuard()

        @Volatile
        var lastPkceVerifier: String = ""
            private set

        fun newOAuthState(): String = oauthStateGuard.issue()

        fun consumeOAuthState(received: String?): Boolean = oauthStateGuard.consume(received)

        fun clearPkceVerifier() {
            lastPkceVerifier = ""
        }

        fun buildOAuth2AuthorizeUrl(applicationId: String, state: String): String {
            val id = applicationId.trim().ifBlank { DEFAULT_APPLICATION_ID }
            val redirectUri = if (id == DEFAULT_APPLICATION_ID) OAUTH2_REDIRECT_URI else "discord-$id:/authorize/callback"
            val safeState = if (state.isNotBlank()) state.also { oauthStateGuard.record(it) } else oauthStateGuard.issue()
            val randomBytes = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            val verifier = android.util.Base64.encodeToString(
                randomBytes,
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
            )
            lastPkceVerifier = verifier
            val challengeBytes = java.security.MessageDigest.getInstance("SHA-256")
                .digest(verifier.toByteArray(Charsets.US_ASCII))
            val challenge = android.util.Base64.encodeToString(
                challengeBytes,
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
            )
            val encodedRedirect = java.net.URLEncoder.encode(redirectUri, "UTF-8")
            val encodedScope = java.net.URLEncoder.encode("identify", "UTF-8")
            val encodedState = java.net.URLEncoder.encode(safeState, "UTF-8")
            return "https://discord.com/oauth2/authorize?client_id=$id&response_type=code&redirect_uri=$encodedRedirect&scope=$encodedScope&state=$encodedState&code_challenge=$challenge&code_challenge_method=S256"
        }
    }
}

enum class DiscordConnectionState(val label: String) {
    DISCONNECTED("Disconnected"),
    CONNECTING("Connecting…"),
    CONNECTED("Connected"),
    ERROR("Error"),
}

data class DiscordStatusSnapshot(
    val connectionState: DiscordConnectionState = DiscordConnectionState.DISCONNECTED,
    val hasToken: Boolean = false,
    val discordUsername: String? = null,
    val activeStatusLabel: String = "Offline",
    val lastError: String? = null,
)

/**
 * Pure, testable template formatter and Discord Gateway v10 OP 3 Presence payload builder.
 */
object DiscordPresenceProtocol {
    const val GATEWAY_URL = "wss://gateway.discord.gg/?v=10&encoding=json"

    fun formatTemplate(template: String, track: LibraryTrack?): String {
        if (track == null) return ""
        val khz = if (track.format.sampleRate % 1000 == 0) {
            "${track.format.sampleRate / 1000}kHz"
        } else {
            String.format(java.util.Locale.US, "%.1fkHz", track.format.sampleRate / 1000f)
        }
        return template
            .replace("{title}", track.title)
            .replace("{artist}", track.artist)
            .replace("{album}", track.album.ifBlank { track.title })
            .replace("{codec}", track.codec.name)
            .replace("{sampleRate}", khz)
            .replace("{bitDepth}", "${track.format.bitDepth}-bit")
            .replace(Regex("(\\s+·|,)\\s*$"), "")
            .trim()
            .take(128)
    }

    /**
     * Builds a Discord Gateway OP 3 Presence Update JSON payload.
     */
    fun buildPresenceUpdatePayload(
        config: DiscordPresenceConfig,
        track: LibraryTrack?,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): JSONObject {
        val targetStatus = if (isPlaying) {
            config.playingStatus.wireValue ?: "online"
        } else {
            config.pausedStatus.wireValue ?: "online"
        }

        val activities = JSONArray()
        val shouldIncludeActivity = track != null && (isPlaying || !config.clearActivityOnPause)
        if (shouldIncludeActivity && track != null) {
            val details = formatTemplate(config.detailsTemplate, track).ifBlank { track.title }
            val state = formatTemplate(config.stateTemplate, track).ifBlank { track.artist }
            val activity = JSONObject()
                .put("name", config.appName.ifBlank { "Dazz It!" }.take(128))
                .put("type", 2) // 2 = Listening
                .put("details", details)
                .put("state", state)

            if (config.applicationId.isNotBlank()) {
                activity.put("application_id", config.applicationId.trim())
            }

            if (config.showTimestamps && isPlaying && durationMs > 0L) {
                val startEpoch = (nowEpochMs - positionMs.coerceAtLeast(0L)).coerceAtLeast(0L)
                val endEpoch = startEpoch + durationMs.coerceAtLeast(positionMs)
                activity.put(
                    "timestamps",
                    JSONObject()
                        .put("start", startEpoch)
                        .put("end", endEpoch),
                )
            }

            if (config.showCodecBadge) {
                val largeText = formatTemplate(config.largeTextTemplate, track)
                if (largeText.isNotBlank()) {
                    activity.put("assets", JSONObject().put("large_text", largeText))
                }
            }
            activities.put(activity)
        }

        val afk = !isPlaying && config.pausedStatus == DiscordOnlineStatus.IDLE
        val d = JSONObject()
            .put("since", if (afk) nowEpochMs else JSONObject.NULL)
            .put("activities", activities)
            .put("status", targetStatus)
            .put("afk", afk)

        return JSONObject()
            .put("op", 3)
            .put("d", d)
    }

    fun buildIdentifyPayload(token: String, initialPresence: JSONObject? = null): JSONObject {
        val properties = JSONObject()
            .put("os", "android")
            .put("browser", "Dazz It!")
            .put("device", "Dazz It!")
        val d = JSONObject()
            .put("token", token.trim())
            .put("intents", 0)
            .put("properties", properties)
        if (initialPresence != null) {
            d.put("presence", initialPresence.getJSONObject("d"))
        }
        return JSONObject()
            .put("op", 2)
            .put("d", d)
    }
}

class EncryptedDiscordTokenStore(context: Context) {
    private val appContext = context.applicationContext

    @Volatile
    private var memoryToken: String? = null

    private val encryptedPrefs: SharedPreferences? by lazy {
        app.dazzit.player.data.SecurePrefsFactory.openOrNull(appContext, "dazzit_discord_secure")
    }

    fun loadToken(): String? {
        val prefs = encryptedPrefs ?: return memoryToken
        return prefs.getString(KEY_DISCORD_TOKEN, null)?.takeIf { it.isNotBlank() } ?: memoryToken
    }

    fun saveToken(token: String) {
        val clean = token.trim()
        memoryToken = clean.takeIf { it.isNotEmpty() }
        encryptedPrefs?.edit()?.putString(KEY_DISCORD_TOKEN, clean)?.apply()
    }

    fun clearToken() {
        memoryToken = null
        encryptedPrefs?.edit()?.remove(KEY_DISCORD_TOKEN)?.apply()
    }

    private companion object {
        const val KEY_DISCORD_TOKEN = "discord_gateway_token"
    }
}

/**
 * Discord Gateway v10 WebSocket client managing heartbeats, Identify, custom Listening
 * Rich Presence (OP 3), and automatic status transitions between playing and paused/idle.
 */
class DiscordPresenceClient(
    context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(app.dazzit.player.net.SecureDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build(),
    private val gatewayUrl: String = DiscordPresenceProtocol.GATEWAY_URL,
) {
    private val appContext = context.applicationContext
    private val tokenStore = EncryptedDiscordTokenStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _status = MutableStateFlow(
        run {
            val initialHasToken = tokenStore.loadToken() != null
            DiscordStatusSnapshot(
                connectionState = if (initialHasToken) DiscordConnectionState.CONNECTED else DiscordConnectionState.DISCONNECTED,
                hasToken = initialHasToken,
                activeStatusLabel = if (initialHasToken) "Linked (OAuth2)" else "Offline",
            )
        },
    )
    val status: StateFlow<DiscordStatusSnapshot> = _status.asStateFlow()

    @Volatile
    private var config: DiscordPresenceConfig = DiscordPresenceConfig()

    @Volatile
    private var currentTrack: LibraryTrack? = null

    @Volatile
    private var isPlaying: Boolean = false

    @Volatile
    private var positionMs: Long = 0L

    @Volatile
    private var durationMs: Long = 0L

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var lastSequence: Int? = null

    @Volatile
    private var heartbeatJob: Job? = null

    @Volatile
    private var reconnectJob: Job? = null

    fun setToken(rawToken: String) {
        tokenStore.saveToken(rawToken)
        val has = tokenStore.loadToken() != null
        _status.value = _status.value.copy(hasToken = has, lastError = null)
        if (has && config.enabled) {
            reconnectNow()
        } else if (!has) {
            disconnect()
        }
    }

    fun clearToken() {
        tokenStore.clearToken()
        disconnect()
        _status.value = DiscordStatusSnapshot(hasToken = false)
    }

    /**
     * Exchanges an official Discord OAuth2 PKCE authorization code for an access token
     * and fetches the signed-in user's display name via /api/v10/users/@me.
     */
    fun exchangeOAuthCode(code: String) {
        val verifier = DiscordPresenceConfig.lastPkceVerifier
        DiscordPresenceConfig.clearPkceVerifier()
        if (code.isBlank() || verifier.isBlank()) {
            _status.value = _status.value.copy(
                connectionState = DiscordConnectionState.ERROR,
                lastError = "Missing OAuth2 code or PKCE verifier — try signing in again.",
            )
            return
        }
        val appId = config.applicationId.trim().ifBlank { DiscordPresenceConfig.DEFAULT_APPLICATION_ID }
            .let { if (it == "1210000000000000000") DiscordPresenceConfig.DEFAULT_APPLICATION_ID else it }
        val redirectUri = if (appId == DiscordPresenceConfig.DEFAULT_APPLICATION_ID) {
            DiscordPresenceConfig.OAUTH2_REDIRECT_URI
        } else {
            "discord-$appId:/authorize/callback"
        }
        _status.value = _status.value.copy(
            connectionState = DiscordConnectionState.CONNECTING,
            lastError = null,
        )
        scope.launch(Dispatchers.IO) {
            try {
                val formBody = okhttp3.FormBody.Builder()
                    .add("client_id", appId)
                    .add("grant_type", "authorization_code")
                    .add("code", code)
                    .add("redirect_uri", redirectUri)
                    .add("code_verifier", verifier)
                    .build()
                val req = Request.Builder()
                    .url("https://discord.com/api/v10/oauth2/token")
                    .post(formBody)
                    .build()
                val tokenResp = httpClient.newCall(req).execute()
                val tokenJsonStr = tokenResp.body?.string().orEmpty()
                if (!tokenResp.isSuccessful) {
                    app.dazzit.player.hardware.PlaybackDiagnosticsLog.record("DISCORD_OAUTH_ERR", "HTTP ${tokenResp.code}: ${tokenJsonStr.take(240)}")
                    _status.value = _status.value.copy(
                        connectionState = DiscordConnectionState.ERROR,
                        lastError = "Discord OAuth2 failed (HTTP ${tokenResp.code})",
                    )
                    return@launch
                }
                val accessToken = JSONObject(tokenJsonStr).optString("access_token")
                if (accessToken.isBlank()) {
                    _status.value = _status.value.copy(
                        connectionState = DiscordConnectionState.ERROR,
                        lastError = "Discord did not return an access token.",
                    )
                    return@launch
                }
                tokenStore.saveToken(accessToken)
                val meReq = Request.Builder()
                    .url("https://discord.com/api/v10/users/@me")
                    .header("Authorization", "Bearer $accessToken")
                    .build()
                val meResp = httpClient.newCall(meReq).execute()
                val meJson = if (meResp.isSuccessful) JSONObject(meResp.body?.string().orEmpty()) else null
                val username = meJson?.optString("global_name")?.takeIf { it.isNotBlank() }
                    ?: meJson?.optString("username")?.takeIf { it.isNotBlank() }
                    ?: "Discord User"
                _status.value = DiscordStatusSnapshot(
                    connectionState = DiscordConnectionState.CONNECTED,
                    hasToken = true,
                    discordUsername = username,
                    activeStatusLabel = "Signed in (OAuth2)",
                    lastError = null,
                )
            } catch (e: Exception) {
                _status.value = _status.value.copy(
                    connectionState = DiscordConnectionState.ERROR,
                    lastError = e.message ?: "Discord sign-in failed",
                )
            }
        }
    }

    fun updateConfig(newConfig: DiscordPresenceConfig) {
        val wasEnabled = config.enabled
        config = newConfig
        if (!newConfig.enabled) {
            DiscordSocialRpcBridge.disconnect(appContext)
            disconnect()
            return
        }
        // Push Rich Presence immediately on app start ("Navigating Dazz It!" when idle)
        DiscordSocialRpcBridge.updateActivity(
            context = appContext,
            config = newConfig,
            track = currentTrack,
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
        )
        if (tokenStore.loadToken() == null) {
            _status.value = _status.value.copy(
                connectionState = DiscordConnectionState.DISCONNECTED,
                hasToken = false,
            )
            return
        }
        if (!wasEnabled || webSocket == null) {
            connectIfNeeded()
        } else {
            pushPresenceUpdate()
        }
    }

    fun onPlaybackChanged(
        track: LibraryTrack?,
        playing: Boolean,
        posMs: Long,
        durMs: Long,
    ) {
        currentTrack = track
        isPlaying = playing
        positionMs = posMs
        durationMs = durMs

        if (!config.enabled) return
        // Official Discord Social SDK native RPC (direct IPC to com.discord/.socialrpc.DiscordRpcService)
        DiscordSocialRpcBridge.updateActivity(
            context = appContext,
            config = config,
            track = track,
            isPlaying = playing,
            positionMs = posMs,
            durationMs = durMs,
        )
        if (tokenStore.loadToken() == null) return
        if (webSocket == null) {
            connectIfNeeded()
        } else {
            pushPresenceUpdate()
        }
    }

    fun connectIfNeeded() {
        val token = tokenStore.loadToken() ?: return
        if (!config.enabled) return
        if (webSocket != null) return

        reconnectJob?.cancel()
        _status.value = _status.value.copy(
            connectionState = DiscordConnectionState.CONNECTING,
            hasToken = true,
            lastError = null,
        )
        val req = Request.Builder()
            .url(gatewayUrl)
            .header("User-Agent", "DazzIt/1.0")
            .build()
        webSocket = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(ws: WebSocket, text: String) {
                handleGatewayMessage(ws, token, text)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                cleanupSocket(ws)
                if (config.enabled && tokenStore.loadToken() != null && code != 4004) {
                    scheduleReconnect()
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                cleanupSocket(ws)
                _status.value = _status.value.copy(
                    connectionState = DiscordConnectionState.ERROR,
                    lastError = t.message ?: "Discord Gateway disconnected",
                )
                if (config.enabled && tokenStore.loadToken() != null) {
                    scheduleReconnect()
                }
            }
        })
    }

    fun disconnect() {
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        webSocket?.close(1000, "Client disabled")
        webSocket = null
        lastSequence = null
        _status.value = _status.value.copy(
            connectionState = DiscordConnectionState.DISCONNECTED,
            hasToken = tokenStore.loadToken() != null,
            activeStatusLabel = "Offline",
        )
    }

    private fun reconnectNow() {
        disconnect()
        connectIfNeeded()
    }

    private fun cleanupSocket(ws: WebSocket) {
        if (webSocket === ws) {
            webSocket = null
            heartbeatJob?.cancel()
        }
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(5_000L)
            if (isActive && config.enabled && tokenStore.loadToken() != null) {
                connectIfNeeded()
            }
        }
    }

    private fun handleGatewayMessage(ws: WebSocket, token: String, raw: String) {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (!obj.isNull("s")) {
            lastSequence = obj.optInt("s")
        }
        when (obj.optInt("op", -1)) {
            10 -> { // Hello
                val intervalMs = obj.optJSONObject("d")?.optLong("heartbeat_interval", 41_250L) ?: 41_250L
                startHeartbeatLoop(ws, intervalMs.coerceIn(5_000L, 120_000L))
                val initialPresence = DiscordPresenceProtocol.buildPresenceUpdatePayload(
                    config = config,
                    track = currentTrack,
                    isPlaying = isPlaying,
                    positionMs = positionMs,
                    durationMs = durationMs,
                )
                ws.send(DiscordPresenceProtocol.buildIdentifyPayload(token, initialPresence).toString())
            }
            1 -> sendHeartbeat(ws)
            0 -> { // Dispatch
                val t = obj.optString("t")
                if (t == "READY") {
                    val userName = obj.optJSONObject("d")?.optJSONObject("user")?.optString("username")
                        ?.takeIf { it.isNotBlank() }
                    _status.value = _status.value.copy(
                        connectionState = DiscordConnectionState.CONNECTED,
                        discordUsername = userName,
                        activeStatusLabel = currentActiveStatusLabel(),
                        lastError = null,
                    )
                    pushPresenceUpdate()
                }
            }
            7 -> { // Reconnect
                ws.close(4000, "Server requested reconnect")
            }
            9 -> { // Invalid Session
                ws.close(4001, "Invalid session")
            }
        }
    }

    private fun startHeartbeatLoop(ws: WebSocket, intervalMs: Long) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            delay(intervalMs / 2L)
            while (isActive && webSocket === ws) {
                sendHeartbeat(ws)
                delay(intervalMs)
            }
        }
    }

    private fun sendHeartbeat(ws: WebSocket) {
        val payload = JSONObject()
            .put("op", 1)
            .put("d", lastSequence ?: JSONObject.NULL)
        ws.send(payload.toString())
    }

    private fun pushPresenceUpdate() {
        val ws = webSocket ?: return
        val payload = DiscordPresenceProtocol.buildPresenceUpdatePayload(
            config = config,
            track = currentTrack,
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
        )
        ws.send(payload.toString())
        _status.value = _status.value.copy(activeStatusLabel = currentActiveStatusLabel())
    }

    private fun currentActiveStatusLabel(): String =
        if (isPlaying) config.playingStatus.label else config.pausedStatus.label
}
