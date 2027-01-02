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
import app.dazzit.player.stream.CookieValidationResult
import app.dazzit.player.stream.InnerTubeCookieParser
import app.dazzit.player.ui.theme.MonoSmStyle
import org.json.JSONObject

private const val INITIAL_LOGIN_URL = "https://google.com"
private const val YOUTUBE_MUSIC_HOME_URL = "https://music.youtube.com"

internal fun isYoutubeDestination(url: String?): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    val host = uri.host?.lowercase().orEmpty()
    return host == "youtube.com" || host.endsWith(".youtube.com")
}

internal fun isAllowedLoginNavigationUrl(url: String?): Boolean {
    val raw = url?.trim() ?: return false
    if (raw.equals("about:blank", ignoreCase = true)) return true
    val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
}

// Only what the WebView itself would send to the API host. google.com cookies stay with Google.
internal fun extractYoutubeCookiesFromManager(
    read: (String) -> String? = { CookieManager.getInstance().getCookie(it) },
): String = InnerTubeCookieParser.mergeCookieStrings(read(YOUTUBE_MUSIC_HOME_URL))

/**
 * Full-screen WebView login dialog for YouTube InnerTube cookie authentication.
 * Starts at https://google.com with JS + DOM storage enabled, monitors URL transitions to
 * youtube.com, and provides a manual "Complete Sign-In" top-bar action for SPA fallback.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InnerTubeLoginScreen(
    onCompleteSignIn: (cookieHeader: String, datasyncId: String?, pageId: String?, authUser: String?) -> Boolean,
    onClose: () -> Unit,
    television: Boolean = false,
) {
    var currentUrl by remember { mutableStateOf(INITIAL_LOGIN_URL) }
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

    fun attemptCookieExtraction(manualTrigger: Boolean) {
        if (hasClosed) return
        if (!manualTrigger && (autoCaptured || extractionInFlight)) return
        val wv = webViewRef
        val mergedCookies = extractYoutubeCookiesFromManager()
        when (val validation = InnerTubeCookieParser.validate(mergedCookies)) {
            is CookieValidationResult.MissingCookies -> {
                if (manualTrigger) {
                    statusBanner = "No session cookies yet. Sign in and visit YouTube first."
                }
            }
            is CookieValidationResult.MissingSapisid -> {
                if (manualTrigger) {
                    statusBanner = "Sign-in incomplete — open YouTube Music then tap Complete."
                }
            }
            is CookieValidationResult.Valid -> {
                autoCaptured = true
                extractionInFlight = true
                if (wv != null) {
                    wv.evaluateJavascript(
                        "(function(){try{var c=window.ytcfg;if(c&&c.get){var i=c.get('SESSION_INDEX');return JSON.stringify({ds:c.get('DATASYNC_ID')||null,pid:c.get('DELEGATED_SESSION_ID')||null,si:(i===undefined?null:i)});}}catch(e){}return '{}';})()",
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
                        val ds = parsed?.optString("ds")?.takeIf { it.isNotBlank() && it != "null" }
                        val pid = parsed?.optString("pid")?.takeIf { it.isNotBlank() && it != "null" }
                        val index = parsed?.optString("si")?.takeIf { it.isNotBlank() && it != "null" }
                        // Before the page has loaded it can't say which account it shows; wait for it.
                        if (!manualTrigger && ds == null) {
                            autoCaptured = false
                            return@evaluateJavascript
                        }
                        if (onCompleteSignIn(validation.cookieHeader, ds, pid, index)) {
                            closeOnce()
                        } else {
                            autoCaptured = false
                            if (manualTrigger) {
                                statusBanner = "Could not verify cookies. Refresh YouTube Music."
                            }
                        }
                    }
                } else {
                    extractionInFlight = false
                    if (onCompleteSignIn(validation.cookieHeader, null, null, null)) {
                        closeOnce()
                    } else {
                        autoCaptured = false
                        if (manualTrigger) {
                            statusBanner = "Could not verify cookies. Refresh YouTube Music."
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
            .testTag("innertube_webview_login_screen"),
    ) {
        if (television) TvLoginBar(
            view = webViewRef,
            host = runCatching { Uri.parse(currentUrl).host }.getOrNull().orEmpty(),
            failed = statusBanner != null,
            close = ::closeOnce,
            open = { statusBanner = null; webViewRef?.loadUrl(YOUTUBE_MUSIC_HOME_URL) },
            complete = { attemptCookieExtraction(manualTrigger = true) },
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
                    modifier = Modifier.testTag("innertube_login_back_btn"),
                ) {
                    Icon(
                        imageVector = if (webViewRef?.canGoBack() == true) {
                            Icons.AutoMirrored.Outlined.ArrowBack
                        } else {
                            Icons.Outlined.Close
                        },
                        contentDescription = "Close login",
                    )
                }
            },
            title = {
                Column {
                    Text(
                        text = "Sign in",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                    )
                    Text(
                        text = runCatching { Uri.parse(currentUrl).host }.getOrNull() ?: "google.com",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            actions = {
                Button(
                    onClick = { attemptCookieExtraction(manualTrigger = true) },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .testTag("innertube_complete_signin_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .padding(end = 2.dp),
                    )
                    Text(
                        text = "Complete Sign-In",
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

        // Helper bar: quick jump to YouTube Music once Google sign-in succeeds + error status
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
                    text = statusBanner ?: "Sign in on Google, then open YouTube",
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
                        webViewRef?.loadUrl(YOUTUBE_MUSIC_HOME_URL)
                    },
                    modifier = Modifier.testTag("innertube_open_ytmusic_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Open YouTube",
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
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            cacheMode = WebSettings.LOAD_DEFAULT
                            userAgentString = settings.userAgentString.replace("; wv", "")
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                pageProgress = newProgress
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val nextUrl = request?.url?.toString()
                                if (!isAllowedLoginNavigationUrl(nextUrl)) {
                                    return true
                                }
                                if (nextUrl != null) {
                                    currentUrl = nextUrl
                                }
                                return false
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (url != null) {
                                    currentUrl = url
                                    if (isYoutubeDestination(url) && !autoCaptured && !extractionInFlight && !hasClosed) {
                                        CookieManager.getInstance().flush()
                                        attemptCookieExtraction(manualTrigger = false)
                                    }
                                }
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                if (url != null) {
                                    currentUrl = url
                                    if (isYoutubeDestination(url) && !autoCaptured && !extractionInFlight && !hasClosed) {
                                        CookieManager.getInstance().flush()
                                        attemptCookieExtraction(manualTrigger = false)
                                    }
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (url != null) {
                                    currentUrl = url
                                    CookieManager.getInstance().flush()
                                    if (isYoutubeDestination(url) && !autoCaptured && !extractionInFlight && !hasClosed) {
                                        attemptCookieExtraction(manualTrigger = false)
                                    }
                                }
                            }
                        }

                        webViewRef = this
                        loadUrl(INITIAL_LOGIN_URL)
                    }
                },
            )
        }
    }
}
