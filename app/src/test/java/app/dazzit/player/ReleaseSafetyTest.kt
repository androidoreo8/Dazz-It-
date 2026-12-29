package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.GitHubReleasePayload
import app.dazzit.player.core.GitHubReleaseUpdater
import app.dazzit.player.core.InAppApkInstaller
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.UpdateChannel
import app.dazzit.player.data.ServerSecrets
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.stream.isConnectionTrouble
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.PlaybackCheckpoints
import app.dazzit.player.ui.UpNextStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReleaseSafetyTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test fun eachChannelOnlyOffersItsOwnReleasesOrSteadierOnes() {
        fun release(tag: String, draft: Boolean = false) =
            GitHubReleasePayload(tag_name = tag, prerelease = "-" in tag, draft = draft)
        val all = listOf("v1.0.16", "v2.0.0-beta.2", "v1.0.17-nightly.9", "v2.0.1-nightly.1", "experiment-9").map { release(it) } +
            release("v9.0.0", draft = true)
        assertEquals("v1.0.16", GitHubReleaseUpdater.newest(all, UpdateChannel.STABLE)?.tag_name)
        assertEquals("v2.0.0-beta.2", GitHubReleaseUpdater.newest(all, UpdateChannel.BETA)?.tag_name)
        assertEquals("v2.0.1-nightly.1", GitHubReleaseUpdater.newest(all, UpdateChannel.NIGHTLY)?.tag_name)
        val promoted = all + release("v2.0.1")
        assertEquals("v2.0.1", GitHubReleaseUpdater.newest(promoted, UpdateChannel.NIGHTLY)?.tag_name)
    }

    @Test fun downloadedFileFingerprintIsSha256() {
        val file = File.createTempFile("update", ".apk").apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", InAppApkInstaller.fileSha256(file))
        file.delete()
    }

    @Test fun serverSignInNeverStaysInTheSettingsStore() = runBlocking {
        val repo = SettingsRepository(context)
        val servers = """[{"password":"hunter2"}]"""
        repo.setSubsonicServersJson(servers)
        assertEquals(servers, repo.settingsFlow.first().subsonicServersJson)
        assertEquals(servers, SettingsRepository(context).settingsFlow.first().subsonicServersJson)
        val stored = File(context.filesDir, "datastore").walkTopDown().filter { it.isFile }.map { it.readText() }.joinToString()
        assertFalse(stored.contains("hunter2"))
        repo.setSubsonicServersJson("[]")
        assertEquals("[]", repo.settingsFlow.first().subsonicServersJson)
    }

    @Test fun oldPlainSignInsAreRecognised() {
        assertTrue(ServerSecrets.mustMove("""[{"password":"x"}]"""))
        assertFalse(ServerSecrets.mustMove("[]"))
        assertFalse(ServerSecrets.mustMove(null))
        assertFalse(ServerSecrets.mustMove(ServerSecrets(context).put("test", """[{"password":"x"}]""")))
    }

    @Test fun onlyConnectionFailuresKeepASongInTheQueue() {
        assertTrue(isConnectionTrouble(IOException("wrapped", UnknownHostException("host"))))
        assertTrue(isConnectionTrouble(IOException("InnerTube HTTP 503")))
        assertFalse(isConnectionTrouble(IOException("No playable stream")))
    }

    @Test fun theQueueSurvivesARestart() = runBlocking {
        val file = File(context.filesDir, "up_next_test.json")
        val store = UpNextStore(file, PlaybackCheckpoints {})
        val songs = listOf("a", "b", "a").map {
            LibraryTrack(it, "Song $it", "Artist", "Album", LocalCodec.FLAC, AudioFormat(44100, 16, 2), 60000L, 780,
                Uri.parse("content://library/$it"))
        }
        store.save(songs)
        assertEquals(songs.map { it.id }, store.load().map { it.id })
        store.save(emptyList())
        assertFalse(file.exists())
    }
}
