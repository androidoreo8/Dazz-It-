package app.dazzit.player.integrations

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Process
import app.dazzit.player.core.AnimatedArtworkResolver
import app.dazzit.player.hardware.PlaybackDiagnosticsLog
import app.dazzit.player.ui.LibraryTrack
import com.discord.socialsdk.rpc.IDiscordRpcCallback
import com.discord.socialsdk.rpc.IDiscordRpcConnection
import com.discord.socialsdk.rpc.IDiscordRpcService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Connects directly to the official Discord Android app's Social SDK RPC service
 * (com.discord.socialsdk.rpc.IDiscordRpcService) to publish live Rich Presence
 * ("Listening to <Song>") with zero raw user tokens and zero microphone permissions.
 */
object DiscordSocialRpcBridge {
    private const val RPC_SERVICE_ACTION = "com.discord.socialsdk.rpc.IDiscordRpcService"
    private const val RPC_VERSION = "1"
    private const val DISCORD_PKG = "com.discord"

    @Volatile
    private var appId: Long = DiscordPresenceConfig.DEFAULT_APPLICATION_ID.toLong()

    @Volatile
    private var bound = false

    @Volatile
    private var connection: IDiscordRpcConnection? = null

    @Volatile
    private var pendingFrame: String? = null

    private val rpcScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val artworkCache = ConcurrentHashMap<String, String>()
    private val artworkInFlight = ConcurrentHashMap.newKeySet<String>()
    private val artworkFailedAt = ConcurrentHashMap<String, Long>()
    @Volatile
    private var activeTrackId: String? = null

    private val safeRpcToken = Regex("^[A-Z0-9_]{1,32}$")

    internal fun rpcEventType(frame: String?): String =
        runCatching {
            val obj = JSONObject(frame.orEmpty())
            val evt = obj.optString("evt").takeIf { safeRpcToken.matches(it) }
            val cmd = obj.optString("cmd").takeIf { safeRpcToken.matches(it) }
            evt ?: cmd
        }.getOrNull() ?: "unknown"

