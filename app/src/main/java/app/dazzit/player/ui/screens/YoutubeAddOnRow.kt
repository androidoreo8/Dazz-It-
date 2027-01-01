package app.dazzit.player.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.dazzit.player.core.GitHubReleaseUpdater
import app.dazzit.player.core.InAppApkInstaller
import app.dazzit.player.stream.YoutubeAddOn
import app.dazzit.player.ui.hig.HigListRow
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Finds, downloads and hands over the separate YouTube add-on app. Android always asks before it installs. */
internal class YoutubeAddOnInstall(private val context: Context, private val scope: CoroutineScope, private val repoSlug: String) {
    var version by mutableStateOf(installedVersion())
        private set
    var status by mutableStateOf<String?>(null)
        private set
    /** Newer than what is installed, and already on this phone. */
    private var ready: GitHubReleaseUpdater.AddOnDownload? = null
    private var apk: File? = null
    private var job: Job? = null
    private var waitingForPermission = false

    private fun installedVersion() = YoutubeAddOn.version(context).takeIf { YoutubeAddOn.installed }

    /** Android's own screens cover the app, so look again on every return. */
    fun returned() {
        val now = installedVersion()
        if (now != version) {
            version = now
            status = null
            ready = null
        }
        if (waitingForPermission && InAppApkInstaller.canInstallPackages(context)) install()
        waitingForPermission = false
    }

    fun install() {
        if (!InAppApkInstaller.canInstallPackages(context)) {
            status = "Allow installs for Dazz It!, then come back"
            waitingForPermission = true
            InAppApkInstaller.openInstallPermissionSettings(context)
            return
        }
        val before = job
        job = scope.launch {
            before?.join()
            if (ready == null) fetch()
            val file = apk.takeIf { ready != null } ?: return@launch
            status = if (InAppApkInstaller.launchInstaller(context, file, isUpdate = false)) null else "Couldn't open the installer"
        }
    }

    private suspend fun fetch() {
        status = "Checking…"
        try {
            val found = GitHubReleaseUpdater.newestAddOn(repoSlug, GitHubReleaseUpdater.loadChannel(context)).getOrThrow()
            val have = version
            when {
                found == null -> status = "No add-on in this update channel yet"
                have != null && GitHubReleaseUpdater.compareSemver(found.version, have) <= 0 -> status = "Up to date · v$have"
                else -> {
                    apk = InAppApkInstaller.downloadApk(
                        context, found.url, "youtube-${found.version}", found.sha256, expectedPackage = YoutubeAddOn.PACKAGE,
                    ) { status = "Downloading… $it%" }.getOrThrow()
                    ready = found
                    status = null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = e.message ?: "Download failed"
        }
    }
}

@Composable
private fun rememberYoutubeAddOnInstall(repoSlug: String): YoutubeAddOnInstall {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val install = remember(repoSlug) { YoutubeAddOnInstall(context, scope, repoSlug) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { install.returned() }
    return install
}

/** Gets, updates and tests the separate YouTube add-on app. */
@Composable
internal fun YoutubeAddOnRow(repoSlug: String) {
    val context = LocalContext.current
    val install = rememberYoutubeAddOnInstall(repoSlug)
    val version = install.version
    var trouble by remember { mutableStateOf<String?>(null) }

    Column {
        HigListRow(
            "YouTube Add-on",
            subtitle = trouble ?: install.status ?: version?.let { "Installed · v$it · Tap to update" }
                ?: "Optional backup for YouTube songs · Tap to install",
            showDivider = version != null,
            onClick = { trouble = null; install.install() },
            modifier = Modifier.searchTarget("youtube_addon").testTag("youtube_addon"),
        )
        if (version != null) {
            HigListRow(
                "Test YouTube sound",
                showChevron = true,
                showDivider = false,
                onClick = {
                    runCatching {
                        context.startActivity(Intent().setClassName(YoutubeAddOn.PACKAGE, "${YoutubeAddOn.PACKAGE}.CheckActivity"))
                    }.onFailure { trouble = "Couldn't open the add-on" }
                },
                modifier = Modifier.testTag("youtube_addon_test"),
            )
        }
    }
}
