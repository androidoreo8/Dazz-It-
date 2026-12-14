package app.dazzit.player.ui.screens

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import app.dazzit.player.BuildConfig
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dazzit.player.stream.*
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun playerModel(): DazzitViewModel = viewModel(viewModelStoreOwner = LocalActivity.current as ComponentActivity)

@Composable
internal fun HomeArtwork(track: LibraryTrack, contentDescription: String, modifier: Modifier) {
    if (track.videoId == null || track.coverUrl.isBlank()) {
        StitchTrackArtwork(track.uri, contentDescription, modifier)
    } else {
        val context = androidx.compose.ui.platform.LocalContext.current
        val cover = remember(track.videoId, track.uri) {
            java.io.File(context.cacheDir, "songs/${track.videoId}/cover").takeIf { it.isFile }
        }
        coil.compose.AsyncImage(model = cover ?: track.coverUrl, contentDescription = contentDescription,
            modifier = modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    }
}

@Composable
internal fun MusicHome(row: @Composable (Int, LibraryTrack) -> Unit) {
    val vm = playerModel()
    val activity = LocalActivity.current as ComponentActivity
    val keyboard = LocalSoftwareKeyboardController.current
    var input by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var page by remember { mutableStateOf("Discover") }
    val account = vm.musicLogin
    val token = account.token
    LaunchedEffect(token) { if (token != null) page = "Liked" }
    var results by remember { mutableStateOf(emptyList<LibraryTrack>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    val client = remember(activity) { Identity.getAuthorizationClient(activity) }
    fun failed(error: Exception) {
        val status = (error as? com.google.android.gms.common.api.ApiException)?.statusCode
        account.finish(null, when (status) {
            8 -> "Google Play services reported an internal error (8). Update Play services and try again. If it persists, check this build’s OAuth registration."
            10 -> "Google sign-in needs this build’s package and signing certificate registered."
            16, 12501 -> "Sign-in cancelled."
            null -> "Google sign-in failed. Check your connection and Google Play services."
            else -> "Google sign-in failed (error $status)."
        })
    }
    fun authorized(access: String?) {
        account.finish(access, if (access == null) "Google didn’t grant YouTube access." else null)
    }
    val login = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_CANCELED && result.data == null) {
            account.finish(null, "Sign-in cancelled.")
            return@rememberLauncherForActivityResult
        }
        try {
            authorized(client.getAuthorizationResultFromIntent(result.data).accessToken)
        } catch (e: Exception) { failed(e) }
    }
    fun authorize(retry: Boolean = true) {
        val request = AuthorizationRequest.builder().setRequestedScopes(
            listOf(Scope("https://www.googleapis.com/auth/youtube.readonly"))).build()
        client.authorize(request).addOnSuccessListener(activity) { auth ->
            val intent = auth.pendingIntent
            if (intent == null) authorized(auth.accessToken)
            else login.launch(IntentSenderRequest.Builder(intent).build())
        }.addOnFailureListener(activity) { error ->
            // Retry only an internal failure before Google shows any consent UI.
            if (retry && (error as? com.google.android.gms.common.api.ApiException)?.statusCode == 8) {
                authorize(retry = false)
            } else failed(error)
        }
    }
    fun search() {
        keyboard?.hide()
        query = input.trim()
        page = "Discover"
        reload++
    }
    LaunchedEffect(page, query, token, reload) {
        busy = true
        message = ""
        results = emptyList()
        val access = token
        try {
            results = withContext(Dispatchers.IO) {
                when (page) {
                    "Saved" -> vm.songs.saved()
                    "Liked" -> likedMusic(requireNotNull(access))
                    else -> catalogue(query)
                }
            }
            if (results.isEmpty()) message = "No songs found"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            message = if (page == "Liked") "Couldn’t load liked music. Check YouTube access or sign in again."
                else "Music unavailable"
        } finally { busy = false }
    }
    val tiny = LocalDazzitAdaptive.current.isTinyScreen
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("YouTube Music", Modifier.weight(1f),
            style = if (tiny) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface)
        TextButton(onClick = {
            if (token != null) {
                account.finish(null)
                page = "Discover"
            } else if (BuildConfig.AUTH_ORIGIN.isNotEmpty()) {
                account.openBrowser(activity)
            } else {
                account.finish(null)
                authorize()
            }
        }) { Text(if (token == null) "Sign in" else "Use guest") }
    }
    account.error?.let { error ->
        Text(error, style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (BuildConfig.AUTH_ORIGIN.isEmpty()) {
            val fingerprint = remember(activity) {
                runCatching {
                    @Suppress("DEPRECATION")
                    val cert = activity.packageManager.getPackageInfo(activity.packageName,
                        android.content.pm.PackageManager.GET_SIGNATURES).signatures!!.first()
                    java.security.MessageDigest.getInstance("SHA-1").digest(cert.toByteArray())
                        .joinToString(":") { "%02X".format(it) }
                }.getOrNull()
            }
            if (fingerprint != null) {
                TextButton(onClick = {
                    val clipboard = activity.getSystemService(android.content.ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText(
                        "Android OAuth", "${activity.packageName}\nSHA-1 $fingerprint"))
                }) { Text("Copy OAuth package and SHA-1") }
            }
        }
    }
    OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium,
        placeholder = { Text("Search songs", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search() }),
        trailingIcon = { IconButton(onClick = { search() }) { Icon(Icons.Default.Search, "Search") } })
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(listOfNotNull("Discover", "Saved", if (token != null) "Liked" else null)) { name ->
            FilterChip(page == name, {
                page = name
                if (name == "Discover") { input = ""; query = "" }
                reload++
            }, { Text(name, style = MaterialTheme.typography.labelLarge) })
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (message.isNotEmpty()) {
        Text(message, style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { reload++ }) { Text("Retry") }
    }
    var shown by remember(results) { mutableIntStateOf(8) }
    results.take(shown).forEachIndexed { index, song -> key(song.id) { row(index, song) } }
    if (shown < results.size) {
        TextButton(onClick = { shown += 8 }) { Text("Show more") }
    }
}

@Composable
internal fun StreamingSettings(options: StreamSettings, report: String) {
    val vm = playerModel()
    val icon = Icons.Outlined.MusicNote
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionHeader("Playback Buffer")
        CacheMode.entries.forEach { mode ->
            SelectableOptionCard(icon, mode.label, null, options.mode == mode, "buffer_$mode", mode.hint) {
                vm.streamOptions(options.copy(mode = mode))
            }
        }
        SectionHeader("Stream Resolver")
        Resolver.entries.forEach { resolver ->
            SelectableOptionCard(icon, resolver.name, null, options.preferred == resolver, "resolver_$resolver") {
                vm.streamOptions(options.copy(preferred = resolver))
            }
        }
        SettingsSwitchRow(icon, "Auto Fallback", options.fallback, "stream_fallback") {
            vm.streamOptions(options.copy(fallback = it))
        }
        SettingsSwitchRow(icon, "Mixed Queue", options.mixed, "stream_mixed") {
            vm.streamOptions(options.copy(mixed = it))
        }
        SettingsSwitchRow(icon, "Prefer Local", options.preferLocal, "stream_local") {
            vm.streamOptions(options.copy(preferLocal = it))
        }
        Text("Opus · $report", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SectionHeader("Storage")
        Text("Cache Limit", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf(1, 2, 5, 10)) { n ->
                FilterChip(options.limitGb == n, { vm.streamOptions(options.copy(limitGb = n)) }, { Text("$n GB") })
            }
        }
        Text("Includes songs, artwork and metadata.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = vm::clearSongs) { Text("Clear Cache") }
    }
}
