package app.dazzit.player.stream

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dazzit.player.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/** Held by the activity's ViewModel. Neither browser credentials nor tokens go to disk. */
internal class MusicLogin(private val scope: CoroutineScope) {
    var token by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var pending: Pair<String, String>? = null
    private var generation = 0

    fun finish(access: String?, failure: String? = null) {
        generation++
        pending = null
        token = access
        error = failure
    }

    private fun encode(bytes: ByteArray) =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    fun openBrowser(activity: Activity) {
        finish(null)
        val random = SecureRandom()
        val state = encode(ByteArray(32).also(random::nextBytes))
        val verifier = encode(ByteArray(32).also(random::nextBytes))
        pending = state to verifier
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val uri = Uri.parse("${BuildConfig.AUTH_ORIGIN}/start?state=$state&challenge=$challenge")
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: android.content.ActivityNotFoundException) {
            finish(null, "Install a browser to sign in.")
        }
    }

    fun handle(uri: Uri?) {
        if (uri == null || uri.scheme != "dazzit-music" || uri.host != "oauth" || uri.path != "/return") return
        val (state, verifier) = pending ?: return
        if (uri.getQueryParameter("state") != state) return
        pending = null
        val code = uri.getQueryParameter("code")
        if (code.isNullOrBlank()) return finish(null, "Sign-in cancelled.")
        val attempt = generation
        scope.launch {
            val access = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = connect("${BuildConfig.AUTH_ORIGIN}/exchange")
                    try {
                        conn.instanceFollowRedirects = false
                        conn.doOutput = true
                        conn.setRequestProperty("Content-Type", "application/json")
                        val body = JSONObject().put("code", code).put("verifier", verifier)
                        conn.outputStream.use { it.write(body.toString().toByteArray()) }
                        JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getString("access_token")
                    } finally { conn.disconnect() }
                }.getOrNull()
            }
            if (generation == attempt) finish(access, if (access == null) "Couldn’t complete Google sign-in." else null)
        }
    }
}
