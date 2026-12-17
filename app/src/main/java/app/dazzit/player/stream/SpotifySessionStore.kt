package app.dazzit.player.stream

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import java.security.GeneralSecurityException

internal data class SpotifySession(
    val spDc: String,
    val accessToken: String? = null,
    val accessTokenExpiresAtMs: Long = 0L,
    val clientToken: String? = null,
    val clientTokenExpiresAtMs: Long = 0L,
    val clientId: String? = null,
    val userId: String? = null,
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val product: String? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
) {
    val hasValidSpDc: Boolean
        get() = spDc.isNotBlank()

    fun hasFreshAccessToken(nowMs: Long = System.currentTimeMillis()): Boolean =
        !accessToken.isNullOrBlank() && accessTokenExpiresAtMs > nowMs + 90_000L

    fun hasFreshClientToken(nowMs: Long = System.currentTimeMillis()): Boolean =
        !clientToken.isNullOrBlank() && clientTokenExpiresAtMs > nowMs + 90_000L
}

internal sealed interface SpotifyCookieValidationResult {
    data class Valid(val spDc: String) : SpotifyCookieValidationResult
    data object MissingSpDc : SpotifyCookieValidationResult
    data object InvalidFormat : SpotifyCookieValidationResult
}

internal object SpotifyCookieParser {
    private const val MIN_SP_DC_LENGTH = 16
    private const val MAX_SP_DC_LENGTH = 4096

    /**
     * Extracts and validates a Spotify `sp_dc` cookie value from either:
     * - a full HTTP Cookie header (`sp_t=...; sp_dc=AQ...; sp_key=...`),
     * - a single `sp_dc=AQ...` pair, or
     * - a raw pasted `sp_dc` token value.
     */
    fun extractSpDc(rawInput: String?): SpotifyCookieValidationResult {
        val trimmed = rawInput?.trim().orEmpty()
        if (trimmed.isEmpty()) return SpotifyCookieValidationResult.MissingSpDc

        val candidate = if (trimmed.contains('=')) {
            val map = InnerTubeCookieParser.parseCookieMap(trimmed)
            map["sp_dc"] ?: return SpotifyCookieValidationResult.MissingSpDc
        } else {
            trimmed.removeSurrounding("\"")
        }

        if (candidate.length < MIN_SP_DC_LENGTH || candidate.length > MAX_SP_DC_LENGTH) {
            return SpotifyCookieValidationResult.InvalidFormat
        }
        // Reject whitespace, semicolons, quotes, or control characters to prevent header injection.
        val hasUnsafeChar = candidate.any { ch ->
            ch.code <= 0x20 || ch.code >= 0x7F || ch == ';' || ch == '"' || ch == '\'' || ch == '\\'
        }
        if (hasUnsafeChar) {
            return SpotifyCookieValidationResult.InvalidFormat
        }
        return SpotifyCookieValidationResult.Valid(candidate)
    }
}

internal interface SpotifySessionStore {
    val isSecureStorageAvailable: Boolean
    fun loadSession(): SpotifySession?
    fun saveSession(session: SpotifySession): Boolean
    fun clearSession()
}

internal class EncryptedSpotifySessionStore(context: Context) : SpotifySessionStore {
    private val appContext = context.applicationContext

    @Volatile
    private var memoryFallback: SpotifySession? = null

    private val encryptedPrefs: SharedPreferences? by lazy {
        try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                "spotify_session_secure",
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

    override fun loadSession(): SpotifySession? {
        val prefs = encryptedPrefs ?: return memoryFallback
        val spDc = prefs.getString(KEY_SP_DC, null)?.trim().orEmpty()
        if (spDc.isEmpty()) return null
        return SpotifySession(
            spDc = spDc,
            accessToken = prefs.getString(KEY_ACCESS_TOKEN, null)?.takeIf { it.isNotBlank() },
            accessTokenExpiresAtMs = prefs.getLong(KEY_ACCESS_EXPIRES_AT, 0L),
            clientToken = prefs.getString(KEY_CLIENT_TOKEN, null)?.takeIf { it.isNotBlank() },
            clientTokenExpiresAtMs = prefs.getLong(KEY_CLIENT_EXPIRES_AT, 0L),
            clientId = prefs.getString(KEY_CLIENT_ID, null)?.takeIf { it.isNotBlank() },
            userId = prefs.getString(KEY_USER_ID, null)?.takeIf { it.isNotBlank() },
            displayName = prefs.getString(KEY_DISPLAY_NAME, null)?.takeIf { it.isNotBlank() },
            avatarUrl = prefs.getString(KEY_AVATAR_URL, null)?.takeIf { it.isNotBlank() },
            product = prefs.getString(KEY_PRODUCT, null)?.takeIf { it.isNotBlank() },
            updatedAtEpochMs = prefs.getLong(KEY_UPDATED_AT, System.currentTimeMillis()),
        )
    }

    override fun saveSession(session: SpotifySession): Boolean {
        if (!session.hasValidSpDc) return false
        memoryFallback = session
        val prefs = encryptedPrefs ?: return false
        prefs.edit()
            .putString(KEY_SP_DC, session.spDc)
            .putString(KEY_ACCESS_TOKEN, session.accessToken)
            .putLong(KEY_ACCESS_EXPIRES_AT, session.accessTokenExpiresAtMs)
            .putString(KEY_CLIENT_TOKEN, session.clientToken)
            .putLong(KEY_CLIENT_EXPIRES_AT, session.clientTokenExpiresAtMs)
            .putString(KEY_CLIENT_ID, session.clientId)
            .putString(KEY_USER_ID, session.userId)
            .putString(KEY_DISPLAY_NAME, session.displayName)
            .putString(KEY_AVATAR_URL, session.avatarUrl)
            .putString(KEY_PRODUCT, session.product)
            .putLong(KEY_UPDATED_AT, session.updatedAtEpochMs)
            .apply()
        return true
    }

    override fun clearSession() {
        memoryFallback = null
        encryptedPrefs?.edit()?.clear()?.apply()
    }

    private companion object {
        const val KEY_SP_DC = "sp_dc"
        const val KEY_ACCESS_TOKEN = "sp_access_token"
        const val KEY_ACCESS_EXPIRES_AT = "sp_access_expires_at"
        const val KEY_CLIENT_TOKEN = "sp_client_token"
        const val KEY_CLIENT_EXPIRES_AT = "sp_client_expires_at"
        const val KEY_CLIENT_ID = "sp_client_id"
        const val KEY_USER_ID = "sp_user_id"
        const val KEY_DISPLAY_NAME = "sp_display_name"
        const val KEY_AVATAR_URL = "sp_avatar_url"
        const val KEY_PRODUCT = "sp_product"
        const val KEY_UPDATED_AT = "sp_updated_at"
    }
}
