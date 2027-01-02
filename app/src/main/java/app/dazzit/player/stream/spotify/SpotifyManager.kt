package app.dazzit.player.stream.spotify

import android.content.Context
import android.webkit.CookieManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dazzit.player.stream.PlaylistSyncReport
import app.dazzit.player.stream.YoutubeMusicPlaylistSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Collections
import java.util.Locale

/**
 * Isolated unofficial Spotify manager ("Unofficial, may break").
 * Strictly gated behind [isEnabled]: when OFF (the default), nothing Spotify-related runs —
 * no session loading, no token refresh, no playlist sync, and no Canvas lookups.
 * Tokens and cookies are never logged.
 */
internal class SpotifyManager(
    private val scope: CoroutineScope,
    private val store: SpotifySessionStore,
    private val cacheFile: File? = null,
    private val isEnabled: () -> Boolean = { true },
) {
    constructor(
        context: Context,
        scope: CoroutineScope,
        isEnabled: () -> Boolean = { false },
    ) : this(
        scope = scope,
        store = EncryptedSpotifySessionStore(context),
        cacheFile = File(context.filesDir, "spotify_synced_playlists.json"),
        isEnabled = isEnabled,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val tokenMutex = Mutex()
    private val canvasCache: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > MAX_CANVAS_CACHE_ENTRIES
        },
    )

    private var hydratedFromDisk = false

    var session by mutableStateOf<SpotifySession?>(null)
        private set

    var playlists by mutableStateOf<List<SpotifySyncedPlaylist>>(emptyList())
        private set

    init {
        if (isEnabled()) {
            hydrateIfEnabled()
        }
    }

    /** Loads persisted session & cached playlists strictly when the unofficial toggle is ON. */
    fun hydrateIfEnabled() {
        if (!isEnabled() || hydratedFromDisk) return
        hydratedFromDisk = true
        session = store.loadSession()
        playlists = loadCachedPlaylists()
    }

    /** Loads persisted session & cached playlists off the main thread when the unofficial toggle is ON. */
    suspend fun hydrateIfEnabledAsync() {
        if (!isEnabled() || hydratedFromDisk) return
        val gen = generation
        val (loadedSession, loadedPlaylists) = withContext(Dispatchers.IO) {
            store.loadSession() to loadCachedPlaylists()
        }
        if (!isEnabled() || generation != gen || hydratedFromDisk) return
        hydratedFromDisk = true
        session = loadedSession
        playlists = loadedPlaylists
    }

    /** Stops in-flight activity and clears in-memory state when toggled OFF. */
    fun onDisabled() {
        generation++
        isSyncing = false
        error = null
        clearCanvasCache()
        hydratedFromDisk = false
        session = null
        playlists = emptyList()
    }

    var isSyncing by mutableStateOf(false)
        private set

    var lastSyncEpochMs by mutableLongStateOf(0L)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    var canvasCacheCount by mutableIntStateOf(0)
        private set

    val isSignedIn: Boolean
        get() = isEnabled() && session?.hasValidSpDc == true

    val displayName: String?
        get() = if (isEnabled()) session?.displayName else null

    val product: String?
        get() = if (isEnabled()) session?.product else null

    val hasClientToken: Boolean
        get() = isEnabled() && session?.hasFreshClientToken() == true

    @Volatile private var generation = 0
    private val cacheLock = Any()
    private var cacheRevision = 0L

    fun completeCookieSignIn(
        rawCookieOrSpDc: String,
        capturedAccessToken: String? = null,
        capturedClientId: String? = null,
        capturedExpiresAtMs: Long = 0L,
    ): Boolean {
        if (!isEnabled()) return false
        return when (val result = SpotifyCookieParser.extractSpDc(rawCookieOrSpDc)) {
            is SpotifyCookieValidationResult.MissingSpDc -> {
                error = "No sp_dc cookie found. Sign into open.spotify.com or paste your sp_dc cookie."
                false
            }
            is SpotifyCookieValidationResult.InvalidFormat -> {
                error = "Invalid sp_dc cookie format."
                false
            }
            is SpotifyCookieValidationResult.Valid -> {
                val base = SpotifySession(
                    spDc = result.spDc,
                    accessToken = capturedAccessToken?.takeIf { it.isNotBlank() },
                    accessTokenExpiresAtMs = if (!capturedAccessToken.isNullOrBlank() && capturedExpiresAtMs > 0L) {
                        capturedExpiresAtMs
                    } else {
                        0L
                    },
                    clientId = capturedClientId?.takeIf { it.isNotBlank() },
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
                generation++
                clearCanvasCache()
                isSyncing = false
                playlists = emptyList()
                clearPlaylistCache()
                hydratedFromDisk = true
                session = base
                val persisted = store.saveSession(base)
                error = if (!persisted && !store.isSecureStorageAvailable) {
                    "Signed in for this session only (secure credential storage unavailable)."
                } else {
                    null
                }
                true
            }
        }
    }

    suspend fun ensureValidTokens(): SpotifySession? = tokenMutex.withLock {
        if (!isEnabled()) return@withLock null
        hydrateIfEnabled()
        val current = session ?: return@withLock null
        val attempt = generation
        if (!current.hasValidSpDc) return@withLock null
        val now = System.currentTimeMillis()
        var updated = current

        if (!updated.hasFreshAccessToken(now)) {
            val tokenRes = SpotifyClient.exchangeSpDcForAccessToken(updated.spDc)
            updated = updated.copy(
                accessToken = tokenRes.accessToken,
                accessTokenExpiresAtMs = tokenRes.expiresAtMs,
                clientId = tokenRes.clientId.ifBlank { updated.clientId },
                updatedAtEpochMs = System.currentTimeMillis(),
            )
        }
        if (!updated.hasFreshClientToken(now)) {
            val clientRes = SpotifyClient.fetchClientToken(updated.clientId.orEmpty())
            updated = updated.copy(
                clientToken = clientRes.clientToken,
                clientTokenExpiresAtMs = clientRes.expiresAtMs,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
        }
        if (!isEnabled() || generation != attempt) return@withLock null
        if (updated != current) {
            session = updated
            store.saveSession(updated)
        }
        updated
    }

    fun syncAccountAndPlaylists(onSynced: ((List<SpotifySyncedPlaylist>) -> Unit)? = null) {
        if (!isEnabled() || !isSignedIn || isSyncing) return
        val attempt = generation
        isSyncing = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val authed = ensureValidTokens()
                        ?: throw IllegalStateException("Spotify session unavailable")
                    val access = authed.accessToken
                        ?: throw IllegalStateException("Spotify access token unavailable")
                    val profile = runCatching {
                        SpotifyClient.fetchUserProfile(access, authed.clientToken)
                    }.getOrNull()
                    val synced = SpotifyClient.fetchUserPlaylistsAndTracks(access, authed.clientToken)
                    Pair(profile, synced)
                }
            }
            if (generation != attempt || !isEnabled()) return@launch
            isSyncing = false
            result.onSuccess { (profile, synced) ->
                if (profile != null) {
                    session = session?.copy(
                        userId = profile.userId ?: session?.userId,
                        displayName = profile.displayName ?: session?.displayName,
                        avatarUrl = profile.avatarUrl ?: session?.avatarUrl,
                        product = profile.product ?: session?.product,
                        updatedAtEpochMs = System.currentTimeMillis(),
                    )?.also { store.saveSession(it) }
                }
                playlists = synced
                lastSyncEpochMs = System.currentTimeMillis()
                error = null
                persistPlaylists(synced)
                onSynced?.invoke(synced)
            }.onFailure { err ->
                if (err is SpotifySessionExpiredException) {
                    error = "Spotify session expired — please sign in again."
                } else {
                    error = err.message?.take(120) ?: "Spotify sync failed."
                }
            }
        }
    }

    fun editPlaylist(
        edit: SpotifyPlaylistEdit,
        canEdit: () -> Boolean,
        onEdited: (SpotifyPlaylistEdit, SpotifySyncedPlaylist) -> Unit,
        onStatus: (String) -> Unit,
    ) {
        if (!isSignedIn || !canEdit()) return onStatus("Connect Spotify first")
        if (isSyncing) return onStatus("Wait for Spotify to finish syncing")
        if (playlists.singleOrNull { it.id == edit.playlist.id } != edit.playlist) {
            return onStatus("Playlist changed. Sync Spotify first.")
        }
        val attempt = generation
        isSyncing = true
        error = null
        onStatus("Checking Spotify playlist…")
        scope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    check(generation == attempt && canEdit())
                    val auth = requireNotNull(ensureValidTokens())
                    SpotifyClient.editPlaylist(requireNotNull(auth.accessToken), auth.clientToken, edit) {
                        generation == attempt && isEnabled() && canEdit()
                    }
                }
                if (generation != attempt || !isEnabled() || !canEdit()) return@launch
                playlists = playlists.map { if (it.id == updated.id) updated else it }
                persistPlaylists(playlists)
                lastSyncEpochMs = System.currentTimeMillis()
                onEdited(edit, updated)
                onStatus("Updated ${updated.name} on Spotify")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != attempt || !isEnabled() || !canEdit()) return@launch
                val message = when (e) {
                    is DuplicateSpotifyTrack -> "This song appears more than once. Remove it in Spotify."
                    is SpotifySessionExpiredException -> if (e.statusCode == 403)
                        "Spotify denied access. Check playlist permissions." else "Sign in to Spotify again."
                    else -> "Couldn’t verify this edit. Sync Spotify before trying again."
                }
                error = message
                onStatus(message)
            } finally {
                if (generation == attempt) isSyncing = false
            }
        }
    }

    fun exportLocalPlaylists(
        playlistsToExport: List<app.dazzit.player.data.CustomPlaylist>,
        trackLookup: Map<String, app.dazzit.player.ui.LibraryTrack>,
        onCompleted: ((PlaylistSyncReport) -> Unit)? = null,
    ) {
        if (!isEnabled() || !isSignedIn || isSyncing) return
        val attempt = generation
        isSyncing = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val authed = ensureValidTokens()
                        ?: throw IllegalStateException("Spotify session unavailable")
                    val access = authed.accessToken
                        ?: throw IllegalStateException("Spotify access token unavailable")
                    val remoteList = SpotifyClient.fetchUserPlaylistsAndTracks(access, authed.clientToken)
                    val remoteByName = remoteList
                        .filter { !it.isLikedSongs }
                        .associateBy { YoutubeMusicPlaylistSync.normalizePlaylistKey(it.name) }

                    var exportedPlaylists = 0
                    var exportedTracks = 0
                    for (pl in playlistsToExport) {
                        check(generation == attempt && isEnabled())
                        // A stale imported copy must never add a removed Spotify song back during sync.
                        val tracks = pl.trackIds.asSequence()
                            .filterNot { pl.id.startsWith("spotify_") && it.startsWith("spotify:") }
                            .mapNotNull { trackLookup[it] }.toList()
                        if (tracks.isEmpty()) continue
                        val resolvedIds = tracks.mapNotNull { t ->
                            if (t.id.startsWith("spotify:")) {
                                t.id.removePrefix("spotify:")
                            } else {
                                runCatching {
                                    SpotifyClient.searchTrackId(access, authed.clientToken, t.title, t.artist)
                                }.getOrNull()
                            }
                        }
                        if (resolvedIds.isEmpty()) continue
                        val existing = if (pl.id.startsWith("spotify_")) {
                            remoteList.firstOrNull { !it.isLikedSongs && it.id == pl.id.removePrefix("spotify_") } ?: continue
                        } else remoteByName[YoutubeMusicPlaylistSync.normalizePlaylistKey(pl.name)]
                        check(generation == attempt && isEnabled())
                        val targetPlaylistId = existing?.id
                            ?: SpotifyClient.createPlaylist(access, authed.clientToken, pl.name)
                            ?: continue
                        val existingIds = existing?.tracks?.map { it.spotifyId }?.toSet().orEmpty()
                        val urisToAdd = SpotifyClient.planExportSpotifyUris(resolvedIds, existingIds)
                        if (urisToAdd.isNotEmpty()) {
                            check(generation == attempt && isEnabled())
                            val added = SpotifyClient.addTracksToPlaylist(
                                accessToken = access,
                                clientToken = authed.clientToken,
                                playlistId = targetPlaylistId,
                                trackUris = urisToAdd,
                            )
                            if (added > 0) {
                                exportedPlaylists++
                                exportedTracks += added
                            }
                        }
                    }
                    val summary = if (exportedTracks > 0) {
                        "Exported $exportedTracks track(s) across $exportedPlaylists Spotify playlist(s)."
                    } else {
                        "Spotify playlists are already up to date."
                    }
                    PlaylistSyncReport(
                        provider = "Spotify",
                        exportedPlaylists = exportedPlaylists,
                        exportedTracks = exportedTracks,
                        summary = summary,
                    )
                }
            }
            if (generation != attempt || !isEnabled()) return@launch
            isSyncing = false
            result.onSuccess { report ->
                lastSyncEpochMs = System.currentTimeMillis()
                error = null
                onCompleted?.invoke(report)
            }.onFailure { err ->
                error = if (err is SpotifySessionExpiredException) {
                    "Spotify session expired — please sign in again."
                } else {
                    err.message?.take(120) ?: "Spotify export failed."
                }
                onCompleted?.invoke(
                    PlaylistSyncReport(
                        provider = "Spotify",
                        summary = error ?: "Spotify export failed.",
                    ),
                )
            }
        }
    }

    suspend fun resolveCanvasUrlForTrack(
        title: String,
        artist: String,
        spotifyTrackId: String? = null,
        awaitProbe: suspend () -> Boolean,
    ): String? {
        if (!isEnabled() || !isSignedIn) return null
        val owner = generation
        suspend fun allowed() = awaitProbe() && generation == owner && isSignedIn
        val cacheKey = spotifyTrackId?.takeIf { it.isNotBlank() }?.let { "id:$it" }
            ?: "q:${title.lowercase(Locale.US).trim()}|${artist.lowercase(Locale.US).trim()}"

        // Serialize both positive and negative results with sign-out cache clearing.
        fun cacheResult(url: String): String? = synchronized(canvasCache) {
            if (owner != generation || !isSignedIn) return@synchronized null
            canvasCache[cacheKey] = url
            canvasCacheCount = canvasCache.size
            url.takeIf { it.isNotEmpty() }
        }

        canvasCache[cacheKey]?.let { cached ->
            return cached.takeIf { it.isNotEmpty() && SpotifyClient.isAllowedSpotifyCanvasUrl(it) }
        }

        return withContext(Dispatchers.IO) {
            runCatching {
                if (!allowed()) return@runCatching null
                val authed = ensureValidTokens() ?: return@runCatching null
                val access = authed.accessToken ?: return@runCatching null
                if (!allowed()) return@runCatching null
                val trackId = spotifyTrackId?.substringAfterLast(':')?.takeIf { it.isNotBlank() }
                    ?: SpotifyClient.searchTrackId(access, authed.clientToken, title, artist)
                    ?: return@runCatching cacheResult("")
                if (!allowed()) return@runCatching null
                val canvas = SpotifyClient.fetchCanvasForTrackId(access, authed.clientToken, trackId)
                if (owner != generation || !isSignedIn) return@runCatching null
                val validUrl = canvas?.canvasUrl?.takeIf { SpotifyClient.isAllowedSpotifyCanvasUrl(it) }.orEmpty()
                cacheResult(validUrl)
            }.getOrNull()
        }
    }

    fun clearCanvasCache() = synchronized(canvasCache) {
        canvasCache.clear()
        canvasCacheCount = 0
    }

    fun clearError() {
        error = null
    }

    fun signOut(clearWebViewCookies: Boolean = true) {
        generation++
        isSyncing = false
        hydratedFromDisk = false
        session = null
        playlists = emptyList()
        lastSyncEpochMs = 0L
        error = null
        clearCanvasCache()
        store.clearSession()
        clearPlaylistCache()
        if (clearWebViewCookies) {
            runCatching {
                CookieManager.getInstance().setCookie("https://open.spotify.com", "sp_dc=; Max-Age=0")
                CookieManager.getInstance().setCookie("https://accounts.spotify.com", "sp_dc=; Max-Age=0")
                CookieManager.getInstance().flush()
            }
        }
    }

    private fun loadCachedPlaylists(): List<SpotifySyncedPlaylist> {
        val file = cacheFile ?: return emptyList()
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<SpotifySyncedPlaylist>>(file.readText())
        }.getOrDefault(emptyList())
    }

    private fun clearPlaylistCache() = synchronized(cacheLock) {
        cacheRevision++
        runCatching { cacheFile?.delete() }
    }

    private fun persistPlaylists(list: List<SpotifySyncedPlaylist>) {
        val file = cacheFile ?: return
        val revision = synchronized(cacheLock) { ++cacheRevision }
        scope.launch(Dispatchers.IO) {
            runCatching {
                val encoded = json.encodeToString(list)
                val tmp = File.createTempFile("spotify", ".tmp", file.parentFile)
                try {
                    tmp.writeText(encoded)
                    synchronized(cacheLock) {
                        if (revision == cacheRevision) check(tmp.renameTo(file))
                    }
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    private companion object {
        const val MAX_CANVAS_CACHE_ENTRIES = 256
    }
}
