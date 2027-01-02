package app.dazzit.player.ui.tv

import android.content.Intent
import android.provider.Settings
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import app.dazzit.player.BuildConfig
import app.dazzit.player.core.CheckedUpdateResult
import app.dazzit.player.core.GitHubReleaseUpdater
import app.dazzit.player.core.InAppApkInstaller
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.hardware.LibraryScanner
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.screens.InnerTubeLoginScreen
import app.dazzit.player.ui.screens.SpotifyLoginScreen
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.wheel.*
import kotlinx.coroutines.launch

private fun toggle(name: String, enabled: Boolean, change: (Boolean) -> Unit) =
    tvRow(name, if (enabled) "On" else "Off") { change(!enabled) }

@Composable
internal fun tvSettingsRows(
    page: WheelPage, state: WheelShellState, ui: DazzitUiState, vm: DazzitViewModel,
    performance: (Boolean) -> Unit,
): List<WheelRow> {
    val settings = ui.settings
    return when (page.arg) {
        TvScreen.THEME.name -> XmbColorTheme.entries.map { theme ->
            tvRow(theme.title, if (theme == settings.xmbColorTheme) "Selected" else "") {
                vm.setCustomAccent(0L)
                vm.setXmbColorTheme(theme)
            }
        }
        TvScreen.SOURCES.name -> sourceRows(ui, vm, state)
        TvScreen.OUTPUT.name -> {
            val context = LocalContext.current
            var notice by remember { mutableStateOf("") }
            listOf(
                tvRow("Current output", ui.activeOutputDeviceName) { vm.scanOutputs() },
                tvRow("TV sound settings", notice) {
                    runCatching { context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) }
                        .onFailure { notice = "Use the TV settings menu" }
                },
                tvRow("Save EQ for this output") { vm.pinCurrentEqToActiveDevice() },
                tvRow("Forget output EQ") { vm.unpinEqForActiveDevice() },
            )
        }
        TvScreen.SOUND.name -> listOf(
            toggle("Equalizer", ui.eqEnabled) { vm.toggleEqEnabled(it) },
            toggle("Pure mode", settings.pureMode) { vm.setPureMode(it) },
            tvRow("Bass", "${settings.bassDb} dB") {
                vm.setBassDb(if (settings.bassDb >= 6) -6f else settings.bassDb + 1f)
            },
            tvRow("Treble", "${settings.trebleDb} dB") {
                vm.setTrebleDb(if (settings.trebleDb >= 6) -6f else settings.trebleDb + 1f)
            },
            tvRow("Reset tone") { vm.setBassDb(0f); vm.setTrebleDb(0f) },
        )
        TvScreen.UPDATES.name -> updateRows(ui)
        else -> listOf(
            state.link(TvScreen.THEME), state.link(TvScreen.SOURCES), state.link(TvScreen.OUTPUT),
            state.link(TvScreen.SOUND), state.link(TvScreen.DEVICES), state.link(TvScreen.WIDDIT),
            state.link(TvScreen.UPDATES),
            toggle("Performance mode", LocalDeepPerformanceMode.current, performance),
        )
    }
}

