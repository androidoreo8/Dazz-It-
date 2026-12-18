package app.dazzit.player.integrations

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.TreeMap
import java.util.concurrent.TimeUnit

data class AudioscrobblerCredentials(
    val username: String,
    val sessionKey: String,
    val apiKey: String,
    val apiSecret: String,
)

/**
 * Pure, deterministic protocol helpers for Audioscrobbler v2 (Last.fm & Libre.fm),
 * ListenBrainz v1 JSON formatting, and customizable cumulative scrobble threshold calculation.
 */
object ScrobbleProtocol {
    const val MIN_DURATION_MS = 30_000L
    const val MAX_THRESHOLD_CAP_MS = 240_000L
    const val LASTFM_ENDPOINT = "https://ws.audioscrobbler.com/2.0/"
    const val LIBREFM_ENDPOINT = "https://libre.fm/2.0/"
    const val LISTENBRAINZ_BASE = "https://api.listenbrainz.org"

    /**
     * Returns required real-playback milliseconds before scrobbling:
     * `min(durationMs * thresholdPercent / 100, 240_000ms)` for tracks >= 30s.
     */
    fun requiredPlayMs(durationMs: Long, thresholdPercent: Int): Long {
        if (durationMs < MIN_DURATION_MS) return Long.MAX_VALUE
        val pct = thresholdPercent.coerceIn(25, 90)
        return minOf((durationMs * pct) / 100L, MAX_THRESHOLD_CAP_MS)
    }

    fun shouldScrobbleTrack(playedMs: Long, durationMs: Long, thresholdPercent: Int): Boolean {
        if (durationMs < MIN_DURATION_MS) return false
        return playedMs >= requiredPlayMs(durationMs, thresholdPercent)
    }

