package app.dazzit.player.stream

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

internal const val MUZO_AUTHORIZE_URL = "https://data.kouzu.in/api/connect/authorize"
internal const val MUZO_TOKEN_URL = "https://data.kouzu.in/api/connect/token"
internal const val MUZO_REDIRECT_URI = "dazzit-music://muzo-connect"
internal const val MUZO_APP_NAME = "Dazz It!"

internal data class MuzoPkceChallenge(
    val state: String,
    val verifier: String,
    val challenge: String,
)

internal data class MuzoSession(
    val apiKey: String,
    val user: String,
    val isNewUser: Boolean,
)

internal interface MuzoTokenStore {
    val isSecureStorageAvailable: Boolean
    fun loadSession(): MuzoSession?
    fun saveSession(session: MuzoSession): Boolean
    fun clearSession()
    fun savePending(state: String, verifier: String): Boolean
    fun takePending(receivedState: String): String?
    fun clearPending()
}

internal class EncryptedMuzoTokenStore(context: Context) : MuzoTokenStore {
    private val appContext = context.applicationContext

    private val encryptedPrefs: SharedPreferences? by lazy {
        try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                "muzo_connect_secure",
                masterKeyAlias,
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

    override val isSecureStorageAvailable: Boolean
        get() = encryptedPrefs != null

    override fun loadSession(): MuzoSession? {
        val prefs = encryptedPrefs ?: return null
        val apiKey = prefs.getString(KEY_API_KEY, null)?.trim().orEmpty()
        if (apiKey.isEmpty()) return null
        val user = prefs.getString(KEY_USER, null)?.trim().orEmpty().ifEmpty { "Muzo account" }
        val isNewUser = prefs.getBoolean(KEY_IS_NEW_USER, false)
        return MuzoSession(apiKey = apiKey, user = user, isNewUser = isNewUser)
    }

    override fun saveSession(session: MuzoSession): Boolean {
        val prefs = encryptedPrefs ?: return false
        prefs.edit()
            .putString(KEY_API_KEY, session.apiKey)
            .putString(KEY_USER, session.user)
            .putBoolean(KEY_IS_NEW_USER, session.isNewUser)
            .apply()
        return true
    }

    override fun clearSession() {
        encryptedPrefs?.edit()
            ?.remove(KEY_API_KEY)
            ?.remove(KEY_USER)
            ?.remove(KEY_IS_NEW_USER)
            ?.apply()
    }

    override fun savePending(state: String, verifier: String): Boolean {
        val prefs = encryptedPrefs ?: return false
        prefs.edit()
            .putString(KEY_PENDING_STATE, state)
            .putString(KEY_PENDING_VERIFIER, verifier)
            .apply()
        return true
    }

    override fun takePending(receivedState: String): String? {
        val prefs = encryptedPrefs ?: return null
        val storedState = prefs.getString(KEY_PENDING_STATE, null)
        val storedVerifier = prefs.getString(KEY_PENDING_VERIFIER, null)
        clearPending()
        if (storedState.isNullOrBlank() || storedVerifier.isNullOrBlank() || receivedState.isBlank()) {
            return null
        }
        val matches = MessageDigest.isEqual(
            storedState.toByteArray(Charsets.UTF_8),
            receivedState.toByteArray(Charsets.UTF_8),
        )
        return if (matches) storedVerifier else null
    }

    override fun clearPending() {
        encryptedPrefs?.edit()
            ?.remove(KEY_PENDING_STATE)
            ?.remove(KEY_PENDING_VERIFIER)
            ?.apply()
    }

    private companion object {
        const val KEY_API_KEY = "api_key"
        const val KEY_USER = "user"
        const val KEY_IS_NEW_USER = "is_new_user"
        const val KEY_PENDING_STATE = "pending_state"
        const val KEY_PENDING_VERIFIER = "pending_verifier"
    }
}

internal object MuzoPkce {
    private val random = SecureRandom()

    fun create(): MuzoPkceChallenge {
        val verifierBytes = ByteArray(32).also(random::nextBytes)
        val verifier = base64UrlNoPadding(verifierBytes)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = base64UrlNoPadding(digest)
        val state = UUID.randomUUID().toString()
        return MuzoPkceChallenge(state = state, verifier = verifier, challenge = challenge)
    }

