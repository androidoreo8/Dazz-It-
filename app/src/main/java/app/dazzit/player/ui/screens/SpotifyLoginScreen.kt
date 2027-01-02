package app.dazzit.player.ui.screens

import android.annotation.SuppressLint
import app.dazzit.player.ui.tv.TvLoginBar
import app.dazzit.player.ui.tv.tvWebFocus
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.dazzit.player.stream.InnerTubeCookieParser
import app.dazzit.player.stream.spotify.SpotifyClient
import app.dazzit.player.stream.spotify.SpotifyCookieParser
import app.dazzit.player.stream.spotify.SpotifyCookieValidationResult
import app.dazzit.player.ui.theme.MonoSmStyle
import org.json.JSONObject

private const val SPOTIFY_LOGIN_URL =
    "https://accounts.spotify.com/en/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
private const val SPOTIFY_WEB_PLAYER_URL = "https://open.spotify.com/"

private fun isSpotifyWebPlayerDestination(url: String?): Boolean {
    val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
    return host == "open.spotify.com"
}

internal fun extractSpotifyCookiesFromManager(): String {
    val cm = CookieManager.getInstance()
    return InnerTubeCookieParser.mergeCookieStrings(
        cm.getCookie("https://open.spotify.com"),
        cm.getCookie("https://accounts.spotify.com"),
        cm.getCookie("https://spotify.com"),
    )
}

