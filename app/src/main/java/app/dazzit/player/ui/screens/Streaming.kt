package app.dazzit.player.ui.screens

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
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
internal fun MusicHome(modifier: Modifier, play: (LibraryTrack) -> Unit, enqueue: (LibraryTrack) -> Unit, onRecap: () -> Unit) {
    val vm = playerModel()
    val activity = LocalActivity.current as ComponentActivity
    val keyboard = LocalSoftwareKeyboardController.current
    var input by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var page by remember { mutableStateOf("Discover") }
    val token = vm.musicLogin.token
    val authError = vm.musicLogin.error
    var results by remember { mutableStateOf(emptyList<LibraryTrack>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    val client = remember(activity) { Identity.getAuthorizationClient(activity) }
    fun authorized(access: String?) {
        vm.musicLogin.finish(access, if (access == null) "Sign-in unavailable" else null)
        if (access != null) page = "Liked"
    }
    LaunchedEffect(token) {
        if (token != null) page = "Liked"
    }
    LaunchedEffect(authError) {
        if (!authError.isNullOrBlank()) message = authError
    }
    val login = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        authorized(runCatching { client.getAuthorizationResultFromIntent(result.data).accessToken }.getOrNull())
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
            message = "Music unavailable"
        } finally { busy = false }
    }
    LazyColumn(modifier.statusBarsPadding(), contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("YouTube Music", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = {
                    if (token != null) {
                        vm.musicLogin.finish(null)
                        page = "Discover"
                    } else if (app.dazzit.player.BuildConfig.AUTH_ORIGIN.isNotBlank()) {
                        vm.musicLogin.openBrowser(activity)
                    } else {
                        val request = AuthorizationRequest.builder().setRequestedScopes(
                            listOf(Scope("https://www.googleapis.com/auth/youtube.readonly"))).build()
                        client.authorize(request).addOnSuccessListener(activity) { auth ->
                            val intent = auth.pendingIntent
                            if (intent == null) authorized(auth.accessToken)
                            else login.launch(IntentSenderRequest.Builder(intent).build())
                        }.addOnFailureListener(activity) { authorized(null) }
                    }
                }) { Text(if (token == null) "Sign in" else "Use guest") }
            }
            OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Search songs") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                trailingIcon = { IconButton(onClick = { search() }) { Icon(Icons.Default.Search, "Search") } })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (name in listOfNotNull("Discover", "Saved", if (token != null) "Liked" else null)) {
                    FilterChip(page == name, {
                        page = name
                        if (name == "Discover") { input = ""; query = "" }
                        reload++
                    }, { Text(name) })
                }
            }
            TextButton(onClick = onRecap) { Text("Listening recap") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotEmpty()) {
                Text(message)
                TextButton(onClick = { reload++ }) { Text("Retry") }
            }
        }
        items(results, key = { it.id }) { song ->
            Row(Modifier.fillMaxWidth().clickable { play(song) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (song.coverUrl.isNotBlank()) {
                    coil.compose.AsyncImage(
                        model = if (page == "Saved") java.io.File(activity.cacheDir, "songs/${song.videoId}/cover")
                            else song.coverUrl,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 12.dp).size(52.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { enqueue(song) }) { Icon(Icons.Default.Add, "Add to queue") }
            }
        }
    }
}

@Composable
internal fun StreamingSettings(options: StreamSettings, report: String) {
    val vm = playerModel()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Playback Buffer", style = MaterialTheme.typography.titleMedium)
        CacheMode.entries.forEach { mode ->
            Row(Modifier.fillMaxWidth().clickable { vm.streamOptions(options.copy(mode = mode)) },
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(options.mode == mode, null)
                Column(Modifier.padding(12.dp)) {
                    Text(mode.label)
                    Text(mode.hint, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text("Stream Resolver", style = MaterialTheme.typography.titleMedium)
        Resolver.entries.forEach { resolver ->
            Row(Modifier.fillMaxWidth().clickable { vm.streamOptions(options.copy(preferred = resolver)) },
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(options.preferred == resolver, null)
                Text(resolver.name, Modifier.padding(12.dp))
            }
        }
        @Composable fun setting(label: String, enabled: Boolean, change: (Boolean) -> StreamSettings) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f))
                Switch(enabled, { vm.streamOptions(change(it)) })
            }
        }
        setting("Auto Fallback", options.fallback) { options.copy(fallback = it) }
        setting("Mixed Queue", options.mixed) { options.copy(mixed = it) }
        setting("Prefer Local", options.preferLocal) { options.copy(preferLocal = it) }
        Text("Opus · $report")
        Text("Storage", style = MaterialTheme.typography.titleMedium)
        Text("Cache Limit")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1, 2, 5, 10).forEach { n ->
                FilterChip(options.limitGb == n, { vm.streamOptions(options.copy(limitGb = n)) }, { Text("$n GB") })
            }
        }
        Text("Songs, artwork, metadata", style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = vm::clearSongs) { Text("Clear Cache") }
    }
}
