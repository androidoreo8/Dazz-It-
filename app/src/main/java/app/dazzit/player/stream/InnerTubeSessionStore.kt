package app.dazzit.player.stream

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.Locale

internal data class InnerTubeSession(
    val cookieHeader: String,
    val sapisid: String,
    val datasyncId: String? = null,
    val pageId: String? = null,
    val authUser: Int = 0,
    val accountName: String? = null,
    val accountHandle: String? = null,
    val avatarUrl: String? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val rotated: RotatedCookies = RotatedCookies(),
    // Random per opt-in. Never derived from cookies or account metadata.
    val likeSyncId: String? = null,
) {
    // Identity only: never retain credentials in the playback cache.
    internal val playbackScope = Any()

    override fun toString() = "InnerTubeSession([redacted])"

    val hasValidAuth: Boolean
        get() = cookieHeader.isNotBlank() && sapisid.isNotBlank()

    /** The sign-in cookies with the server's later refreshes applied. */
    val requestCookieHeader: String
        get() = rotated.applyTo(cookieHeader)
}

/**
 * Short-lived cookies the server refreshed for one sign-in. Copies of that session share them and a
 * new sign-in starts empty, so a late reply can never reach another account. Only rotation cookies
 * are taken: a reply cannot change which account the session belongs to, or delete anything.
 */
internal class RotatedCookies {
    private val values = LinkedHashMap<String, String>()
    @Volatile var onChanged: (() -> Unit)? = null

    fun applyTo(cookieHeader: String): String {
        val fresh = synchronized(values) { LinkedHashMap(values) }
        if (fresh.isEmpty()) return cookieHeader
        val merged = InnerTubeCookieParser.parseCookieMap(cookieHeader)
        merged.putAll(fresh)
        return merged.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    /** Takes the `Set-Cookie` values of a successful reply from a YouTube host. */
    fun accept(cookieHeader: String, setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        val current = InnerTubeCookieParser.parseCookieMap(applyTo(cookieHeader))
        var changed = false
        for (line in setCookies) {
            val parts = line.split(';').map { it.trim() }
            val name = parts.first().substringBefore('=', "").trim()
            val value = parts.first().substringAfter('=', "").trim().removeSurrounding("\"")
            if (name !in ROTATING || value.isEmpty() || value == "EXPIRED") continue
            val attributes = parts.drop(1).associate {
                it.substringBefore('=').trim().lowercase(Locale.US) to it.substringAfter('=', "").trim()
            }
            val domain = attributes["domain"]?.lowercase(Locale.US)?.removePrefix(".")
            if (domain != null && domain != "youtube.com" && domain != "music.youtube.com") continue
            if (attributes["max-age"]?.toLongOrNull()?.let { it <= 0L } == true) continue
            if (current[name] == value) continue
            synchronized(values) { values[name] = value }
            current[name] = value
            changed = true
        }
        if (changed) onChanged?.invoke()
    }

    override fun toString() = "RotatedCookies([redacted])"

    private companion object {
        val ROTATING = setOf(
            "SIDCC", "__Secure-1PSIDCC", "__Secure-3PSIDCC", "__Secure-1PSIDTS", "__Secure-3PSIDTS",
        )
    }
}

internal data class InnerTubeAccountProfile(
    val accountName: String? = null,
    val accountHandle: String? = null,
    val avatarUrl: String? = null,
    val datasyncId: String? = null,
    val pageId: String? = null,
)

internal sealed interface CookieValidationResult {
    data class Valid(val cookieHeader: String, val sapisid: String) : CookieValidationResult {
        override fun toString() = "Valid([redacted])"
    }
    data object MissingCookies : CookieValidationResult
    data object MissingSapisid : CookieValidationResult
}

internal class InnerTubeSessionExpiredException(
    val statusCode: Int,
    message: String = "InnerTube session expired (HTTP $statusCode)",
) : IOException(message)

internal object InnerTubeCookieParser {

    // Cookies of the Google account and search pages. Older builds saved them with the YouTube ones.
    private val NOT_YOUTUBE = setOf(
        "LSID", "LSOLH", "ACCOUNT_CHOOSER", "SMSV", "NID", "AEC", "OTZ", "__Secure-ENID",
    )

    /** Drops cookies that belong to google.com hosts from a saved header. */
    fun youtubeCookiesOnly(cookieHeader: String): String =
        parseCookieMap(cookieHeader).entries
            .filterNot { (name, _) -> name in NOT_YOUTUBE || name.startsWith("__Host-") }
            .joinToString("; ") { (k, v) -> "$k=$v" }

    /** The page's `SESSION_INDEX`: which of the signed-in Google accounts it shows. */
    fun parseSessionIndex(raw: String?): Int = raw?.trim()?.toIntOrNull()?.takeIf { it in 0..99 } ?: 0

