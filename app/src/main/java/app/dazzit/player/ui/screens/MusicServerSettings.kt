package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.UserSettings
import app.dazzit.player.stream.server.MusicServer
import app.dazzit.player.stream.server.ServerKind
import app.dazzit.player.stream.server.connectMusicServer
import app.dazzit.player.stream.server.safeServerError
import app.dazzit.player.stream.server.savedMusicServer
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicServerSettings(vm: DazzitViewModel, settings: UserSettings, playlists: List<CustomPlaylist>) {
    if (settings.homeFeedMode == HomeFeedMode.LOCAL) return
    var selected by remember { mutableStateOf<ServerKind?>(null) }
    for (kind in ServerKind.entries) key(kind) {
        val server = remember(settings.subsonicServersJson, settings.jellyfinServersJson) {
            settings.savedMusicServer(kind)
        }
        HigListRow(
            title = kind.label,
            subtitle = if (server == null) "Sign in" else "Browse library",
            showChevron = true,
            onClick = { selected = kind },
            modifier = Modifier.testTag("${kind.prefix}_server"),
        )
        if (selected == kind) {
            var editing by remember { mutableStateOf(false) }
            val close = { selected = null }
            HigSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                if (server == null || editing) {
                    ServerSignIn(vm, kind, server, onSaved = { editing = false }, onDismiss = close)
                } else {
                    MusicServerBrowser(vm, server, playlists, onEdit = { editing = true }, onDismiss = close)
                }
            }
        }
    }
}

@Composable
private fun ServerSignIn(
    vm: DazzitViewModel,
    kind: ServerKind,
    server: MusicServer?,
    onSaved: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Never put credentials in Android saved instance state.
    var address by remember { mutableStateOf(server?.baseUrl.orEmpty()) }
    var user by remember { mutableStateOf(server?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var confirm by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .imePadding().padding(HigSpacing.x2),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Text(kind.label, style = HigType.title2)
        OutlinedTextField(
            value = address, onValueChange = { address = it }, label = { Text("Server address") },
            placeholder = { Text("https://music.example.com") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            enabled = job == null, singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("${kind.prefix}_url_input"),
        )
        OutlinedTextField(
            value = user, onValueChange = { user = it }, label = { Text("Username") },
            enabled = job == null, singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("${kind.prefix}_user_input"),
        )
        OutlinedTextField(
            value = password, onValueChange = { password = it }, label = { Text("Password") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
            enabled = job == null, singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("${kind.prefix}_pass_input"),
        )
        error?.let { Text(it, style = HigType.body) }
        HigButton(
            if (job == null) "Sign in" else "Signing in…",
            enabled = job == null && user.isNotBlank() && address.isNotBlank(),
            modifier = Modifier.fillMaxWidth().testTag("${kind.prefix}_connect_button"),
            onClick = {
                error = null
                job = vm.launchServerRequest {
                    try {
                        val saved = withContext(Dispatchers.IO) {
                            connectMusicServer(kind, server, address, user, password)
                        }
                        vm.saveMusicServer(kind, saved)
                        password = ""
                        onSaved()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = safeServerError(e).message
                    } finally {
                        job = null
                    }
                }
            },
        )
        if (server != null) {
            if (confirm) Text("Songs from this server will stop working in your playlists.", style = HigType.footnote)
            HigButton(
                if (confirm) "Confirm sign out" else "Sign out",
                style = HigButtonStyle.Plain, destructive = true, enabled = job == null,
                onClick = {
                    if (confirm) {
                        vm.saveMusicServer(kind, "[]")
                        onDismiss()
                    } else confirm = true
                },
            )
        }
        HigButton("Cancel", style = HigButtonStyle.Gray, onClick = {
            if (server == null) onDismiss() else onSaved()
        })
    }
}
