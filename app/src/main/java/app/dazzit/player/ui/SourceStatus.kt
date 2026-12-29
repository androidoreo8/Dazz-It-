package app.dazzit.player.ui

import app.dazzit.player.core.AudioUiEnhancementSettings
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.ModuleSecurityRepository
import app.dazzit.player.data.UserSettings
import app.dazzit.player.net.useCancellableResponse
import app.dazzit.player.net.withCancellableHttp
import app.dazzit.player.sandbox.ModuleNetworkInterceptor
import app.dazzit.player.stream.InnerTubeSession
import app.dazzit.player.stream.NetworkShareClient
import app.dazzit.player.stream.NetworkShareConfig
import app.dazzit.player.stream.QobuzClient
import app.dazzit.player.stream.TidalClient
import app.dazzit.player.stream.catalogue
import app.dazzit.player.stream.server.ServerError
import app.dazzit.player.stream.server.ServerKind
import app.dazzit.player.stream.server.SubsonicServer
import app.dazzit.player.stream.server.safeServerError
import app.dazzit.player.stream.server.savedMusicServer
import app.dazzit.player.stream.spotify.SpotifyManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.Request

/** One place music comes from. [check] is null when there is nothing to test yet. */
internal class MusicSource(val id: String, val name: String, val status: String, val check: (suspend () -> String)?)

internal data class SourceResult(val ok: Boolean, val text: String)

/** Runs one test. Addresses, names and sign-in details never reach the result. */
internal suspend fun MusicSource.test(): SourceResult {
    val run = check ?: return SourceResult(false, status)
    return try {
        SourceResult(true, withContext(Dispatchers.IO) { withTimeout(20_000L) { withCancellableHttp { run() } } })
    } catch (_: TimeoutCancellationException) {
        SourceResult(false, "Took too long to answer")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        SourceResult(false, safeServerError(failure).message ?: "Not working")
    }
}

internal fun musicSources(
    settings: UserSettings,
    prefs: AudioUiEnhancementSettings,
    youtube: InnerTubeSession?,
    spotify: SpotifyManager,
    modules: ModuleSecurityRepository,
): List<MusicSource> = buildList {
    add(MusicSource("youtube", "YouTube Music", if (youtube != null) "Signed in" else "Guest") {
        if (catalogue("music", youtube).isEmpty()) throw ServerError("Search found nothing")
        "Search works"
    })
    if (!settings.spotifyUnofficialEnabled) add(MusicSource("spotify", "Spotify", "Off", null))
    else if (!spotify.isSignedIn) add(MusicSource("spotify", "Spotify", "Not signed in", null))
    else add(MusicSource("spotify", "Spotify", "Signed in") {
        spotify.ensureValidTokens() ?: throw ServerError("Sign in again")
        "Sign-in works"
    })
    for (kind in ServerKind.entries) {
        val server = settings.savedMusicServer(kind)
        add(MusicSource(kind.prefix, kind.label, if (server == null) "Not set up" else "Signed in", server?.let {
            {
                if (it is SubsonicServer) it.ping() else it.artists(0, 1)
                "Server answers"
            }
        }))
    }
    val share = runCatching {
        Json { ignoreUnknownKeys = true }.decodeFromString<List<NetworkShareConfig>>(settings.networkSharesJson)
    }.getOrNull()?.firstOrNull { it.host.isNotBlank() }
    add(MusicSource("share", "Network share", if (share == null) "Not set up" else "Saved", share?.let {
        {
            NetworkShareClient.testConnection(it).getOrThrow()
            "Can be reached"
        }
    }))
    val qobuz = prefs.qobuzAuthToken.trim()
    add(MusicSource("qobuz", "Qobuz", if (qobuz.isEmpty()) "Not set up" else "Token saved", if (qobuz.isEmpty()) null else {
        {
            if (!QobuzClient.verifyAuthToken(qobuz).valid) throw ServerError("Sign-in wasn't accepted")
            "Sign-in works"
        }
    }))
    val tidal = prefs.tidalAccessToken.trim()
    add(MusicSource("tidal", "TIDAL", if (tidal.isEmpty()) "Not set up" else "Token saved", if (tidal.isEmpty()) null else {
        {
            if (!TidalClient.verifyToken(tidal).valid) throw ServerError("Sign-in wasn't accepted")
            "Sign-in works"
        }
    }))
    for (entry in settings.addonSources.sources) {
        val on = settings.webModulesEnabled && entry.enabled
        add(MusicSource("module:${entry.id}", entry.name, if (on) "On" else "Off", if (!on) null else {
            { modules.reach(entry, settings.allowLocalHttpForModules) }
        }))
    }
}

/** Asks only whether the module's site answers, through the same sandbox as everything else it does. */
private fun ModuleSecurityRepository.reach(entry: AddonSourceEntry, allowLocalHttp: Boolean): String {
    val client = ModuleNetworkInterceptor.buildSandboxedClient(
        policyProvider = {
            policyFor(entry.id, entry.url, entry.declaredDomains).copy(allowLocalHttp = allowLocalHttp)
        },
        auditRecorder = this,
    )
    val request = Request.Builder().url(entry.apiEndpointHint ?: entry.url).header("User-Agent", "DazzIt/1.0").build()
    val code = client.newCall(request).useCancellableResponse { it.code }
    if (code >= 500) throw ServerError("The site has a problem right now")
    return "Can be reached"
}