    /**
     * Parses a standard HTTP Cookie header (`k1=v1; k2=v2`) into a trimmed lookup map
     * without discarding embedded `=` characters inside cookie values.
     */
    fun parseCookieMap(cookieHeader: String): LinkedHashMap<String, String> {
        val out = linkedMapOf<String, String>()
        if (cookieHeader.isBlank()) return out
        cookieHeader.split(';').forEach { segment ->
            val trimmed = segment.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                val name = trimmed.substring(0, eqIdx).trim()
                val value = trimmed.substring(eqIdx + 1).trim().removeSurrounding("\"")
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    out[name] = value
                }
            }
        }
        return out
    }

    /**
     * Merges multiple domain cookie strings (e.g. google.com + youtube.com + music.youtube.com)
     * into a single deduplicated Cookie header preserving the newest value per key.
     */
    fun mergeCookieStrings(vararg rawStrings: String?): String {
        val merged = linkedMapOf<String, String>()
        rawStrings.forEach { raw ->
            if (!raw.isNullOrBlank()) {
                merged.putAll(parseCookieMap(raw))
            }
        }
        return merged.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    /**
     * Extracts SAPISID (with __Secure-3PAPISID fallback, matching Metrolist/InnerTune).
     */
    fun extractSapisid(cookieHeader: String): String? {
        val map = parseCookieMap(cookieHeader)
        return map["SAPISID"]?.takeIf { it.isNotBlank() }
            ?: map["__Secure-3PAPISID"]?.takeIf { it.isNotBlank() }
            ?: map["__Secure-1PAPISID"]?.takeIf { it.isNotBlank() }
    }

    fun validate(cookieHeader: String): CookieValidationResult {
        val normalized = mergeCookieStrings(cookieHeader)
        if (normalized.isBlank()) return CookieValidationResult.MissingCookies
        val sapisid = extractSapisid(normalized) ?: return CookieValidationResult.MissingSapisid
        return CookieValidationResult.Valid(cookieHeader = normalized, sapisid = sapisid)
    }

    /**
     * Extracts Brand Account identifiers (`DATASYNC_ID` / `X-Goog-PageId`) and profile metadata
     * from InnerTube `account/account_menu` responses or ytcfg payloads.
     */
    fun extractAccountProfile(payload: JSONObject): InnerTubeAccountProfile {
        var name: String? = null
        var handle: String? = null
        var avatarUrl: String? = null
        var datasyncId: String? = null
        var pageId: String? = null

        fun inspect(node: Any?) {
            when (node) {
                is JSONObject -> {
                    // Other accounts in the list carry their own IDs. Never read those.
                    if (node.has("isSelected") && !node.optBoolean("isSelected")) return
                    val header = node.optJSONObject("activeAccountHeaderRenderer")
                    if (header != null) {
                        if (name == null) {
                            name = header.optJSONObject("accountName")
                                ?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                                ?.takeIf { it.isNotBlank() }
                                ?: header.optJSONObject("accountName")?.optString("simpleText")
                                    ?.takeIf { it.isNotBlank() }
                        }
                        if (handle == null) {
                            handle = header.optJSONObject("channelHandle")
                                ?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                                ?.takeIf { it.isNotBlank() }
                                ?: header.optJSONObject("email")
                                    ?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                                    ?.takeIf { it.isNotBlank() }
                        }
                        if (avatarUrl == null) {
                            val thumbs = header.optJSONObject("accountPhoto")?.optJSONArray("thumbnails")
                            if (thumbs != null && thumbs.length() > 0) {
                                avatarUrl = thumbs.optJSONObject(thumbs.length() - 1)
                                    ?.optString("url")
                                    ?.takeIf { it.startsWith("https://") }
                            }
                        }
                    }

                    // Active selected account row or explicit delegated/page ID fields
                    if (node.optBoolean("isSelected", false)) {
                        val directPageId = node.optString("pageId").takeIf { it.isNotBlank() }
                            ?: node.optJSONObject("serviceEndpoint")
                                ?.optJSONObject("selectActiveIdentityEndpoint")
                                ?.optString("supportedTokens")
                        if (!directPageId.isNullOrBlank() && pageId == null && !directPageId.contains("{")) {
                            pageId = directPageId
                        }
                    }

                    val delegated = node.optString("delegatedSessionId").takeIf { it.isNotBlank() }
                    if (delegated != null && pageId == null) {
                        pageId = delegated
                    }
                    val ds = node.optString("datasyncId").takeIf { it.isNotBlank() }
                        ?: node.optString("DATASYNC_ID").takeIf { it.isNotBlank() }
                    if (ds != null && datasyncId == null) {
                        datasyncId = ds
                    }
                    val explicitPageId = node.optString("pageId").takeIf { it.isNotBlank() }
                    if (explicitPageId != null && pageId == null) {
                        pageId = explicitPageId
                    }

                    for (k in node.keys()) {
                        inspect(node.opt(k))
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        inspect(node.opt(i))
                    }
                }
            }
        }

        inspect(payload)
        if (pageId == null && datasyncId != null) {
            pageId = extractPageIdFromDatasync(datasyncId)
        }
        return InnerTubeAccountProfile(
            accountName = name,
            accountHandle = handle,
            avatarUrl = avatarUrl,
            datasyncId = datasyncId,
            pageId = pageId,
        )
    }

    /**
     * Brand Accounts expose DATASYNC_ID formatted as `<delegated_page_id>||<gaia_user_id>`.
     * A personal account has one ID, as `<gaia_user_id>||`, `||<gaia_user_id>` or the same ID twice,
     * and must be sent without a page ID.
     */
    fun extractPageIdFromDatasync(datasyncId: String?): String? {
        if (datasyncId.isNullOrBlank()) return null
        val parts = datasyncId.split("||")
        if (parts.size < 2) return null
        val delegated = parts[0].trim()
        val primary = parts[1].trim()
        return if (delegated.isNotEmpty() && primary.isNotEmpty() && delegated != primary) delegated else null
    }

    /** Drops a personal account's own ID that older builds saved as a Brand Account page ID. */
    fun cleanPageId(pageId: String?, datasyncId: String?): String? {
        val page = pageId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val ids = datasyncId?.split("||")?.map { it.trim() }.orEmpty()
        val ownId = ids.size >= 2 && ids[0] == page && (ids[1].isEmpty() || ids[1] == page)
        return page.takeUnless { ownId }
    }
}

