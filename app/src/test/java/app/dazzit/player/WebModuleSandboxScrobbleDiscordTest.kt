package app.dazzit.player

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourceKind
import app.dazzit.player.data.ModuleSecurityRepository
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.hardware.AddonSourceManager
import app.dazzit.player.integrations.DiscordOnlineStatus
import app.dazzit.player.integrations.DiscordPresenceConfig
import app.dazzit.player.integrations.DiscordPresenceProtocol
import app.dazzit.player.integrations.PendingScrobble
import app.dazzit.player.integrations.ScrobbleConfig
import app.dazzit.player.integrations.ScrobbleManager
import app.dazzit.player.integrations.ScrobbleProtocol
import app.dazzit.player.integrations.ScrobbleServiceType
import app.dazzit.player.sandbox.AuditVerdict
import app.dazzit.player.sandbox.ModuleAuditLogEntry
import app.dazzit.player.sandbox.ModuleNetworkInterceptor
import app.dazzit.player.sandbox.ModuleSecurityException
import app.dazzit.player.sandbox.ModuleUrlGuard
import app.dazzit.player.sandbox.SandboxBlockCode
import app.dazzit.player.sandbox.SandboxPolicy
import app.dazzit.player.sandbox.SandboxedModuleMedia
import app.dazzit.player.sandbox.WebModuleManifest
import app.dazzit.player.sandbox.WebModuleResources
import app.dazzit.player.sandbox.WebModuleSecurityState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.screens.ModuleDetailsScreen
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WebModuleSandboxScrobbleDiscordTest {

    private class FakeInterceptorChain(
        private val initialRequest: Request,
        private val handler: (Request) -> Response,
    ) : Interceptor.Chain {
        val observedRequests = mutableListOf<Request>()

        override fun request(): Request = initialRequest

        override fun proceed(request: Request): Response {
            observedRequests += request
            return handler(request)
        }

        override fun call(): Call = throw UnsupportedOperationException("not needed in test")
        override fun connection(): Connection? = null
        override fun connectTimeoutMillis(): Int = 5_000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun readTimeoutMillis(): Int = 5_000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun writeTimeoutMillis(): Int = 5_000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
    }

    @Test
    fun manifestSchemaRejectsWildcardsPortsPathsSchemesUppercaseAndIpLiterals() {
        val validJson = """
            {
              "id": "acme-flac",
              "name": "Acme FLAC",
              "version": "1.2.3",
              "domains": ["cdn.example.com", "art.example.com", "example.com"],
              "resources": {
                "search": "/api/v1/search",
                "stream": "/api/v1/stream",
                "lyrics": "/api/v1/lyrics",
                "metadata": "/api/v1/meta"
              }
            }
        """.trimIndent()
        val parsed = ModuleUrlGuard.parseAndValidateManifest(
            rawJson = validJson,
            originUrl = "https://mod.example.com/manifest.json",
        ).getOrThrow()
        assertEquals("acme-flac", parsed.first.id)
        assertEquals("mod.example.com", parsed.second)
        assertEquals(listOf("cdn.example.com", "art.example.com", "example.com"), parsed.first.domains)
        assertEquals("/api/v1/search", parsed.first.resources.search)

        val noDomains = ModuleUrlGuard.parseAndValidateManifest(
            rawJson = """{"id":"legacy-mod","name":"Legacy Mod"}""",
            originUrl = "https://legacy.example.org/manifest.json",
        ).getOrThrow()
        assertNull(noDomains.first.domains)
        assertEquals("legacy.example.org", noDomains.second)

        for (badHost in listOf(
            "*.example.com",
            "cdn.example.com:8443",
            "cdn.example.com/v1",
            "https://cdn.example.com",
            "CDN.EXAMPLE.COM",
            "127.0.0.1",
            "[::1]",
            "localhost",
        )) {
            assertTrue(
                "Expected domain validation failure for '$badHost'",
                ModuleUrlGuard.validateDeclaredDomain(badHost).isFailure,
            )
        }
    }

    @Test
    fun exactHostMatchingIsolatesSubdomainsAndBlocksPublicHttpEvenWithLocalToggleOn() {
        val policy = SandboxPolicy(
            moduleId = "acme",
            originHost = "mod.example.com",
            declaredDomains = listOf("example.com", "cdn.example.com"),
            userApprovedHosts = setOf("sub.example.com"),
            allowLocalHttp = false,
        )

        assertTrue(ModuleUrlGuard.evaluateUrl(policy, "https://mod.example.com/api").allowed)
        assertTrue(ModuleUrlGuard.evaluateUrl(policy, "https://example.com/api").allowed)
        assertTrue(ModuleUrlGuard.evaluateUrl(policy, "https://cdn.example.com/song.flac").allowed)

        // Allowing example.com MUST NOT allow sub.example.com; declaredDomains ignores user fallback.
        val subDecision = ModuleUrlGuard.evaluateUrl(policy, "https://sub.example.com/song.flac")
        assertFalse(subDecision.allowed)
        assertEquals(SandboxBlockCode.HOST_NOT_ALLOWLISTED, subDecision.blockCode)

        // Public host plaintext HTTP is still blocked even when allowLocalHttp = true.
        val localEnabled = policy.copy(allowLocalHttp = true)
        val publicHttp = ModuleUrlGuard.evaluateUrl(localEnabled, "http://cdn.example.com/song.flac")
        assertFalse(publicHttp.allowed)
        assertEquals(SandboxBlockCode.HTTPS_REQUIRED, publicHttp.blockCode)
    }

    @Test
    fun ssrfProtectionsBlockPrivateLoopbackLinkLocalIpv6AndDnsRebinding() {
        val policy = SandboxPolicy(
            moduleId = "localtest",
            originHost = "mod.example.com",
            declaredDomains = null,
            userApprovedHosts = setOf(
                "127.0.0.1",
                "10.0.0.1",
                "172.16.4.2",
                "192.168.1.50",
                "169.254.169.254",
                "100.64.0.10",
                "::1",
                "fd00::1",
                "fe80::1",
                "::ffff:127.0.0.1",
                "localhost",
                "evil-rebind.com",
            ),
            allowLocalHttp = false,
        )

        for (target in listOf(
            "http://127.0.0.1:8080/a",
            "https://10.0.0.1/a",
            "https://172.16.4.2/a",
            "https://192.168.1.50/a",
            "https://169.254.169.254/latest/meta-data",
            "https://100.64.0.10/a",
            "https://[::1]/a",
            "https://[fd00::1]/a",
            "https://[fe80::1]/a",
            "https://[::ffff:127.0.0.1]/a",
            "http://localhost:3000/a",
        )) {
            val dec = ModuleUrlGuard.evaluateUrl(policy, target)
            assertFalse("Expected SSRF block for $target", dec.allowed)
            assertEquals(SandboxBlockCode.SSRF_BLOCKED, dec.blockCode)
        }

        // DNS rebinding: public-looking domain resolving to 10.0.0.5 is always blocked.
        val dnsRebind = ModuleUrlGuard.evaluateUrl(
            policy = policy,
            targetUrl = "https://evil-rebind.com/stream",
            resolvedIps = listOf("10.0.0.5"),
        )
        assertFalse(dnsRebind.allowed)
        assertEquals(SandboxBlockCode.SSRF_BLOCKED, dnsRebind.blockCode)

        // Enabling local HTTP allows private RFC1918/loopback targets cleanly while still blocking DNS rebinding.
        val withLocal = policy.copy(allowLocalHttp = true)
        assertTrue(ModuleUrlGuard.evaluateUrl(withLocal, "http://192.168.1.50:8080/navidrome").allowed)
        assertTrue(ModuleUrlGuard.evaluateUrl(withLocal, "http://127.0.0.1:4533/rest/ping").allowed)
        assertFalse(
            ModuleUrlGuard.evaluateUrl(withLocal, "https://evil-rebind.com/stream", listOf("10.0.0.5")).allowed,
        )

        // AddonSourceManager rejects binary/unsafe URLs even when malformed
        assertNull(AddonSourceManager.parseAndDescribeAddonUrl("https://cdn.example.com/plugin.dex", false))
        assertNull(AddonSourceManager.parseAndDescribeAddonUrl("file:///sdcard/mod.apk", false))
        assertNull(AddonSourceManager.parseAndDescribeAddonUrl("http://192.168.1.10/server", allowLocalHttp = false))
        assertNotNull(AddonSourceManager.parseAndDescribeAddonUrl("http://192.168.1.10/server", allowLocalHttp = true))
    }

    @Test
    fun networkInterceptorSanitizesCrossOriginRedirectsAndBlocksDowngradesOrUnlistedHops() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ModuleSecurityRepository(ctx)
        repo.registerManifest(
            moduleId = "mod1",
            originHost = "api.music.example",
            manifest = WebModuleManifest(
                id = "mod1",
                name = "Test Mod",
                version = "1.0",
                domains = listOf("cdn.music.example"),
            ),
        )

        val interceptor = ModuleNetworkInterceptor(
            policyProvider = { repo.policyFor("mod1", "https://api.music.example") },
            dnsResolver = { host ->
                when (host) {
                    "api.music.example", "cdn.music.example", "rogue.attacker.net" -> listOf("93.184.216.34")
                    else -> emptyList()
                }
            },
            auditRecorder = repo,
        )

        // 1. Cross-origin 302 to declared CDN strips Authorization/Cookie/Custom and retains Accept/User-Agent/Range.
        val req1 = Request.Builder()
            .url("https://api.music.example/stream/1")
            .header("Authorization", "Bearer top-secret")
            .header("Cookie", "session=xyz")
            .header("X-Custom-Token", "leak")
            .header("Accept", "audio/flac")
            .header("User-Agent", "DazzIt/1.0")
            .header("Range", "bytes=0-1023")
            .build()
        val chain1 = FakeInterceptorChain(req1) { r ->
            if (r.url.host == "api.music.example") {
                Response.Builder()
                    .request(r)
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "https://cdn.music.example/audio/1.flac")
                    .build()
            } else {
                Response.Builder()
                    .request(r)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("FLAC".toResponseBody("audio/flac".toMediaType()))
                    .build()
            }
        }
        val resp1 = interceptor.intercept(chain1)
        assertEquals(200, resp1.code)
        val forwarded = chain1.observedRequests.last()
        assertEquals("https://cdn.music.example/audio/1.flac", forwarded.url.toString())
        assertNull(forwarded.header("Authorization"))
        assertNull(forwarded.header("Cookie"))
        assertNull(forwarded.header("X-Custom-Token"))
        assertEquals("audio/flac", forwarded.header("Accept"))
        assertEquals("DazzIt/1.0", forwarded.header("User-Agent"))
        assertEquals("bytes=0-1023", forwarded.header("Range"))

        // 2. HTTPS -> HTTP redirect downgrade is blocked with 403
        val chainDowngrade = FakeInterceptorChain(
            Request.Builder().url("https://api.music.example/stream/2").build(),
        ) { r ->
            Response.Builder()
                .request(r)
                .protocol(Protocol.HTTP_1_1)
                .code(302)
                .message("Found")
                .header("Location", "http://cdn.music.example/audio/2.flac")
                .build()
        }
        val respDowngrade = interceptor.intercept(chainDowngrade)
        assertEquals(403, respDowngrade.code)
        assertEquals(SandboxBlockCode.HTTPS_DOWNGRADE.name, respDowngrade.header("X-Dazzit-Sandbox-Block"))

        // 3. Unlisted redirect target is blocked with 403
        val chainRogue = FakeInterceptorChain(
            Request.Builder().url("https://api.music.example/stream/3").build(),
        ) { r ->
            Response.Builder()
                .request(r)
                .protocol(Protocol.HTTP_1_1)
                .code(302)
                .message("Found")
                .header("Location", "https://rogue.attacker.net/track.mp3")
                .build()
        }
        val respRogue = interceptor.intercept(chainRogue)
        assertEquals(403, respRogue.code)
        assertEquals(SandboxBlockCode.HOST_NOT_ALLOWLISTED.name, respRogue.header("X-Dazzit-Sandbox-Block"))

        // 4. Cross-origin 307 POST with request body is refused; 303 converts POST -> GET and drops body
        val postBody = """{"q":"miles"}""".toRequestBody("application/json".toMediaType())
        val chain307 = FakeInterceptorChain(
            Request.Builder().url("https://api.music.example/search").post(postBody).build(),
        ) { r ->
            Response.Builder()
                .request(r)
                .protocol(Protocol.HTTP_1_1)
                .code(307)
                .message("Temporary Redirect")
                .header("Location", "https://cdn.music.example/search")
                .build()
        }
        val resp307 = interceptor.intercept(chain307)
        assertEquals(403, resp307.code)
        assertEquals(SandboxBlockCode.CROSS_ORIGIN_BODY_REFUSED.name, resp307.header("X-Dazzit-Sandbox-Block"))

        val chain303 = FakeInterceptorChain(
            Request.Builder()
                .url("https://api.music.example/search")
                .header("Authorization", "Bearer secret")
                .header("Accept", "application/json")
                .post(postBody)
                .build(),
        ) { r ->
            if (r.url.host == "api.music.example") {
                Response.Builder()
                    .request(r)
                    .protocol(Protocol.HTTP_1_1)
                    .code(303)
                    .message("See Other")
                    .header("Location", "https://cdn.music.example/results")
                    .build()
            } else {
                Response.Builder()
                    .request(r)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
        }
        val resp303 = interceptor.intercept(chain303)
        assertEquals(200, resp303.code)
        val postRedirected = chain303.observedRequests.last()
        assertEquals("GET", postRedirected.method)
        assertNull(postRedirected.body)
        assertNull(postRedirected.header("Authorization"))
        assertEquals("application/json", postRedirected.header("Accept"))
    }

    @Test
    fun networkInterceptorEnforcesSizeCapOnStreamedAndChunkedResponses() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ModuleSecurityRepository(ctx)
        repo.registerManifest(
            moduleId = "mod_cap",
            originHost = "api.music.example",
            manifest = WebModuleManifest(id = "mod_cap", name = "Cap Mod", version = "1.0"),
        )
        val interceptor = ModuleNetworkInterceptor(
            policyProvider = { repo.policyFor("mod_cap", "https://api.music.example") },
            dnsResolver = { listOf("93.184.216.34") },
            auditRecorder = repo,
            maxPayloadBytes = 16L,
        )

        fun chunkedBody(payload: ByteArray, declaredLength: Long = -1L): ResponseBody =
            object : ResponseBody() {
                private val src: BufferedSource = object : Source {
                    private var offset = 0
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        if (offset >= payload.size) return -1L
                        val n = minOf(byteCount, (payload.size - offset).toLong(), 5L).toInt()
                        sink.write(payload, offset, n)
                        offset += n
                        return n.toLong()
                    }
                    override fun timeout(): Timeout = Timeout.NONE
                    override fun close() {}
                }.buffer()
                override fun contentType() = "application/octet-stream".toMediaType()
                override fun contentLength(): Long = declaredLength
                override fun source(): BufferedSource = src
            }

        // Exact cap succeeds (e.g. chunked 206 audio range block within cap).
        val okChain = FakeInterceptorChain(
            Request.Builder().url("https://api.music.example/audio").header("Range", "bytes=0-15").build(),
        ) { r ->
            Response.Builder()
                .request(r)
                .protocol(Protocol.HTTP_1_1)
                .code(206)
                .message("Partial Content")
                .body(chunkedBody(ByteArray(16) { 1 }))
                .build()
        }
        val okResp = interceptor.intercept(okChain)
        assertEquals(16, okResp.body!!.bytes().size)

        // Chunked body exceeding cap fails with ModuleSecurityException(413) and logs BLOCKED.
        val overChain = FakeInterceptorChain(
            Request.Builder().url("https://api.music.example/stream").build(),
        ) { r ->
            Response.Builder()
                .request(r)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(chunkedBody(ByteArray(32) { 2 }, declaredLength = 10L))
                .build()
        }
        val overResp = interceptor.intercept(overChain)
        var thrown: ModuleSecurityException? = null
        try {
            overResp.body!!.bytes()
        } catch (e: ModuleSecurityException) {
            thrown = e
        }
        assertNotNull(thrown)
        assertEquals(413, thrown!!.statusCode)
        assertEquals(SandboxBlockCode.PAYLOAD_TOO_LARGE, thrown.blockCode)
        assertTrue(
            repo.snapshot.value.auditLogs["mod_cap"].orEmpty()
                .any { it.httpStatus == 413 && it.verdict == AuditVerdict.BLOCKED },
        )
    }

    @Test
    fun hlsDashManifestSubUrlValidationAndArtworkGuardEnforceAllowlists() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ModuleSecurityRepository(ctx)
        val policy = SandboxPolicy(
            moduleId = "hls_mod",
            originHost = "mod.stream.example",
            declaredDomains = listOf("cdn.stream.example", "art.stream.example"),
            allowLocalHttp = false,
        )

        val validHls = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-MAP:URI="https://cdn.stream.example/init.mp4"
            #EXT-X-KEY:METHOD=AES-128,URI="https://mod.stream.example/keys/k1.key"
            #EXTINF:4.0,
            seg_0001.m4s
        """.trimIndent()
        val okViolations = ModuleUrlGuard.validateMediaManifestSubUrls(
            manifestContent = validHls,
            manifestUrl = "https://cdn.stream.example/master/playlist.m3u8",
            policy = policy,
            dnsResolver = { listOf("93.184.216.34") },
        )
        assertTrue(okViolations.isEmpty())

        val evilHls = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="https://tracker.evil.example/key"
            #EXTINF:4.0,
            https://cdn.stream.example/seg1.ts
        """.trimIndent()
        val badViolations = ModuleUrlGuard.validateMediaManifestSubUrls(
            manifestContent = evilHls,
            manifestUrl = "https://cdn.stream.example/master/playlist.m3u8",
            policy = policy,
            dnsResolver = { listOf("93.184.216.34") },
        )
        assertEquals(1, badViolations.size)
        assertEquals(SandboxBlockCode.HOST_NOT_ALLOWLISTED, badViolations.first().second.blockCode)

        val allowedArt = SandboxedModuleMedia.guardModuleArtworkUrl(
            artworkUrl = "https://art.stream.example/cover/1200.jpg",
            policy = policy,
            dnsResolver = { listOf("93.184.216.34") },
            auditRecorder = repo,
        )
        assertEquals("https://art.stream.example/cover/1200.jpg", allowedArt)

        val blockedArt = SandboxedModuleMedia.guardModuleArtworkUrl(
            artworkUrl = "https://unlisted.other.org/cover.jpg",
            policy = policy,
            dnsResolver = { listOf("93.184.216.34") },
            auditRecorder = repo,
        )
        assertNull(blockedArt)
        assertEquals(2, repo.snapshot.value.auditLogs["hls_mod"]?.size)
    }

    @Test
    fun repositoryLocksDeclaredDomainsAllowsFallbackTogglesAndBoundsAuditLogsAt100() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = ModuleSecurityRepository(ctx)

        repo.registerManifest(
            moduleId = "declared_mod",
            originHost = "origin.example",
            manifest = WebModuleManifest(
                id = "declared_mod",
                name = "Declared",
                version = "1.0",
                domains = listOf("cdn.example"),
            ),
        )
        assertFalse(repo.setHostAllowed("declared_mod", "extra.example", true))
        assertTrue(repo.snapshot.value.modules["declared_mod"]?.userApprovedHosts.isNullOrEmpty())

        repo.registerManifest(
            moduleId = "open_mod",
            originHost = "open.example",
            manifest = WebModuleManifest(
                id = "open_mod",
                name = "Open",
                version = "1.0",
                domains = null,
            ),
        )
        repo.record("open_mod", "partner-cdn.example", "/cover.jpg", 403, AuditVerdict.BLOCKED, "Unlisted host")
        assertTrue("partner-cdn.example" in repo.snapshot.value.modules["open_mod"]!!.observedBlockedHosts)
        assertTrue(repo.setHostAllowed("open_mod", "partner-cdn.example", true))
        val policyAfter = repo.policyFor("open_mod", "https://open.example")
        assertTrue(ModuleUrlGuard.evaluateUrl(policyAfter, "https://partner-cdn.example/cover.jpg").allowed)

        repeat(125) { idx ->
            repo.record("open_mod", "open.example", "/track/$idx", 200, AuditVerdict.ALLOWED, "OK $idx")
        }
        val logs = repo.snapshot.value.auditLogs["open_mod"].orEmpty()
        assertEquals(ModuleSecurityRepository.MAX_AUDIT_ENTRIES_PER_MODULE, logs.size)
        assertEquals("OK 124", logs.first().reason)
        assertTrue(logs.none { "track" in it.path })

        // Paths saved by older builds are cleared on disk as soon as the app opens.
        val prefs = ctx.getSharedPreferences("dazzit_module_security", Context.MODE_PRIVATE)
        val (key, saved) = prefs.all.entries.single { "\"path\":\"/\"" in it.value.toString() }
        prefs.edit().putString(key, saved.toString().replace("\"path\":\"/\"", "\"path\":\"/track/SECRET\"")).commit()
        val reopened = ModuleSecurityRepository(ctx)
        assertTrue(reopened.snapshot.value.auditLogs["open_mod"].orEmpty().all { it.path == "/" })
        assertFalse("SECRET" in prefs.getString(key, "").orEmpty())
    }

    @Test
    fun moduleDetailsScreenShowsLockedDeclaredDomainsOrFallbackTogglesAndAuditLogs() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()

        // Case 1: Manifest declares `domains` -> locked, NO host switch rendered
        val declaredState = WebModuleSecurityState(
            moduleId = "m_locked",
            originHost = "api.locked.example",
            manifest = WebModuleManifest(
                id = "m_locked",
                name = "Locked Module",
                version = "2.0.0",
                resources = WebModuleResources(search = "/v2/search", stream = "/v2/stream"),
                domains = listOf("cdn.locked.example"),
            ),
        )
        val lockedView = ComposeView(activity)
        activity.setContentView(lockedView)
        lockedView.setContent {
            DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                ModuleDetailsScreen(
                    moduleId = "m_locked",
                    entry = AddonSourceEntry(
                        id = "m_locked",
                        name = "Locked Module",
                        url = "https://api.locked.example/manifest.json",
                        kind = AddonSourceKind.WEB_MODULE,
                        originHost = "api.locked.example",
                        declaredDomains = listOf("cdn.locked.example"),
                    ),
                    securityState = declaredState,
                    auditLogs = emptyList(),
                    allowLocalHttp = false,
                    onBack = {},
                    onToggleHostAllowed = { _, _ -> },
                    onClearAuditLog = {},
                    onProbeEndpoint = {},
                )
            }
        }
        flushComposeView(lockedView)
        assertTrue(findNodeByTag(lockedView, "module_manifest_card") != null)
        assertTrue(findNodeByTag(lockedView, "module_declared_host_cdn.locked.example") != null)
        assertTrue(findNodeByTag(lockedView, "module_declared_domains_locked_note") != null)
        assertNull(findNodeByTag(lockedView, "module_host_toggle_cdn.locked.example"))

        // Case 2: Manifest omits `domains` -> renders interactive toggle switch & audit log + Clear button
        var toggledHost: Pair<String, Boolean>? = null
        var cleared = false
        val openState = WebModuleSecurityState(
            moduleId = "m_open",
            originHost = "open.music.example",
            manifest = WebModuleManifest(
                id = "m_open",
                name = "Open Module",
                version = "1.0.0",
                domains = null,
            ),
            observedBlockedHosts = setOf("images.partner.example"),
        )
        val logs = listOf(
            ModuleAuditLogEntry(
                id = 1L,
                timestampMs = 1_700_000_000_000L,
                moduleId = "m_open",
                hostname = "images.partner.example",
                path = "/art.png",
                httpStatus = 403,
                verdict = AuditVerdict.BLOCKED,
                reason = "Host not in Allowed Websites",
            ),
        )
        val openView = ComposeView(activity)
        activity.setContentView(openView)
        openView.setContent {
            DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                ModuleDetailsScreen(
                    moduleId = "m_open",
                    entry = null,
                    securityState = openState,
                    auditLogs = logs,
                    allowLocalHttp = false,
                    onBack = {},
                    onToggleHostAllowed = { host, allowed -> toggledHost = host to allowed },
                    onClearAuditLog = { cleared = true },
                    onProbeEndpoint = {},
                )
            }
        }
        flushComposeView(openView)
        assertTrue(containsText(openView, "BLOCKED"))
        val toggleNode = findNodeByTag(openView, "module_host_toggle_images.partner.example")
        assertNotNull(toggleNode)
        clickSemanticsNode(openView, toggleNode!!)
        assertEquals("images.partner.example" to true, toggledHost)

        val clearNode = findNodeByTag(openView, "module_clear_audit_log_btn")
        assertNotNull(clearNode)
        clickSemanticsNode(openView, clearNode!!)
        assertTrue(cleared)

        controller.pause().stop().destroy()
    }

    @Test
    fun scrobbleProtocolThresholdMd5SignatureListenBrainzAndQueueWorkCorrectly() {
        assertFalse(ScrobbleProtocol.shouldScrobbleTrack(playedMs = 29_000L, durationMs = 29_000L, thresholdPercent = 50))
        assertEquals(100_000L, ScrobbleProtocol.requiredPlayMs(200_000L, 50))
        assertFalse(ScrobbleProtocol.shouldScrobbleTrack(99_999L, 200_000L, 50))
        assertTrue(ScrobbleProtocol.shouldScrobbleTrack(100_000L, 200_000L, 50))
        assertEquals(50_000L, ScrobbleProtocol.requiredPlayMs(200_000L, 25))
        assertEquals(240_000L, ScrobbleProtocol.requiredPlayMs(600_000L, 90))

        val sig = ScrobbleProtocol.computeApiSignature(
            params = mapOf(
                "track" to "So What",
                "api_key" to "KEY123",
                "method" to "track.updateNowPlaying",
                "artist" to "Miles Davis",
                "format" to "json",
            ),
            secret = "SECRET456",
        )
        assertEquals(32, sig.length)
        assertTrue(sig.all { it in '0'..'9' || it in 'a'..'f' })

        val nowPlaying = ScrobbleProtocol.buildListenBrainzPayload(
            listenType = "playing_now",
            title = "So What",
            artist = "Miles Davis",
            album = "Kind of Blue",
            durationMs = 562_000L,
            listenedAtEpochSec = 1_700_000_000L,
        )
        val nowEntry = nowPlaying.getJSONArray("payload").getJSONObject(0)
        assertFalse(nowEntry.has("listened_at"))

        val single = ScrobbleProtocol.buildListenBrainzPayload(
            listenType = "single",
            title = "So What",
            artist = "Miles Davis",
            album = "Kind of Blue",
            durationMs = 562_000L,
            listenedAtEpochSec = 1_700_000_000L,
        )
        val singleEntry = single.getJSONArray("payload").getJSONObject(0)
        assertEquals(1_700_000_000L, singleEntry.getLong("listened_at"))

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val manager = ScrobbleManager(ctx)
        val beforeCount = manager.status.value.queuedCount
        manager.enqueueOffline(
            PendingScrobble(
                id = "offline_test_item_1",
                service = ScrobbleServiceType.LAST_FM,
                title = "Blue in Green",
                artist = "Miles Davis",
                album = "Kind of Blue",
                durationMs = 327_000L,
                timestampEpochSec = 1_700_000_123L,
            ),
        )
        assertEquals(beforeCount + 1, manager.status.value.queuedCount)
    }

    @Test
    fun discordRichPresenceTemplatesAutoStatusAndSettingsPersistenceWork() = runBlocking {
        val sampleTrack = LibraryTrack(
            id = "t1",
            title = "Blue in Green",
            artist = "Miles Davis",
            album = "Kind of Blue",
            codec = LocalCodec.FLAC,
            format = AudioFormat(96_000, 24, 2),
            durationMs = 327_000L,
            bitrateKbps = 4608,
        )
        val cfg = DiscordPresenceConfig(
            enabled = true,
            appName = "Dazz It!",
            detailsTemplate = "{title}",
            stateTemplate = "{artist}, {bitDepth}",
            largeTextTemplate = "{album} ({codec} {sampleRate})",
            showTimestamps = true,
            showCodecBadge = true,
            playingStatus = DiscordOnlineStatus.ONLINE,
            pausedStatus = DiscordOnlineStatus.IDLE,
            clearActivityOnPause = false,
        )

        val playingOp3 = DiscordPresenceProtocol.buildPresenceUpdatePayload(
            config = cfg,
            track = sampleTrack,
            isPlaying = true,
            positionMs = 30_000L,
            durationMs = 327_000L,
            nowEpochMs = 1_700_000_100_000L,
        )
        assertEquals(3, playingOp3.getInt("op"))
        val playingD = playingOp3.getJSONObject("d")
        assertEquals("online", playingD.getString("status"))
        assertFalse(playingD.getBoolean("afk"))
        val activity = playingD.getJSONArray("activities").getJSONObject(0)
        assertEquals(2, activity.getInt("type"))
        assertEquals("Blue in Green", activity.getString("details"))
        assertEquals("Miles Davis, 24-bit", activity.getString("state"))
        assertEquals("Kind of Blue (FLAC 96kHz)", activity.getJSONObject("assets").getString("large_text"))
        assertTrue(activity.has("timestamps"))

        val pausedCleared = DiscordPresenceProtocol.buildPresenceUpdatePayload(
            config = cfg.copy(clearActivityOnPause = true, pausedStatus = DiscordOnlineStatus.DND),
            track = sampleTrack,
            isPlaying = false,
            positionMs = 30_000L,
            durationMs = 327_000L,
            nowEpochMs = 1_700_000_200_000L,
        )
        val pausedD = pausedCleared.getJSONObject("d")
        assertEquals("dnd", pausedD.getString("status"))
        assertEquals(0, pausedD.getJSONArray("activities").length())

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(ctx)
        repo.setAllowLocalHttpForModules(true)
        repo.setScrobbleConfig(ScrobbleConfig(lastFmEnabled = true, listenBrainzEnabled = true, thresholdPercent = 65))
        repo.setDiscordPresenceConfig(cfg)

        val latest = repo.settingsFlow.first()
        assertTrue(latest.allowLocalHttpForModules)
        assertTrue(latest.scrobbleConfig.lastFmEnabled)
        assertTrue(latest.scrobbleConfig.listenBrainzEnabled)
        assertEquals(65, latest.scrobbleConfig.thresholdPercent)
        assertTrue(latest.discordPresenceConfig.enabled)
        assertEquals(DiscordOnlineStatus.IDLE, latest.discordPresenceConfig.pausedStatus)
    }

    private fun flushComposeView(view: View) {
        val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(3600, View.MeasureSpec.EXACTLY)
        repeat(2) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            org.robolectric.shadows.ShadowLooper.idleMainLooper(24L, TimeUnit.MILLISECONDS)
            view.measure(wSpec, hSpec)
            view.layout(0, 0, 1080, 3600)
        }
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(24L, TimeUnit.MILLISECONDS)
    }

    private fun findComposeSemanticsRoot(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findComposeSemanticsRoot(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun findNodeByTag(root: View, tag: String): SemanticsNode? {
        val owner = findComposeSemanticsRoot(root) ?: return null
        val queue = ArrayDeque<SemanticsNode>()
        queue.add(owner.semanticsOwner.unmergedRootSemanticsNode)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.config.getOrNull(SemanticsProperties.TestTag) == tag) {
                return node
            }
            node.children.forEach { queue.add(it) }
        }
        return null
    }

    private fun containsText(root: View, needle: String): Boolean {
        val owner = findComposeSemanticsRoot(root) ?: return false
        val queue = ArrayDeque<SemanticsNode>()
        queue.add(owner.semanticsOwner.unmergedRootSemanticsNode)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val textList = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
            if (textList.any { it.text.contains(needle) }) return true
            node.children.forEach { queue.add(it) }
        }
        return false
    }

    private fun clickSemanticsNode(root: View, node: SemanticsNode) {
        node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        flushComposeView(root)
    }
}