@Composable
private fun sourceRows(ui: DazzitUiState, vm: DazzitViewModel, state: WheelShellState): List<WheelRow> {
    val context = LocalContext.current
    var notice by remember { mutableStateOf("") }
    val read = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.scanAllStorage(LibraryScanDepth.QUICK) else notice = "Access denied"
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) vm.addFolderToLibrary(it, LibraryScanDepth.QUICK)
    }
    val web = remember { runCatching { WebView.getCurrentWebViewPackage() != null }.getOrDefault(false) }
    return buildList {
        add(tvRow("Scan music", if (ui.isScanningLibrary) "Scanning" else notice.ifEmpty { "${ui.queue.size} songs" }) {
            if (!ui.isScanningLibrary) {
                notice = ""
                if (LibraryScanner.hasAllStorageAudioPermission(context)) vm.scanAllStorage(LibraryScanDepth.QUICK)
                else read.launch(LibraryScanner.requiredAudioReadPermission())
            }
        })
        add(tvRow("Add folder") {
            runCatching { folder.launch(null) }.onFailure { notice = "No folder picker" }
        })
        val mode = ui.settings.homeFeedMode
        add(tvRow("Library sources", mode.title) {
            vm.setHomeFeedMode(HomeFeedMode.entries[(mode.ordinal + 1) % HomeFeedMode.entries.size])
        })
        if (!ui.localOnly) {
            if (vm.musicLogin.isSignedIn) {
                add(tvRow("Sync music") { vm.syncYoutubeMusicPlaylists() })
                add(tvRow("Sign out of music") {
                    vm.musicLogin.signOut()
                    vm.clearYoutubeLikedTracks()
                    state.pop()
                })
            } else if (web) add(state.link(TvScreen.MUSIC_LOGIN))
            add(toggle("Unofficial playlist sync", ui.settings.spotifyUnofficialEnabled) {
                vm.setSpotifyUnofficialEnabled(it)
            })
            if (ui.settings.spotifyUnofficialEnabled && vm.spotify.isSignedIn) {
                add(tvRow("Sync playlists") { vm.syncSpotifyAccount() })
                add(tvRow("Sign out of playlists") { vm.signOutSpotify(); state.pop() })
            } else if (web && ui.settings.spotifyUnofficialEnabled) add(state.link(TvScreen.PLAYLIST_LOGIN))
            if (!web) add(tvRow("Sign-in unavailable", "System web component missing") { state.pop() })
        }
    }
}

@Composable
internal fun TvSignIn(page: WheelPage, state: WheelShellState, vm: DazzitViewModel) {
    val focus = LocalFocusManager.current
    LaunchedEffect(page) { focus.moveFocus(FocusDirection.Next) }
    val close: () -> Unit = { if (state.stack.last() === page) state.pop() }
    if (page.arg == TvScreen.MUSIC_LOGIN.name) {
        InnerTubeLoginScreen(
            onCompleteSignIn = { cookies, sync, id, user ->
                vm.musicLogin.completeCookieSignIn(cookies, sync, id, user).also {
                    if (it) vm.refreshYoutubeLikedTracks()
                }
            },
            onClose = close,
        )
    } else SpotifyLoginScreen(onCompleteSignIn = vm::completeSpotifySignIn, onClose = close)
    // A provider can redirect indefinitely. Back must always leave sign-in.
    BackHandler(onBack = close)
}

@Composable
private fun updateRows(ui: DazzitUiState): List<WheelRow> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val channel = remember { GitHubReleaseUpdater.loadChannel(context) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf(BuildConfig.VERSION_NAME) }
    var available by remember { mutableStateOf<CheckedUpdateResult?>(null) }
    return buildList {
        add(tvRow("Check for updates", notice) {
            if (!busy) {
                busy = true
                available = null
                notice = "Checking"
                scope.launch {
                    val result = GitHubReleaseUpdater.checkLatestRelease(
                        ui.settings.githubUpdaterRepoSlug, BuildConfig.VERSION_NAME, "", 0L, channel,
                    ).getOrNull()
                    notice = when {
                        result == null -> "Check failed"
                        !result.updateAvailable -> "Up to date"
                        !result.hasCompatibleApk -> "No compatible update"
                        else -> { available = result; result.latestVersion }
                    }
                    busy = false
                }
            }
        })
        available?.let { release ->
            add(tvRow("Install update", release.latestVersion) {
                if (!busy && !InAppApkInstaller.canInstallPackages(context)) {
                    notice = "Allow installation and try again"
                    InAppApkInstaller.openInstallPermissionSettings(context)
                } else if (!busy) {
                    busy = true
                    notice = "Downloading"
                    scope.launch {
                        val file = InAppApkInstaller.downloadApk(
                            context, release.releasePageUrl, release.latestVersion, release.apkSha256,
                        ) { notice = "$it% downloaded" }.getOrNull()
                        notice = if (file != null && InAppApkInstaller.launchInstaller(context, file))
                            "Ready to install" else "Update failed"
                        busy = false
                    }
                }
            })
        }
    }
}