internal interface InnerTubeSessionStore {
    val isSecureStorageAvailable: Boolean
    fun loadSession(): InnerTubeSession?
    fun saveSession(session: InnerTubeSession): Boolean
    fun clearSession()
}

internal class EncryptedInnerTubeSessionStore(context: Context) : InnerTubeSessionStore {
    private val appContext = context.applicationContext
    @Volatile
    private var memoryFallback: InnerTubeSession? = null

    private val encryptedPrefs: SharedPreferences? by lazy {
        app.dazzit.player.data.SecurePrefsFactory.openOrNull(appContext, "innertube_cookie_secure")
    }

    override val isSecureStorageAvailable: Boolean
        get() = encryptedPrefs != null

    override fun loadSession(): InnerTubeSession? {
        val prefs = encryptedPrefs ?: return memoryFallback
        val rawCookie = prefs.getString(KEY_COOKIE, null)?.trim().orEmpty()
        if (rawCookie.isEmpty()) return null
        val sapisid = prefs.getString(KEY_SAPISID, null)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: InnerTubeCookieParser.extractSapisid(rawCookie)
            ?: return null
        return InnerTubeSession(
            cookieHeader = InnerTubeCookieParser.youtubeCookiesOnly(rawCookie),
            sapisid = sapisid,
            datasyncId = prefs.getString(KEY_DATASYNC_ID, null)?.takeIf { it.isNotBlank() },
            pageId = InnerTubeCookieParser.cleanPageId(
                prefs.getString(KEY_PAGE_ID, null),
                prefs.getString(KEY_DATASYNC_ID, null),
            ),
            authUser = prefs.getInt(KEY_AUTH_USER, 0),
            accountName = prefs.getString(KEY_ACCOUNT_NAME, null)?.takeIf { it.isNotBlank() },
            accountHandle = prefs.getString(KEY_ACCOUNT_HANDLE, null)?.takeIf { it.isNotBlank() },
            avatarUrl = prefs.getString(KEY_AVATAR_URL, null)?.takeIf { it.isNotBlank() },
            updatedAtEpochMs = prefs.getLong(KEY_UPDATED_AT, System.currentTimeMillis()),
            likeSyncId = prefs.getString(KEY_LIKE_SYNC, null),
        )
    }

    override fun saveSession(session: InnerTubeSession): Boolean {
        if (!session.hasValidAuth) return false
        memoryFallback = session
        val prefs = encryptedPrefs ?: return false
        prefs.edit()
            .putString(KEY_COOKIE, session.requestCookieHeader)
            .putString(KEY_SAPISID, session.sapisid)
            .putString(KEY_DATASYNC_ID, session.datasyncId)
            .putString(KEY_PAGE_ID, session.pageId)
            .putInt(KEY_AUTH_USER, session.authUser)
            .putString(KEY_ACCOUNT_NAME, session.accountName)
            .putString(KEY_ACCOUNT_HANDLE, session.accountHandle)
            .putString(KEY_AVATAR_URL, session.avatarUrl)
            .putLong(KEY_UPDATED_AT, session.updatedAtEpochMs)
            .putString(KEY_LIKE_SYNC, session.likeSyncId)
            .apply()
        return true
    }