    private val rpcCallback = object : IDiscordRpcCallback.Stub() {
        override fun onFrame(frame: String?) {
            PlaybackDiagnosticsLog.record("DISCORD_RPC_FRAME", "event=${rpcEventType(frame)}")
        }

        override fun onClose(code: Int, message: String?) {
            PlaybackDiagnosticsLog.record("DISCORD_RPC_CLOSE", "code=$code")
            connection = null
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            runCatching {
                val svc = IDiscordRpcService.Stub.asInterface(binder)
                connection = svc.connect(appId, RPC_VERSION, rpcCallback)
                PlaybackDiagnosticsLog.record("DISCORD_RPC", "Connected to $name")
                pendingFrame?.let {
                    pendingFrame = null
                    connection?.sendFrame(it)
                }
            }.onFailure { err ->
                PlaybackDiagnosticsLog.record("DISCORD_RPC_ERR", "connect failed: ${err.message}")
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            PlaybackDiagnosticsLog.record("DISCORD_RPC", "Service disconnected")
            connection = null
            bound = false
        }
    }

    @Volatile
    private var bindScheduled = false

    fun ensureConnected(context: Context, applicationId: String) {
        val parsed = applicationId.trim().toLongOrNull()
            ?: DiscordPresenceConfig.DEFAULT_APPLICATION_ID.toLong()
        appId = parsed
        if (bound || bindScheduled) return
        val appCtx = context.applicationContext
        bindScheduled = true
        // Defer RPC IPC bind slightly past first frame so cold-start splash animation stays smooth
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            bindScheduled = false
            if (bound) return@postDelayed
            val intent = Intent(RPC_SERVICE_ACTION).setPackage(DISCORD_PKG)
            runCatching {
                val ok = appCtx.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
                bound = ok
                PlaybackDiagnosticsLog.record("DISCORD_RPC", "bindService ok=$ok")
            }.onFailure { err ->
                PlaybackDiagnosticsLog.record("DISCORD_RPC_ERR", "bindService failed: ${err.message}")
            }
        }, 650L)
    }

    fun updateActivity(
        context: Context,
        config: DiscordPresenceConfig,
        track: LibraryTrack?,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long,
    ) {
        if (!config.enabled) return
        val id = config.applicationId.trim().ifBlank { DiscordPresenceConfig.DEFAULT_APPLICATION_ID }
            .let { if (it == "1210000000000000000") DiscordPresenceConfig.DEFAULT_APPLICATION_ID else it }
        ensureConnected(context, id)

        activeTrackId = track?.id
        val nowMs = System.currentTimeMillis()
        val activity = if (track != null && (isPlaying || !config.clearActivityOnPause)) {
            val details = DiscordPresenceProtocol.formatTemplate(config.detailsTemplate, track).ifBlank { track.title }
            val state = DiscordPresenceProtocol.formatTemplate(config.stateTemplate, track).ifBlank { track.artist }
            val largeText = DiscordPresenceProtocol.formatTemplate(config.largeTextTemplate, track)
            val directCoverUrl = track.coverUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            val cachedFallback = artworkCache[track.id]?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            val coverUrl = directCoverUrl ?: cachedFallback
            val lastFail = artworkFailedAt[track.id] ?: 0L
            if (coverUrl == null &&
                track.title.isNotBlank() &&
                (nowMs - lastFail > 60_000L) &&
                artworkInFlight.add(track.id)
            ) {
                val trackId = track.id
                val title = track.title
                val artist = track.artist
                rpcScope.launch {
                    try {
                        val found = AnimatedArtworkResolver.fetchPublicArtworkUrl(title, artist)
                        if (!found.isNullOrBlank()) {
                            artworkCache[trackId] = found
                            if (activeTrackId == trackId) {
                                updateActivity(context, config, track, isPlaying, positionMs, durationMs)
                            }
                        } else {
                            artworkFailedAt[trackId] = System.currentTimeMillis()
                        }
                    } finally {
                        artworkInFlight.remove(trackId)
                    }
                }
            }
            JSONObject().apply {
                put("name", config.appName.ifBlank { "Dazz It!" })
                put("type", 2) // 2 = Listening
                put("details", details)
                put("state", if (isPlaying) state else "Paused, $state")
                if (largeText.isNotBlank() || coverUrl != null) {
                    put(
                        "assets",
                        JSONObject().apply {
                            if (coverUrl != null) put("large_image", coverUrl)
                            if (largeText.isNotBlank()) put("large_text", largeText)
                        },
                    )
                }
                if (config.showTimestamps && isPlaying && durationMs > 0L) {
                    val startMs = nowMs - positionMs.coerceAtLeast(0L)
                    val endMs = startMs + durationMs.coerceAtLeast(0L)
                    put(
                        "timestamps",
                        JSONObject().apply {
                            put("start", startMs / 1000L)
                            put("end", endMs / 1000L)
                        },
                    )
                }
            }
        } else {
            // Show presence immediately on app launch even before a song is selected
            JSONObject().apply {
                put("name", config.appName.ifBlank { "Dazz It!" })
                put("type", 2)
                put("details", "Navigating Dazz It!")
                put("state", "Browsing library")
                put("timestamps", JSONObject().apply { put("start", nowMs / 1000L) })
            }
        }

        val frame = JSONObject().apply {
            put("cmd", "SET_ACTIVITY")
            put("nonce", UUID.randomUUID().toString())
            put(
                "args",
                JSONObject().apply {
                    put("pid", Process.myPid())
                    put("activity", activity)
                },
            )
        }.toString()

        val conn = connection
        if (conn != null) {
            try {
                conn.sendFrame(frame)
            } catch (err: Exception) {
                // Broken pipe / DeadObjectException: silently reset and rebind without showing error spam
                val msg = err.message.orEmpty()
                PlaybackDiagnosticsLog.record("DISCORD_RPC_RECONNECT", msg.take(120))
                runCatching { conn.disconnect() }
                connection = null
                if (bound) {
                    runCatching { context.applicationContext.unbindService(serviceConnection) }
                    bound = false
                }
                pendingFrame = frame
                ensureConnected(context, id)
            }
        } else {
            pendingFrame = frame
        }
    }

    fun disconnect(context: Context) {
        runCatching { connection?.disconnect() }
        connection = null
        if (bound) {
            runCatching { context.applicationContext.unbindService(serviceConnection) }
            bound = false
        }
        pendingFrame = null
    }
}