    /**
     * Computes Audioscrobbler `api_sig`:
     * Sort parameter keys alphabetically (excluding `format` and `callback`), concatenate
     * `<key><value>`, append [secret], and return lowercase 32-char MD5 hex.
     */
    fun computeApiSignature(params: Map<String, String>, secret: String): String {
        val sorted = TreeMap<String, String>()
        params.forEach { (k, v) ->
            if (k != "format" && k != "callback") {
                sorted[k] = v
            }
        }
        val raw = buildString {
            sorted.forEach { (k, v) ->
                append(k)
                append(v)
            }
            append(secret)
        }
        val digest = MessageDigest.getInstance("MD5")
            .digest(raw.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Builds a ListenBrainz `/1/submit-listens` JSON payload.
     *
     * Note: ListenBrainz requires `"listen_type": "playing_now"` payloads to OMIT `"listened_at"`,
     * whereas `"single"` payloads include `"listened_at"` (epoch seconds).
     */
    fun buildListenBrainzPayload(
        listenType: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        listenedAtEpochSec: Long? = null,
    ): JSONObject {
        val additionalInfo = JSONObject()
            .put("media_player", "Dazz It!")
        if (durationMs > 0L) {
            additionalInfo.put("duration_ms", durationMs)
        }
        val metadata = JSONObject()
            .put("artist_name", artist.ifBlank { "Unknown Artist" })
            .put("track_name", title.ifBlank { "Untitled" })
            .put("additional_info", additionalInfo)
        if (album.isNotBlank()) {
            metadata.put("release_name", album)
        }

        val entry = JSONObject().put("track_metadata", metadata)
        if (listenType != "playing_now" && listenedAtEpochSec != null) {
            entry.put("listened_at", listenedAtEpochSec)
        }
        return JSONObject()
            .put("listen_type", listenType)
            .put("payload", JSONArray().put(entry))
    }
}

class EncryptedScrobbleStore(context: Context) {
    private val appContext = context.applicationContext

    private val encryptedPrefs: SharedPreferences? by lazy {
        try {
            val masterKey = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                "dazzit_scrobble_secrets",
                masterKey,
                appContext,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private val queuePrefs: SharedPreferences =
        appContext.getSharedPreferences("dazzit_scrobble_queue", Context.MODE_PRIVATE)

    @Volatile
    private var memoryLastFm: AudioscrobblerCredentials? = null

    @Volatile
    private var memoryLibreFm: AudioscrobblerCredentials? = null

    @Volatile
    private var memoryListenBrainz: Pair<String, String?>? = null

    private val json = Json { ignoreUnknownKeys = true }

    fun loadAudioscrobbler(service: ScrobbleServiceType): AudioscrobblerCredentials? {
        val fallback = if (service == ScrobbleServiceType.LAST_FM) memoryLastFm else memoryLibreFm
        val prefs = encryptedPrefs ?: return fallback
        val prefix = service.name.lowercase()
        val username = prefs.getString("${prefix}_user", null)?.takeIf { it.isNotBlank() } ?: return fallback
        val sk = prefs.getString("${prefix}_sk", null)?.takeIf { it.isNotBlank() } ?: return fallback
        val apiKey = prefs.getString("${prefix}_api_key", null).orEmpty()
        val secret = prefs.getString("${prefix}_api_secret", null).orEmpty()
        return AudioscrobblerCredentials(username = username, sessionKey = sk, apiKey = apiKey, apiSecret = secret)
    }

    fun saveAudioscrobbler(service: ScrobbleServiceType, creds: AudioscrobblerCredentials) {
        if (service == ScrobbleServiceType.LAST_FM) memoryLastFm = creds else memoryLibreFm = creds
        val prefs = encryptedPrefs ?: return
        val prefix = service.name.lowercase()
        prefs.edit()
            .putString("${prefix}_user", creds.username)
            .putString("${prefix}_sk", creds.sessionKey)
            .putString("${prefix}_api_key", creds.apiKey)
            .putString("${prefix}_api_secret", creds.apiSecret)
            .apply()
    }

    fun clearAudioscrobbler(service: ScrobbleServiceType) {
        if (service == ScrobbleServiceType.LAST_FM) memoryLastFm = null else memoryLibreFm = null
        val prefs = encryptedPrefs ?: return
        val prefix = service.name.lowercase()
        prefs.edit()
            .remove("${prefix}_user")
            .remove("${prefix}_sk")
            .remove("${prefix}_api_key")
            .remove("${prefix}_api_secret")
            .apply()
    }

    fun loadListenBrainz(): Pair<String, String?>? {
        val prefs = encryptedPrefs ?: return memoryListenBrainz
        val token = prefs.getString("lb_token", null)?.takeIf { it.isNotBlank() } ?: return memoryListenBrainz
        val user = prefs.getString("lb_user", null)?.takeIf { it.isNotBlank() }
        return token to user
    }

    fun saveListenBrainz(token: String, username: String?) {
        memoryListenBrainz = token to username
        val prefs = encryptedPrefs ?: return
        prefs.edit()
            .putString("lb_token", token)
            .putString("lb_user", username.orEmpty())
            .apply()
    }

    fun clearListenBrainz() {
        memoryListenBrainz = null
        encryptedPrefs?.edit()?.remove("lb_token")?.remove("lb_user")?.apply()
    }

    @Synchronized
    fun loadQueue(): List<PendingScrobble> {
        val raw = queuePrefs.getString(KEY_QUEUE_JSON, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<PendingScrobble>>(raw) }.getOrElse { emptyList() }
    }

    @Synchronized
    fun saveQueue(items: List<PendingScrobble>) {
        val capped = items.takeLast(500)
        queuePrefs.edit().putString(KEY_QUEUE_JSON, json.encodeToString(capped)).apply()
    }

    private companion object {
        const val KEY_QUEUE_JSON = "pending_scrobbles"
    }
}

/**
 * Unified Last.fm, Libre.fm, and ListenBrainz scrobbling engine with customizable play threshold
 * (25%–90% up to 4-minute cap), Now Playing beacons, and persistent offline retry queue.
 */
class ScrobbleManager(
    context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build(),
    private val lastFmBaseUrl: String = ScrobbleProtocol.LASTFM_ENDPOINT,
    private val libreFmBaseUrl: String = ScrobbleProtocol.LIBREFM_ENDPOINT,
    private val listenBrainzBaseUrl: String = ScrobbleProtocol.LISTENBRAINZ_BASE,
) {
    private val store = EncryptedScrobbleStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueLock = Any()

    private val _status = MutableStateFlow(buildInitialStatus())
    val status: StateFlow<ScrobbleStatusSnapshot> = _status.asStateFlow()

    @Volatile
    private var currentConfig: ScrobbleConfig = ScrobbleConfig()

    // Per-playback-session tracking
    private var activeTrackId: String? = null
    private var activeTrack: LibraryTrack? = null
    private var activeDurationMs: Long = 0L
    private var cumulativePlayedMs: Long = 0L
    private var lastReportedPosMs: Long = 0L
    private var startEpochSec: Long = System.currentTimeMillis() / 1000L
    private var scrobbledCurrentSession: Boolean = false
    private var nowPlayingSentForSession: Boolean = false

    fun updateConfig(config: ScrobbleConfig) {
        currentConfig = config.clamped()
    }

    fun onTrackSelected(track: LibraryTrack, durationMs: Long) {
        if (track.isReferenceTone) {
            activeTrackId = null
            activeTrack = null
            return
        }
        activeTrackId = track.id
        activeTrack = track
        activeDurationMs = if (durationMs > 0L) durationMs else track.durationMs
        cumulativePlayedMs = 0L
        lastReportedPosMs = 0L
        startEpochSec = System.currentTimeMillis() / 1000L
        scrobbledCurrentSession = false
        nowPlayingSentForSession = false

        if (currentConfig.sendNowPlaying && currentConfig.anyEnabled()) {
            nowPlayingSentForSession = true
            scope.launch {
                sendNowPlaying(track, activeDurationMs)
                flushOfflineQueueInternal()
            }
        }
    }

    fun onPositionProgress(track: LibraryTrack, positionMs: Long, durationMs: Long) {
        if (track.isReferenceTone) return
        if (activeTrackId != track.id) {
            onTrackSelected(track, durationMs)
        }
        if (durationMs > 0L) activeDurationMs = durationMs

        val delta = positionMs - lastReportedPosMs
        lastReportedPosMs = positionMs
        if (delta in 1L..2_500L) {
            cumulativePlayedMs += delta
        }

        val cfg = currentConfig
        if (!scrobbledCurrentSession &&
            cfg.anyEnabled() &&
            ScrobbleProtocol.shouldScrobbleTrack(cumulativePlayedMs, activeDurationMs, cfg.thresholdPercent)
        ) {
            scrobbledCurrentSession = true
            val snapshotTrack = activeTrack ?: track
            val ts = startEpochSec
            scope.launch {
                submitTrackScrobble(snapshotTrack, activeDurationMs, ts, cfg)
            }
        }
    }

    suspend fun connectAudioscrobblerWithCredentials(
        service: ScrobbleServiceType,
        username: String,
        password: String,
        apiKey: String,
        apiSecret: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(service == ScrobbleServiceType.LAST_FM || service == ScrobbleServiceType.LIBRE_FM)
            val cleanUser = username.trim()
            val cleanKey = apiKey.trim()
            val cleanSecret = apiSecret.trim()
            require(cleanUser.isNotBlank() && password.isNotBlank()) { "Username and password required" }
            require(cleanKey.isNotBlank() && cleanSecret.isNotBlank()) {
                "${service.displayName} API Key & Shared Secret required"
            }

            val endpoint = if (service == ScrobbleServiceType.LAST_FM) lastFmBaseUrl else libreFmBaseUrl
            val params = mapOf(
                "api_key" to cleanKey,
                "method" to "auth.getMobileSession",
                "password" to password,
                "username" to cleanUser,
            )
            val sig = ScrobbleProtocol.computeApiSignature(params, cleanSecret)
            val form = FormBody.Builder()
                .add("method", "auth.getMobileSession")
                .add("username", cleanUser)
                .add("password", password)
                .add("api_key", cleanKey)
                .add("api_sig", sig)
                .add("format", "json")
                .build()
            val req = Request.Builder()
                .url(endpoint)
                .post(form)
                .header("User-Agent", "DazzIt/1.0")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}: ${extractScrobbleError(body)}")
                }
                val json = JSONObject(body)
                if (json.has("error")) {
                    error(json.optString("message", "Authentication failed (${json.optInt("error")})"))
                }
                val session = json.getJSONObject("session")
                val sk = session.getString("key")
                val name = session.optString("name").ifBlank { cleanUser }
                store.saveAudioscrobbler(
                    service,
                    AudioscrobblerCredentials(
                        username = name,
                        sessionKey = sk,
                        apiKey = cleanKey,
                        apiSecret = cleanSecret,
                    ),
                )
                refreshAccountStatus(service, connected = true, username = name, error = null)
                name
            }
        }.onFailure { err ->
            refreshAccountStatus(service, connected = store.loadAudioscrobbler(service) != null, username = null, error = err.message)
        }
    }

