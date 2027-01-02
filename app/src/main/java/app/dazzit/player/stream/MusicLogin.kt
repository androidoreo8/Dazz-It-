package app.dazzit.player.stream

import android.content.Context
import android.webkit.CookieManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One account (including guest) for the whole job, across searches, retries and writes. */
internal class StreamAttempt(
    val session: InnerTubeSession?,
    private val songs: SongCache,
    private val login: MusicLogin? = null,
) : StreamConnection {
    private val generation = login?.playbackGeneration
    val cacheGeneration = songs.epoch
    val current get() = generation === login?.playbackGeneration

    fun checkCurrent() {
        if (!current) throw kotlinx.coroutines.CancellationException("YouTube account changed")
    }

    fun checkCache() {
        checkCurrent()
        if (cacheGeneration != songs.epoch) throw kotlinx.coroutines.CancellationException("Cache cleared")
    }

    override fun invoke(url: String): java.net.HttpURLConnection {
        checkCurrent()
        return songs.openConnection(url)
    }
}

/**
 * Manages Metrolist/InnerTune-style cookie authentication for YouTube Music InnerTube.
 * Stores verified cookies and Brand Account metadata inside [EncryptedInnerTubeSessionStore].
 */
internal class MusicLogin(
    private val scope: CoroutineScope,
    private val store: InnerTubeSessionStore,
    profileFetcher: (InnerTubeSession) -> InnerTubeAccountProfile = ::fetchAccountProfile,
    // Refreshed cookies arrive with many replies; wait and write them once.
    private val beforeCookieSave: suspend () -> Unit = { delay(30_000L) },
) {
    constructor(context: Context, scope: CoroutineScope) : this(
        scope = scope,
        store = EncryptedInnerTubeSessionStore(context),
    )

    private val fetchProfile = profileFetcher

    var session by mutableStateOf<InnerTubeSession?>(store.loadSession())
        private set

    @Volatile internal var playbackGeneration = Any()
        private set
    internal var onPlaybackSessionChanged: () -> Unit = {}
    internal var onLikeSyncChanged: () -> Unit = {}

    @Synchronized fun setLikeSync(enabled: Boolean) {
        val current = session ?: return
        if (!current.hasValidAuth || enabled == (current.likeSyncId != null)) return
        val next = current.copy(likeSyncId = if (enabled) java.util.UUID.randomUUID().toString() else null)
        store.saveSession(next)
        replaceSession(next)
    }

    @Synchronized fun capture(songs: SongCache) = StreamAttempt(session, songs, this)

    @Synchronized private fun replaceSession(next: InnerTubeSession?, newLogin: Boolean = false) {
        val changed = newLogin || playbackSessionStale(session, next)
        val consentChanged = session?.likeSyncId != next?.likeSyncId
        session = next
        if (consentChanged) onLikeSyncChanged()
        watchCookies(next)
        if (changed) {
            playbackGeneration = Any()
            onPlaybackSessionChanged()
        }
    }

    var error by mutableStateOf<String?>(null)
        private set

    var isFetchingProfile by mutableStateOf(false)
        private set

    val isSignedIn: Boolean
        get() = session?.hasValidAuth == true

    val token: String?
        get() = session?.sapisid

    val avatarUrl: String?
        get() = session?.avatarUrl?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
            if (raw.startsWith("//")) "https:$raw" else raw
        }

    val accountName: String?
        get() = session?.accountName

    val pageId: String?
        get() = session?.pageId

    private var generation = 0
    private var cookieSave: Job? = null

    private fun watchCookies(target: InnerTubeSession?) {
        val jar = target?.rotated ?: return
        jar.onChanged = { scheduleCookieSave(jar) }
    }

    @Synchronized private fun scheduleCookieSave(jar: RotatedCookies) {
        if (session?.rotated !== jar || cookieSave?.isActive == true) return
        cookieSave = scope.launch {
            beforeCookieSave()
            saveRotatedCookies()
        }
    }

    // Saves whatever is signed in now. Sign-out leaves nothing to save, under the same lock.
    @Synchronized private fun saveRotatedCookies() {
        cookieSave = null
        session?.let { store.saveSession(it) }
    }

    init {
        watchCookies(session)
        if (session?.hasValidAuth == true && (session?.avatarUrl.isNullOrBlank() || session?.accountName.isNullOrBlank())) {
            refreshAccountProfile()
        }
    }

    /**
     * Validates and persists a cookie string captured from the WebView CookieManager,
     * then asynchronously fetches profile avatar + Brand Account pageId via account_menu.
     */
    fun completeCookieSignIn(
        rawCookieHeader: String,
        datasyncHint: String? = null,
        pageIdHint: String? = null,
        authUserHint: String? = null,
    ): Boolean {
        val validation = InnerTubeCookieParser.validate(rawCookieHeader)
        return when (validation) {
            is CookieValidationResult.MissingCookies -> {
                error = "No cookies found yet. Finish loading YouTube Music first."
                false
            }
            is CookieValidationResult.MissingSapisid -> {
                error = "SAPISID cookie missing. Sign into Google and open YouTube Music."
                false
            }
            is CookieValidationResult.Valid -> {
                val resolvedPageId = pageIdHint?.takeIf { it.isNotBlank() }
                    ?: InnerTubeCookieParser.extractPageIdFromDatasync(datasyncHint)
                val baseSession = InnerTubeSession(
                    cookieHeader = validation.cookieHeader,
                    sapisid = validation.sapisid,
                    datasyncId = datasyncHint?.takeIf { it.isNotBlank() },
                    pageId = resolvedPageId,
                    authUser = InnerTubeCookieParser.parseSessionIndex(authUserHint),
                )
                generation++
                replaceSession(baseSession, newLogin = true)
                val persisted = store.saveSession(baseSession)
                error = if (!persisted && !store.isSecureStorageAvailable) {
                    "Signed in for this session only (secure credential storage unavailable)."
                } else {
                    null
                }
                refreshAccountProfile()
                true
            }
        }
    }

    fun refreshAccountProfile() {
        val current = session ?: return
        if (!current.hasValidAuth) return
        val attempt = generation
        isFetchingProfile = true
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    runCatching { fetchProfile(current) }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                }
            } finally {
                if (generation == attempt) isFetchingProfile = false
            }
            if (generation != attempt) return@launch
            result.onSuccess { profile ->
                // Preserve a switch change made during the lookup, unless the page changed.
                val refreshed = current.copy(
                    accountName = profile.accountName ?: current.accountName,
                    accountHandle = profile.accountHandle ?: current.accountHandle,
                    avatarUrl = profile.avatarUrl ?: current.avatarUrl,
                    // The signed-in page named the account it showed; the menu only fills gaps.
                    datasyncId = current.datasyncId ?: profile.datasyncId,
                    pageId = current.pageId ?: profile.pageId.takeIf { current.datasyncId == null },
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
                val updated = refreshed.copy(
                    likeSyncId = session?.likeSyncId.takeUnless { playbackSessionStale(current, refreshed) },
                )
                replaceSession(updated)
                store.saveSession(updated)
            }.onFailure { err ->
                if (err is InnerTubeSessionExpiredException) {
                    val ageMs = System.currentTimeMillis() - current.updatedAtEpochMs
                    val isFreshlySignedIn = ageMs in 0L..60_000L
                    if (!isFreshlySignedIn && !current.accountName.isNullOrBlank()) {
                        handleSessionExpired()
                    }
                }
            }
        }
    }

    fun handleSessionExpired() {
        generation++
        isFetchingProfile = false
        replaceSession(null)
        store.clearSession()
        error = "Session expired. Please sign in again."
    }

    fun clearError() {
        error = null
    }

    fun signOut(clearWebViewCookies: Boolean = true) {
        generation++
        isFetchingProfile = false
        replaceSession(null)
        error = null
        store.clearSession()
        if (clearWebViewCookies) {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            }
        }
    }
}
