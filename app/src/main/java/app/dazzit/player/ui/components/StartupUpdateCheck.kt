package app.dazzit.player.ui.components

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.BuildConfig
import app.dazzit.player.core.CheckedUpdateResult
import app.dazzit.player.core.GitHubReleaseUpdater
import app.dazzit.player.data.UserSettings
import kotlinx.coroutines.delay

private const val RECHECK_MS = 3 * 60 * 60 * 1000L
private val retryAfterMs = longArrayOf(15_000L, 60_000L, 300_000L)

internal fun updateCheckDue(sinceLastMs: Long?, sameChannelAndRepo: Boolean): Boolean =
    sinceLastMs == null || !sameChannelAndRepo || sinceLastMs >= RECHECK_MS

/**
 * Looks for a newer release on the chosen channel each time the app opens, in every Home mode.
 *
 * The app can stay alive for days while music plays, so coming back to it also counts after three hours.
 * A check that was cut short or failed is not remembered as done.
 */
@Composable
internal fun StartupUpdateCheck(
    ready: Boolean,
    settings: UserSettings,
    onFound: (CheckedUpdateResult) -> Unit,
) {
    if (!ready) return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latest by rememberUpdatedState(settings)
    val found by rememberUpdatedState(onFound)
    val last = remember { arrayOfNulls<Pair<String, Long>>(1) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            for (attempt in 0..retryAfterMs.size) {
                val slug = latest.githubUpdaterRepoSlug.ifBlank { GitHubReleaseUpdater.DEFAULT_REPO_SLUG }
                val channel = GitHubReleaseUpdater.loadChannel(context)
                val key = "$slug ${channel.id}"
                val since = last[0]?.let { SystemClock.elapsedRealtime() - it.second }
                if (!updateCheckDue(since, last[0]?.first == key)) break
                val result = GitHubReleaseUpdater.checkLatestRelease(
                    repoSlug = slug,
                    currentVersion = BuildConfig.VERSION_NAME,
                    neverRemindVersion = latest.updaterNeverRemindVersion,
                    snoozedUntilMs = latest.updaterSnoozedUntilMs,
                    channel = channel,
                )
                if (channel != GitHubReleaseUpdater.loadChannel(context) ||
                    slug != latest.githubUpdaterRepoSlug.ifBlank { GitHubReleaseUpdater.DEFAULT_REPO_SLUG }
                ) continue
                val checked = result.getOrNull()
                if (checked != null) {
                    last[0] = key to SystemClock.elapsedRealtime()
                    Log.i("DazzItUpdater", "Startup check: latest=${checked.latestVersion} newer=${checked.updateAvailable} channel=${channel.id}")
                    if (checked.updateAvailable && !checked.suppressedByPreference) found(checked)
                    break
                }
                Log.w("DazzItUpdater", "Startup check failed: ${result.exceptionOrNull()?.message}")
                if (attempt < retryAfterMs.size) delay(retryAfterMs[attempt])
            }
        }
    }
}