/**
 * Full-screen hardened WebView sign-in for Spotify (`sp_dc` cookie + Web Player session token).
 * Strictly enforces HTTPS and allowlisted Spotify/OAuth domains, disables file/content access,
 * and captures `sp_dc` automatically once redirected to `open.spotify.com`.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyLoginScreen(
    onCompleteSignIn: (
        spDcCookie: String,
        accessToken: String?,
        clientId: String?,
        expiresAtMs: Long,
    ) -> Boolean,
    onClose: () -> Unit,
    television: Boolean = false,
) {
    var currentUrl by remember { mutableStateOf(SPOTIFY_LOGIN_URL) }
    var pageProgress by remember { mutableIntStateOf(0) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var autoCaptured by remember { mutableStateOf(false) }
    var extractionInFlight by remember { mutableStateOf(false) }
    var hasClosed by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun closeOnce() {
        if (hasClosed) return
        hasClosed = true
        onClose()
    }

    fun attemptSpotifyExtraction(manualTrigger: Boolean) {
        if (hasClosed) return
        if (!manualTrigger && (autoCaptured || extractionInFlight)) return
        val wv = webViewRef
        val mergedCookies = extractSpotifyCookiesFromManager()
        when (val validation = SpotifyCookieParser.extractSpDc(mergedCookies)) {
            is SpotifyCookieValidationResult.MissingSpDc,
            is SpotifyCookieValidationResult.InvalidFormat,
            -> {
                if (manualTrigger) {
                    statusBanner = "sp_dc cookie not found yet. Finish signing in and open open.spotify.com."
                }
            }
            is SpotifyCookieValidationResult.Valid -> {
                autoCaptured = true
                extractionInFlight = true
                if (wv != null && isSpotifyWebPlayerDestination(currentUrl)) {
                    // Safely read Web Player's embedded #session JSON for an already-minted access token
                    wv.evaluateJavascript(
                        "(function(){try{var el=document.getElementById('session');if(el&&el.textContent){var j=JSON.parse(el.textContent);return JSON.stringify({t:j.accessToken||'',c:j.clientId||'',e:j.accessTokenExpirationTimestampMs||0,a:!!j.isAnonymous});}}catch(err){}return '{}';})()",
                    ) { jsonRaw ->
                        extractionInFlight = false
                        if (hasClosed) return@evaluateJavascript
                        val parsed = runCatching {
                            val clean = jsonRaw?.trim()?.let {
                                if (it.startsWith("\"") && it.endsWith("\"")) {
                                    org.json.JSONTokener(it).nextValue().toString()
                                } else {
                                    it
                                }
                            }.orEmpty()
                            if (clean.startsWith("{")) JSONObject(clean) else null
                        }.getOrNull()
                        val isAnon = parsed?.optBoolean("a", true) ?: true
                        val token = parsed?.optString("t")?.takeIf { !isAnon && it.isNotBlank() }
                        val clientId = parsed?.optString("c")?.takeIf { it.isNotBlank() }
                        val expiresAt = parsed?.optLong("e", 0L) ?: 0L
                        if (onCompleteSignIn(validation.spDc, token, clientId, expiresAt)) {
                            closeOnce()
                        } else {
                            autoCaptured = false
                            if (manualTrigger) {
                                statusBanner = "Could not verify Spotify session. Reload open.spotify.com."
                            }
                        }
                    }
                } else {
                    extractionInFlight = false
                    if (onCompleteSignIn(validation.spDc, null, null, 0L)) {
                        closeOnce()
                    } else {
                        autoCaptured = false
                        if (manualTrigger) {
                            statusBanner = "Could not verify Spotify session."
                        }
                    }
                }
            }
        }
    }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            closeOnce()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("spotify_webview_login_screen"),
    ) {
        if (television) TvLoginBar(
            view = webViewRef,
            host = runCatching { Uri.parse(currentUrl).host }.getOrNull().orEmpty(),
            failed = statusBanner != null,
            close = ::closeOnce,
            open = { statusBanner = null; webViewRef?.loadUrl(SPOTIFY_WEB_PLAYER_URL) },
            complete = { attemptSpotifyExtraction(manualTrigger = true) },
        ) else TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            navigationIcon = {
                IconButton(
                    onClick = {
                        val wv = webViewRef
                        if (wv != null && wv.canGoBack()) wv.goBack() else closeOnce()
                    },
                    modifier = Modifier.testTag("spotify_login_back_btn"),
                ) {
                    Icon(
                        imageVector = if (webViewRef?.canGoBack() == true) {
                            Icons.AutoMirrored.Outlined.ArrowBack
                        } else {
                            Icons.Outlined.Close
                        },
                        contentDescription = "Close Spotify sign-in",
                    )
                }
            },
            title = {
                Column {
                    Text(
                        text = "Sign in to Spotify",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                    )
                    Text(
                        text = runCatching { Uri.parse(currentUrl).host }.getOrNull() ?: "accounts.spotify.com",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            actions = {
                Button(
                    onClick = { attemptSpotifyExtraction(manualTrigger = true) },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .testTag("spotify_complete_signin_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .padding(end = 2.dp),
                    )
                    Text(
                        text = "Complete",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            },
        )

        if (pageProgress in 1..99) {
            app.dazzit.player.ui.hig.HigProgressBar(
                progress = pageProgress / 100f,
                height = 3.dp,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (!television) Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = statusBanner ?: "Sign in to capture sp_dc for playlists & Canvas",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusBanner != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                )
                TextButton(
                    onClick = {
                        statusBanner = null
                        webViewRef?.loadUrl(SPOTIFY_WEB_PLAYER_URL)
                    },
                    modifier = Modifier.testTag("spotify_open_webplayer_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Web Player",
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = if (television) Modifier.fillMaxSize().tvWebFocus() else Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            setSupportMultipleWindows(true)
                            javaScriptCanOpenWindowsAutomatically = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            cacheMode = WebSettings.LOAD_DEFAULT
                            userAgentString = settings.userAgentString.replace("; wv", "")
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                pageProgress = newProgress
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: android.os.Message?,
                            ): Boolean {
                                val parent = view ?: return false
                                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                // Capture popup OAuth navigation (Google/Apple/Spotify) and load it in this WebView.
                                val temp = WebView(parent.context)
                                temp.webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        popupView: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val target = request?.url?.toString()
                                        val resolved = SpotifyClient.resolveInWebViewLoginUrl(target)
                                        if (resolved != null) {
                                            currentUrl = resolved
                                            parent.loadUrl(resolved)
                                        }
                                        popupView?.destroy()
                                        return true
                                    }
                                }
                                transport.webView = temp
                                resultMsg.sendToTarget()
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val nextUrl = request?.url?.toString() ?: return true
                                val resolved = SpotifyClient.resolveInWebViewLoginUrl(nextUrl)
                                if (resolved == null) {
                                    statusBanner = "Kept inside Spotify sign-in (blocked external redirect)."
                                    return true
                                }
                                // Rewrite intent:// / spotify:// / app-link attempts directly into WebView HTTPS load.
                                if (resolved != nextUrl) {
                                    currentUrl = resolved
                                    view?.loadUrl(resolved)
                                    return true
                                }
                                currentUrl = nextUrl
                                return false
                            }

                            @Suppress("OVERRIDE_DEPRECATION")
                            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                                val resolved = SpotifyClient.resolveInWebViewLoginUrl(url) ?: return true
                                if (resolved != url) {
                                    currentUrl = resolved
                                    view?.loadUrl(resolved)
                                    return true
                                }
                                currentUrl = resolved
                                return false
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (url != null) {
                                    currentUrl = url
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (url != null) {
                                    currentUrl = url
                                    CookieManager.getInstance().flush()
                                    if (isSpotifyWebPlayerDestination(url) && !autoCaptured && !extractionInFlight && !hasClosed) {
                                        attemptSpotifyExtraction(manualTrigger = false)
                                    }
                                }
                            }
                        }

                        webViewRef = this
                        loadUrl(SPOTIFY_LOGIN_URL)
                    }
                },
            )
        }
    }
}