    override fun clearSession() {
        memoryFallback = null
        encryptedPrefs?.edit()?.clear()?.apply()
    }

    private companion object {
        const val KEY_COOKIE = "ytm_cookie_header"
        const val KEY_SAPISID = "ytm_sapisid"
        const val KEY_DATASYNC_ID = "ytm_datasync_id"
        const val KEY_PAGE_ID = "ytm_page_id"
        const val KEY_AUTH_USER = "ytm_auth_user"
        const val KEY_ACCOUNT_NAME = "ytm_account_name"
        const val KEY_ACCOUNT_HANDLE = "ytm_account_handle"
        const val KEY_AVATAR_URL = "ytm_avatar_url"
        const val KEY_UPDATED_AT = "ytm_updated_at"
        const val KEY_LIKE_SYNC = "ytm_like_sync"
    }
}

internal object InnerTubeLocaleContext {
    /**
     * Resolves valid ISO language (`hl`) and ISO country (`gl`) codes for InnerTube
     * `context.client` so authenticated feeds (FEmusic_home / Liked) do not return HTTP 400.
     */
    fun resolve(locale: Locale = Locale.getDefault()): Pair<String, String> {
        val rawLang = locale.language.lowercase(Locale.US)
        val hl = if (rawLang.matches(Regex("[a-z]{2,3}"))) rawLang else "en"
        val rawCountry = locale.country.uppercase(Locale.US)
        val gl = if (rawCountry.matches(Regex("[A-Z]{2}"))) rawCountry else "US"
        return hl to gl
    }
}

/**
 * HTTP client middleware for YouTube Music InnerTube requests.
 *
 * Automatically attaches `Cookie`, `Origin: https://youtube.com`, `X-Goog-AuthUser`,
 * optional Brand Account `X-Goog-PageId`, and dynamic `Authorization: SAPISIDHASH <ts>_<sha1>`.
 */
internal object InnerTubeAuthInterceptor {
    internal const val YOUTUBE_ORIGIN = "https://youtube.com"
    internal const val MUSIC_ORIGIN = "https://music.youtube.com"

    /**
     * Builds the SAPISIDHASH signature required by YouTube internal endpoints:
     *   payload = "$timestampSeconds $sapisid $origin"
     *   digest  = lowercase 40-char hex SHA-1(UTF-8 bytes of payload)
     *   header  = "SAPISIDHASH ${timestampSeconds}_$digest"
     */
    fun buildSapisidHash(
        sapisid: String,
        timestampSeconds: Long = System.currentTimeMillis() / 1000L,
        origin: String = MUSIC_ORIGIN,
    ): String {
        val raw = "$timestampSeconds $sapisid $origin"
        val digestBytes = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray(Charsets.UTF_8))
        val hex = buildString(digestBytes.size * 2) {
            for (b in digestBytes) {
                val v = b.toInt() and 0xFF
                if (v < 16) append('0')
                append(Integer.toHexString(v))
            }
        }
        return "SAPISIDHASH ${timestampSeconds}_$hex"
    }

    /**
     * Generates all outgoing auth headers for an authenticated InnerTube session,
     * returning an empty map cleanly when [session] is null or invalid.
     */
    fun buildHeaders(
        session: InnerTubeSession?,
        timestampSeconds: Long = System.currentTimeMillis() / 1000L,
        origin: String = MUSIC_ORIGIN,
    ): Map<String, String> {
        if (session == null || !session.hasValidAuth) return emptyMap()
        val headers = linkedMapOf(
            "Cookie" to session.requestCookieHeader,
            "Origin" to origin,
            "Referer" to "$origin/",
            "X-Origin" to origin,
            "X-Goog-AuthUser" to session.authUser.coerceAtLeast(0).toString(),
            "Authorization" to buildSapisidHash(session.sapisid, timestampSeconds, origin),
        )
        val effectivePageId = session.pageId?.takeIf { it.isNotBlank() }
            ?: InnerTubeCookieParser.extractPageIdFromDatasync(session.datasyncId)
        if (!effectivePageId.isNullOrBlank()) {
            headers["X-Goog-PageId"] = effectivePageId
        }
        return headers
    }

    fun apply(
        connection: HttpURLConnection,
        session: InnerTubeSession?,
        timestampSeconds: Long = System.currentTimeMillis() / 1000L,
        origin: String = MUSIC_ORIGIN,
    ) {
        val authHeaders = buildHeaders(session, timestampSeconds, origin)
        if (authHeaders.isEmpty()) {
            connection.setRequestProperty("Origin", MUSIC_ORIGIN)
            return
        }
        authHeaders.forEach { (key, value) ->
            connection.setRequestProperty(key, value)
        }
    }
}
