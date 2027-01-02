package app.dazzit.player.core

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.UnrecoverableKeyException
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val CANONICAL_VERSION = "dazzit-lb-v1"
private const val MAX_TOTAL_MINUTES = 5_000_000
private const val MAX_STREAK_DAYS = 3_650
private const val MAX_PCT = 100
private const val MAX_ABX_XP = 10_000_000
private const val MAX_GAME_SCORE = 100_000_000
private val CONTROL_CHARS = Regex("[\\x00-\\x1F\\x7F]+")
private val DEVICE_ID_REGEX = Regex("^[A-Za-z0-9._-]{8,64}$")

internal data class SignedLeaderboardFields(
    val entry: LeaderboardPackEntry,
    val publicKeyBase64: String,
    val timestampMs: Long,
    val signatureBase64: String,
)

internal fun normalizeLeaderboardHandle(raw: String): String =
    raw.replace(CONTROL_CHARS, " ").trim().take(20).ifEmpty { "Listener" }

internal fun clampLeaderboardEntry(entry: LeaderboardPackEntry): LeaderboardPackEntry = entry.copy(
    handle = normalizeLeaderboardHandle(entry.handle),
    totalMinutes = entry.totalMinutes.coerceIn(0, MAX_TOTAL_MINUTES),
    streakDays = entry.streakDays.coerceIn(0, MAX_STREAK_DAYS),
    losslessPct = entry.losslessPct.coerceIn(0, MAX_PCT),
    abxBestPct = entry.abxBestPct.coerceIn(0, MAX_PCT),
    abxXp = entry.abxXp.coerceIn(0, MAX_ABX_XP),
    dazuHighScore = entry.dazuHighScore.coerceIn(0, MAX_GAME_SCORE),
    dazhuHighScore = entry.dazhuHighScore.coerceIn(0, MAX_GAME_SCORE),
)

internal fun canonicalLeaderboardPayload(
    deviceId: String,
    timestampMs: Long,
    entry: LeaderboardPackEntry,
): String {
    require(DEVICE_ID_REGEX.matches(deviceId)) { "Invalid deviceId" }
    require(timestampMs > 0L) { "Invalid timestamp" }
    val clean = clampLeaderboardEntry(entry)
    return listOf(
        CANONICAL_VERSION,
        deviceId,
        timestampMs.toString(),
        clean.handle,
        clean.totalMinutes.toString(),
        clean.streakDays.toString(),
        clean.losslessPct.toString(),
        clean.abxBestPct.toString(),
        clean.abxXp.toString(),
        clean.dazuHighScore.toString(),
        clean.dazhuHighScore.toString(),
    ).joinToString("\n")
}

internal fun derEcdsaToP1363(der: ByteArray, componentSize: Int = 32): ByteArray {
    require(der.size >= 8 && der[0] == 0x30.toByte()) { "Invalid DER sequence" }
    var pos = 1
    var seqLen = der[pos++].toInt() and 0xFF
    if (seqLen and 0x80 != 0) {
        val lenBytes = seqLen and 0x7F
        require(lenBytes in 1..2 && pos + lenBytes <= der.size) { "Invalid DER length" }
        seqLen = 0
        repeat(lenBytes) { seqLen = (seqLen shl 8) or (der[pos++].toInt() and 0xFF) }
    }
    require(pos + seqLen == der.size) { "Trailing bytes in DER signature" }
    val out = ByteArray(componentSize * 2)
    for (i in 0 until 2) {
        require(pos + 2 <= der.size && der[pos++] == 0x02.toByte()) { "Invalid DER integer" }
        val intLen = der[pos++].toInt() and 0xFF
        require(intLen in 1..(componentSize + 1) && pos + intLen <= der.size) { "Invalid DER integer length" }
        var srcOffset = pos
        var srcLen = intLen
        pos += intLen
        if (srcLen == componentSize + 1) {
            require(der[srcOffset] == 0.toByte()) { "ECDSA integer overflow" }
            srcOffset += 1
            srcLen = componentSize
        }
        System.arraycopy(der, srcOffset, out, i * componentSize + (componentSize - srcLen), srcLen)
    }
    require(pos == der.size) { "Unexpected DER signature length" }
    return out
}

internal fun signLeaderboardSubmission(
    deviceId: String,
    timestampMs: Long,
    entry: LeaderboardPackEntry,
    privateKey: PrivateKey,
    publicKeyBytes: ByteArray,
): SignedLeaderboardFields {
    val clean = clampLeaderboardEntry(entry)
    val payload = canonicalLeaderboardPayload(deviceId, timestampMs, clean).toByteArray(Charsets.UTF_8)
    val derSig = Signature.getInstance("SHA256withECDSA").run {
        initSign(privateKey)
        update(payload)
        sign()
    }
    val rawSig = derEcdsaToP1363(derSig)
    val encoder = Base64.getEncoder()
    return SignedLeaderboardFields(
        entry = clean,
        publicKeyBase64 = encoder.encodeToString(publicKeyBytes),
        timestampMs = timestampMs,
        signatureBase64 = encoder.encodeToString(rawSig),
    )
}

/**
 * Lightweight client for the Dazz It! Cloudflare Workers + D1 global leaderboard.
 * Falls back cleanly to local `DAZZC1:` / `DAZZL1:` QR & file packs whenever no
 * Worker URL is configured or the device is offline.
 */