    suspend fun connectListenBrainzToken(rawToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val token = rawToken.trim()
            require(token.isNotBlank()) { "ListenBrainz user token required" }
            val req = Request.Builder()
                .url("${listenBrainzBaseUrl.trimEnd('/')}/1/validate-token")
                .header("Authorization", "Token $token")
                .header("User-Agent", "DazzIt/1.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}: ${extractListenBrainzError(body)}")
                }
                val json = JSONObject(body)
                val valid = json.optBoolean("valid", false)
                if (!valid) {
                    error(json.optString("message", "Invalid ListenBrainz user token"))
                }
                val username = json.optString("user_name").ifBlank { "ListenBrainz User" }
                store.saveListenBrainz(token, username)
                refreshAccountStatus(ScrobbleServiceType.LISTENBRAINZ, connected = true, username = username, error = null)
                username
            }
        }.onFailure { err ->
            refreshAccountStatus(
                ScrobbleServiceType.LISTENBRAINZ,
                connected = store.loadListenBrainz() != null,
                username = null,
                error = err.message,
            )
        }
    }

    fun disconnectService(service: ScrobbleServiceType) {
        when (service) {
            ScrobbleServiceType.LAST_FM,
            ScrobbleServiceType.LIBRE_FM -> store.clearAudioscrobbler(service)
            ScrobbleServiceType.LISTENBRAINZ -> store.clearListenBrainz()
        }
        refreshAccountStatus(service, connected = false, username = null, error = null)
    }

    fun flushOfflineQueueAsync() {
        scope.launch {
            flushOfflineQueueInternal()
        }
    }

    suspend fun flushOfflineQueue(): Int = withContext(Dispatchers.IO) {
        flushOfflineQueueInternal()
    }

    private suspend fun sendNowPlaying(track: LibraryTrack, durationMs: Long) {
        val cfg = currentConfig
        if (cfg.lastFmEnabled) {
            sendAudioscrobblerNowPlaying(ScrobbleServiceType.LAST_FM, track, durationMs)
        }
        if (cfg.libreFmEnabled) {
            sendAudioscrobblerNowPlaying(ScrobbleServiceType.LIBRE_FM, track, durationMs)
        }
        if (cfg.listenBrainzEnabled) {
            sendListenBrainz(
                listenType = "playing_now",
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = durationMs,
                timestampEpochSec = null,
            )
        }
    }

    private suspend fun submitTrackScrobble(
        track: LibraryTrack,
        durationMs: Long,
        timestampEpochSec: Long,
        cfg: ScrobbleConfig,
    ) {
        ScrobbleServiceType.entries.forEach { service ->
            if (!cfg.isServiceEnabled(service)) return@forEach
            val ok = sendSingleScrobble(
                service = service,
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = durationMs,
                timestampEpochSec = timestampEpochSec,
            )
            if (ok.isSuccess) {
                refreshAccountStatus(
                    service = service,
                    connected = true,
                    username = _status.value.accounts[service]?.username,
                    error = null,
                    lastSynced = "${track.artist} — ${track.title}",
                )
            } else {
                enqueueOffline(
                    PendingScrobble(
                        id = "${service.name}_${timestampEpochSec}_${track.id.hashCode()}",
                        service = service,
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        durationMs = durationMs,
                        timestampEpochSec = timestampEpochSec,
                        attempts = 1,
                        lastError = ok.exceptionOrNull()?.message,
                    ),
                )
            }
        }
        flushOfflineQueueInternal()
    }

    private fun sendSingleScrobble(
        service: ScrobbleServiceType,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        timestampEpochSec: Long,
    ): Result<Unit> = when (service) {
        ScrobbleServiceType.LAST_FM, ScrobbleServiceType.LIBRE_FM -> {
            val creds = store.loadAudioscrobbler(service)
                ?: return Result.failure(IllegalStateException("Not connected to ${service.displayName}"))
            val endpoint = if (service == ScrobbleServiceType.LAST_FM) lastFmBaseUrl else libreFmBaseUrl
            val params = linkedMapOf(
                "api_key" to creds.apiKey,
                "artist[0]" to artist.ifBlank { "Unknown Artist" },
                "method" to "track.scrobble",
                "sk" to creds.sessionKey,
                "timestamp[0]" to timestampEpochSec.toString(),
                "track[0]" to title.ifBlank { "Untitled" },
            )
            if (album.isNotBlank()) params["album[0]"] = album
            if (durationMs >= 1_000L) params["duration[0]"] = (durationMs / 1000L).toString()
            val sig = ScrobbleProtocol.computeApiSignature(params, creds.apiSecret)
            val form = FormBody.Builder().apply {
                params.forEach { (k, v) -> add(k, v) }
                add("api_sig", sig)
                add("format", "json")
            }.build()
            runCatching {
                val req = Request.Builder().url(endpoint).post(form).header("User-Agent", "DazzIt/1.0").build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) error("HTTP ${resp.code}: ${extractScrobbleError(body)}")
                    val json = JSONObject(body)
                    if (json.has("error")) error(json.optString("message", "Error ${json.optInt("error")}"))
                }
            }
        }
        ScrobbleServiceType.LISTENBRAINZ -> sendListenBrainz(
            listenType = "single",
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            timestampEpochSec = timestampEpochSec,
        )
    }

    private fun sendAudioscrobblerNowPlaying(
        service: ScrobbleServiceType,
        track: LibraryTrack,
        durationMs: Long,
    ) {
        val creds = store.loadAudioscrobbler(service) ?: return
        val endpoint = if (service == ScrobbleServiceType.LAST_FM) lastFmBaseUrl else libreFmBaseUrl
        val params = linkedMapOf(
            "api_key" to creds.apiKey,
            "artist" to track.artist.ifBlank { "Unknown Artist" },
            "method" to "track.updateNowPlaying",
            "sk" to creds.sessionKey,
            "track" to track.title.ifBlank { "Untitled" },
        )
        if (track.album.isNotBlank()) params["album"] = track.album
        if (durationMs >= 1_000L) params["duration"] = (durationMs / 1000L).toString()
        val sig = ScrobbleProtocol.computeApiSignature(params, creds.apiSecret)
        val form = FormBody.Builder().apply {
            params.forEach { (k, v) -> add(k, v) }
            add("api_sig", sig)
            add("format", "json")
        }.build()
        runCatching {
            val req = Request.Builder().url(endpoint).post(form).header("User-Agent", "DazzIt/1.0").build()
            httpClient.newCall(req).execute().close()
        }
    }

    private fun sendListenBrainz(
        listenType: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        timestampEpochSec: Long?,
    ): Result<Unit> {
        val (token, _) = store.loadListenBrainz()
            ?: return Result.failure(IllegalStateException("Not connected to ListenBrainz"))
        val payload = ScrobbleProtocol.buildListenBrainzPayload(
            listenType = listenType,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            listenedAtEpochSec = timestampEpochSec,
        )
        return runCatching {
            val req = Request.Builder()
                .url("${listenBrainzBaseUrl.trimEnd('/')}/1/submit-listens")
                .header("Authorization", "Token $token")
                .header("User-Agent", "DazzIt/1.0")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("HTTP ${resp.code}: ${extractListenBrainzError(body)}")
            }
        }
    }

    fun enqueueOffline(item: PendingScrobble) {
        synchronized(queueLock) {
            val current = store.loadQueue().toMutableList()
            if (current.none { it.id == item.id }) {
                current += item
            }
            store.saveQueue(current)
            _status.value = _status.value.copy(queuedCount = current.size)
        }
    }

    private fun flushOfflineQueueInternal(): Int {
        val pending = synchronized(queueLock) { store.loadQueue() }
        if (pending.isEmpty()) return 0

        val remaining = mutableListOf<PendingScrobble>()
        var sentCount = 0
        pending.forEach { entry ->
            val res = sendSingleScrobble(
                service = entry.service,
                title = entry.title,
                artist = entry.artist,
                album = entry.album,
                durationMs = entry.durationMs,
                timestampEpochSec = entry.timestampEpochSec,
            )
            if (res.isSuccess) {
                sentCount++
            } else {
                remaining += entry.copy(
                    attempts = entry.attempts + 1,
                    lastError = res.exceptionOrNull()?.message,
                )
            }
        }
        synchronized(queueLock) {
            store.saveQueue(remaining)
            _status.value = _status.value.copy(
                queuedCount = remaining.size,
                lastScrobbleMessage = if (sentCount > 0) "Synced $sentCount queued scrobble(s)" else _status.value.lastScrobbleMessage,
            )
        }
        return sentCount
    }

    private fun buildInitialStatus(): ScrobbleStatusSnapshot {
        val lastFm = store.loadAudioscrobbler(ScrobbleServiceType.LAST_FM)
        val libreFm = store.loadAudioscrobbler(ScrobbleServiceType.LIBRE_FM)
        val lb = store.loadListenBrainz()
        val accounts = mapOf(
            ScrobbleServiceType.LAST_FM to ScrobbleAccountStatus(
                service = ScrobbleServiceType.LAST_FM,
                username = lastFm?.username,
                connected = lastFm != null,
            ),
            ScrobbleServiceType.LIBRE_FM to ScrobbleAccountStatus(
                service = ScrobbleServiceType.LIBRE_FM,
                username = libreFm?.username,
                connected = libreFm != null,
            ),
            ScrobbleServiceType.LISTENBRAINZ to ScrobbleAccountStatus(
                service = ScrobbleServiceType.LISTENBRAINZ,
                username = lb?.second,
                connected = lb != null,
            ),
        )
        return ScrobbleStatusSnapshot(
            accounts = accounts,
            queuedCount = store.loadQueue().size,
        )
    }

    private fun refreshAccountStatus(
        service: ScrobbleServiceType,
        connected: Boolean,
        username: String?,
        error: String?,
        lastSynced: String? = null,
    ) {
        val cur = _status.value
        val prev = cur.accounts[service] ?: ScrobbleAccountStatus(service = service)
        val nextAcc = prev.copy(
            connected = connected,
            username = username ?: if (connected) prev.username else null,
            lastSyncedTitle = lastSynced ?: prev.lastSyncedTitle,
            lastError = error,
        )
        _status.value = cur.copy(
            accounts = cur.accounts + (service to nextAcc),
            lastScrobbleMessage = lastSynced?.let { "Scrobbled: $it" } ?: cur.lastScrobbleMessage,
        )
    }

    private fun extractScrobbleError(body: String): String =
        runCatching { JSONObject(body).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: body.take(120)

    private fun extractListenBrainzError(body: String): String =
        runCatching { JSONObject(body).optString("error") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: body.take(120)

    @Suppress("unused")
    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