    fun buildAuthorizeUri(pkce: MuzoPkceChallenge): Uri =
        Uri.parse(MUZO_AUTHORIZE_URL).buildUpon()
            .appendQueryParameter("redirect_uri", MUZO_REDIRECT_URI)
            .appendQueryParameter("state", pkce.state)
            .appendQueryParameter("app", MUZO_APP_NAME)
            .appendQueryParameter("code_challenge", pkce.challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .build()

    fun base64UrlNoPadding(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
}

internal fun parseMuzoTokenResponse(rawJson: String): MuzoSession {
    val json = JSONObject(rawJson)
    val apiKey = json.optString("apiKey").trim()
    if (apiKey.isEmpty()) throw IOException("Missing apiKey in Muzo token response")
    val user = when (val rawUser = json.opt("user")) {
        is JSONObject -> {
            listOf("displayName", "name", "username", "handle", "email", "id")
                .firstNotNullOfOrNull { key ->
                    rawUser.optString(key).trim().takeIf { it.isNotEmpty() }
                } ?: "Muzo account"
        }
        is String -> rawUser.trim().ifEmpty { "Muzo account" }
        else -> "Muzo account"
    }
    val isNewUser = json.optBoolean("isNewUser", false)
    return MuzoSession(apiKey = apiKey, user = user, isNewUser = isNewUser)
}

internal fun exchangeMuzoToken(code: String, verifier: String): MuzoSession {
    val conn = connect(MUZO_TOKEN_URL)
    try {
        conn.instanceFollowRedirects = false
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.setRequestProperty("Accept", "application/json")
        val body = JSONObject()
            .put("code", code)
            .put("redirect_uri", MUZO_REDIRECT_URI)
            .put("code_verifier", verifier)
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = conn.responseCode
        if (status !in 200..299) {
            throw IOException("Muzo token exchange failed (HTTP $status)")
        }
        val payload = conn.inputStream.bufferedReader().use { it.readText() }
        return parseMuzoTokenResponse(payload)
    } finally {
        conn.disconnect()
    }
}

internal class MuzoConnect(
    private val scope: CoroutineScope,
    private val store: MuzoTokenStore,
    private val pkceFactory: () -> MuzoPkceChallenge = { MuzoPkce.create() },
    private val tokenExchanger: suspend (code: String, verifier: String) -> MuzoSession = { code, verifier ->
        withContext(Dispatchers.IO) { exchangeMuzoToken(code, verifier) }
    },
    private val customTabLauncher: (Activity, Uri) -> Unit = { activity, uri ->
        CustomTabsIntent.Builder().build().launchUrl(activity, uri)
    },
) {
    constructor(context: Context, scope: CoroutineScope) : this(
        scope = scope,
        store = EncryptedMuzoTokenStore(context),
    )

    var session by mutableStateOf(store.loadSession())
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var generation = 0

    fun isConnected(): Boolean = session != null

    fun startConnect(activity: Activity) {
        if (busy) return
        if (!store.isSecureStorageAvailable) {
            error = "Secure credential storage is unavailable on this device."
            return
        }
        val pkce = pkceFactory()
        if (!store.savePending(pkce.state, pkce.verifier)) {
            error = "Could not initialize secure Muzo session."
            return
        }
        error = null
        val authorizeUri = MuzoPkce.buildAuthorizeUri(pkce)
        try {
            customTabLauncher(activity, authorizeUri)
        } catch (_: ActivityNotFoundException) {
            store.clearPending()
            error = "Install a browser to connect Muzo."
        }
    }

    fun disconnect() {
        generation++
        busy = false
        error = null
        store.clearPending()
        store.clearSession()
        session = null
    }

    fun handle(uri: Uri?) {
        if (uri == null || uri.scheme != "dazzit-music" || uri.host != "muzo-connect") return
        val oauthError = uri.getQueryParameter("error")
        if (!oauthError.isNullOrBlank()) {
            store.clearPending()
            busy = false
            error = "Muzo authorization cancelled."
            return
        }
        val receivedState = uri.getQueryParameter("state").orEmpty()
        val verifier = store.takePending(receivedState)
        if (verifier == null) {
            busy = false
            error = "Muzo session check failed. Please connect again."
            return
        }
        val code = uri.getQueryParameter("code").orEmpty().trim()
        if (code.isEmpty()) {
            busy = false
            error = "Muzo authorization code missing."
            return
        }
        val attempt = ++generation
        busy = true
        error = null
        scope.launch {
            val result = runCatching { tokenExchanger(code, verifier) }
            if (attempt != generation) return@launch
            busy = false
            result.onSuccess { newSession ->
                if (store.saveSession(newSession)) {
                    session = newSession
                    error = null
                } else {
                    error = "Secure credential storage is unavailable on this device."
                }
            }.onFailure {
                error = "Could not finish Muzo sign-in."
            }
        }
    }
}