object CloudflareLeaderboardClient {
    const val DEFAULT_ENDPOINT_URL = "https://dazzit-leaderboards.jjjbal123-323.workers.dev"
    private const val PREFS = "dazzit_cf_leaderboard"
    private const val KEY_ENDPOINT = "worker_endpoint_url"
    private const val KEY_DEVICE_ID = "anonymous_device_id"
    private const val KEY_KEY_CREATED = "signing_key_created"
    private const val KEY_LAST_SUBMIT_TS = "last_submit_timestamp_ms"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "dazzit.leaderboard.identity.v1"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private data class LeaderboardIdentity(
        val deviceId: String,
        val publicKeyBytes: ByteArray,
        val privateKey: PrivateKey,
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(app.dazzit.player.net.SecureDns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun getOrCreateDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit { putString(KEY_DEVICE_ID, created) }
        return created
    }

    private fun generateSigningKey() {
        KeyPairGenerator.getInstance("EC", KEYSTORE_PROVIDER).apply {
            initialize(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build(),
            )
            generateKeyPair()
        }
    }

    @Synchronized
    private fun getOrCreateIdentity(context: Context): LeaderboardIdentity {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val store = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existingId = prefs.getString(KEY_DEVICE_ID, null)?.trim()?.takeIf { DEVICE_ID_REGEX.matches(it) }
        val keyCreated = prefs.getBoolean(KEY_KEY_CREATED, false)
        val hasKey = store.containsAlias(KEY_ALIAS)

        // Upgrading installs keep their existing deviceId so the first signed submit claims it.
        // If a previously created key is missing, rotate to a new entry.
        var deviceId = existingId
        var rotated = deviceId == null || (!hasKey && keyCreated)
        if (!hasKey) {
            generateSigningKey()
            if (rotated) deviceId = UUID.randomUUID().toString()
            prefs.edit(commit = true) {
                putString(KEY_DEVICE_ID, deviceId)
                putBoolean(KEY_KEY_CREATED, true)
                if (rotated) remove(KEY_LAST_SUBMIT_TS)
            }
        }

        val privateKey = try {
            store.getKey(KEY_ALIAS, null) as? PrivateKey
        } catch (_: UnrecoverableKeyException) {
            store.deleteEntry(KEY_ALIAS)
            generateSigningKey()
            deviceId = UUID.randomUUID().toString()
            rotated = true
            prefs.edit(commit = true) {
                putString(KEY_DEVICE_ID, deviceId)
                putBoolean(KEY_KEY_CREATED, true)
                remove(KEY_LAST_SUBMIT_TS)
            }
            store.getKey(KEY_ALIAS, null) as? PrivateKey
        } ?: error("Leaderboard signing key unavailable")

        val publicKeyBytes = store.getCertificate(KEY_ALIAS)?.publicKey?.encoded
            ?: error("Leaderboard public key unavailable")

        val finalId = deviceId ?: UUID.randomUUID().toString()
        if (hasKey && (!keyCreated || rotated)) {
            prefs.edit(commit = true) {
                putString(KEY_DEVICE_ID, finalId)
                putBoolean(KEY_KEY_CREATED, true)
                if (rotated) remove(KEY_LAST_SUBMIT_TS)
            }
        }
        return LeaderboardIdentity(finalId, publicKeyBytes, privateKey)
    }

    @Synchronized
    private fun nextSubmitTimestamp(prefs: SharedPreferences): Long {
        val lastTs = prefs.getLong(KEY_LAST_SUBMIT_TS, 0L)
        return maxOf(System.currentTimeMillis(), lastTs + 1L)
    }

    @Synchronized
    private fun recordSubmitTimestamp(prefs: SharedPreferences, deviceId: String, ts: Long) {
        if (prefs.getString(KEY_DEVICE_ID, null) != deviceId) return
        val lastTs = prefs.getLong(KEY_LAST_SUBMIT_TS, 0L)
        if (ts > lastTs) {
            prefs.edit { putLong(KEY_LAST_SUBMIT_TS, ts) }
        }
    }

    fun getEndpointUrl(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ENDPOINT, DEFAULT_ENDPOINT_URL)
            ?.trim()
            ?.trimEnd('/')
            ?.ifBlank { DEFAULT_ENDPOINT_URL }
            ?: DEFAULT_ENDPOINT_URL

    fun setEndpointUrl(context: Context, url: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_ENDPOINT, url.trim().trimEnd('/'))
        }
    }

    suspend fun submit(context: Context, entry: LeaderboardPackEntry): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = getEndpointUrl(context)
                require(base.startsWith("https://")) { "Configure your Cloudflare Worker https:// URL first." }
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val identity = getOrCreateIdentity(context)
                val ts = nextSubmitTimestamp(prefs)
                val signed = signLeaderboardSubmission(
                    deviceId = identity.deviceId,
                    timestampMs = ts,
                    entry = entry,
                    privateKey = identity.privateKey,
                    publicKeyBytes = identity.publicKeyBytes,
                )
                val payload = JSONObject()
                    .put("deviceId", identity.deviceId)
                    .put("handle", signed.entry.handle)
                    .put("totalMinutes", signed.entry.totalMinutes)
                    .put("streakDays", signed.entry.streakDays)
                    .put("losslessPct", signed.entry.losslessPct)
                    .put("abxBestPct", signed.entry.abxBestPct)
                    .put("abxXp", signed.entry.abxXp)
                    .put("dazuHighScore", signed.entry.dazuHighScore)
                    .put("dazhuHighScore", signed.entry.dazhuHighScore)
                    .put("publicKey", signed.publicKeyBase64)
                    .put("timestamp", signed.timestampMs)
                    .put("signature", signed.signatureBase64)
                    .toString()
                val req = Request.Builder()
                    .url("$base/submit")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful || resp.code == 409) {
                        recordSubmitTimestamp(prefs, identity.deviceId, ts)
                    }
                    check(resp.isSuccessful) { "Submit failed (HTTP ${resp.code})" }
                }
            }
        }
}
