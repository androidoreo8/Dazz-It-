package app.dazzit.player

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.GitHubReleasePayload
import app.dazzit.player.core.GitHubReleaseUpdater
import app.dazzit.player.core.GitHubReleaseAsset
import app.dazzit.player.core.InAppApkInstaller
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.UpdateChannel
import app.dazzit.player.data.ServerSecrets
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.hardware.PlaybackFailure
import app.dazzit.player.hardware.focusAfterChange
import app.dazzit.player.hardware.isDecoderFailure
import app.dazzit.player.stream.MatchFailures
import app.dazzit.player.stream.Resolver
import app.dazzit.player.stream.StreamSettings
import app.dazzit.player.stream.isConnectionTrouble
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.PlaybackCheckpoints
import app.dazzit.player.ui.UpNextStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.buffer
import okio.sink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReleaseSafetyTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test fun eachChannelOnlyOffersItsOwnReleasesOrSteadierOnes() {
        fun release(tag: String, draft: Boolean = false) =
            GitHubReleasePayload(tag_name = tag, prerelease = "-" in tag, draft = draft)
        val all = listOf("v1.0.16", "v2.0.0-beta.2", "v1.0.17-nightly.9", "v2.0.1-nightly.1", "experiment-9", "v9.0.0-nightly.10", "v9.0.0-beta.0").map { release(it) } +
            release("v9.0.0", draft = true)
        assertEquals("v1.0.16", GitHubReleaseUpdater.newest(all, UpdateChannel.STABLE)?.tag_name)
        assertEquals("v2.0.0-beta.2", GitHubReleaseUpdater.newest(all, UpdateChannel.BETA)?.tag_name)
        assertEquals("v2.0.1-nightly.1", GitHubReleaseUpdater.newest(all, UpdateChannel.NIGHTLY)?.tag_name)
        val promoted = all + release("v2.0.1")
        assertEquals("v2.0.1", GitHubReleaseUpdater.newest(promoted, UpdateChannel.NIGHTLY)?.tag_name)
        assertEquals("v2.0.1", GitHubReleaseUpdater.newest(promoted, UpdateChannel.STABLE)?.tag_name)
    }

    @Test fun installerUsesOnlyTheMatchingBuildAndSupportedArchitecture() {
        val v7 = GitHubReleaseAsset("DazzIt.-v1.0.17-nightly.5-armv7-Android8+.apk")
        val v8 = GitHubReleaseAsset("DazzIt.-v1.0.17-nightly.5-armv8-Android8+.apk")
        val stale = v8.copy(name = v8.name.replace("nightly.5", "nightly.4"))
        val release = GitHubReleasePayload(tag_name = "v1.0.17-nightly.5", assets = listOf(stale, v7, v8))
        assertEquals(v8, GitHubReleaseUpdater.compatibleApk(release, listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(v7, GitHubReleaseUpdater.compatibleApk(release, listOf("armeabi-v7a")))
        assertEquals(null, GitHubReleaseUpdater.compatibleApk(release, listOf("x86_64")))
        assertEquals(null, GitHubReleaseUpdater.compatibleApk(release.copy(assets = listOf(stale, v7)), listOf("arm64-v8a")))
    }

    @Test fun tvWith32BitAndroidNeverFallsBackToAnArm64Package() {
        val arm64 = GitHubReleaseAsset("DazzIt.-v2.5.1-armv8-Android8+.apk")
        val arm32 = GitHubReleaseAsset("DazzIt.-v2.5.1-armv7-Android8+.apk")
        val release = GitHubReleasePayload(tag_name = "v2.5.1", assets = listOf(arm64, arm32))
        val tv = listOf("armeabi-v7a", "armeabi")
        assertEquals(arm32, GitHubReleaseUpdater.compatibleApk(release, tv))
        assertEquals(null, GitHubReleaseUpdater.compatibleApk(release.copy(assets = listOf(arm64)), tv))
        assertEquals(null, GitHubReleaseUpdater.compatibleApk(release.copy(assets = listOf(arm32, arm32)), tv))
    }

    @Suppress("DEPRECATION")
    @Test fun updatesRequireCurrentSignersAndAnIncreasingVersion() {
        val ours = setOf("first", "second")
        for (sdk in 26..36) {
            val flags = InAppApkInstaller.signingFlags(sdk)
            assertTrue(flags and PackageManager.GET_SIGNATURES != 0)
            assertEquals(sdk >= 28, flags and PackageManager.GET_SIGNING_CERTIFICATES != 0)
        }
        InAppApkInstaller.requireValidUpdate(152, 151, ours.reversed().toSet(), ours)
        for (candidate in listOf(emptySet(), setOf("first"), setOf("another"))) {
            assertThrows(IllegalArgumentException::class.java) {
                InAppApkInstaller.requireValidUpdate(152, 151, candidate, ours)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            InAppApkInstaller.requireValidUpdate(152, 151, emptySet(), emptySet())
        }
        for (version in 150L..151L) assertThrows(IllegalArgumentException::class.java) {
            InAppApkInstaller.requireValidUpdate(version, 151, ours, ours)
        }
    }

    @Test fun retryOnlyReusesAnUnchangedApkThatStillPassesInstallerChecks() {
        val apk = File.createTempFile("cached", ".apk")
        try {
            apk.writeText("first")
            val digest = InAppApkInstaller.fileSha256(apk)
            var checks = 0
            assertTrue(InAppApkInstaller.reusableApk(apk, digest) { checks++ })
            assertEquals(1, checks)
            assertFalse(InAppApkInstaller.reusableApk(apk, digest) { error("wrong app") })
            assertFalse(InAppApkInstaller.reusableApk(apk, "") {})
            apk.writeText("changed")
            assertFalse(InAppApkInstaller.reusableApk(apk, digest) {})
        } finally {
            apk.delete()
        }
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

    @Test fun keystoreRecoveryRetriesReadsAndPromotesEvenNewerPrivateChanges() {
        val secure = context.getSharedPreferences("test_secure", Context.MODE_PRIVATE)
        val fallback = context.getSharedPreferences("dazzit_servers_private", Context.MODE_PRIVATE)
        val key = "server"
        val original = ServerSecrets(context) { secure }.put(key, "original")
        var available = false
        val restart = ServerSecrets(context) { secure.takeIf { available } }
        assertEquals("[]", restart.read(key, original))
        available = true
        assertEquals("original", restart.read(key, original))
        val pending = ServerSecrets(context) { null }.put(key, "new")
        assertEquals("new", fallback.getString(key, null))
        assertEquals("new", restart.read(key, pending))
        assertFalse(fallback.contains(key))
        assertEquals("new", secure.getString(key, null))
        val removed = ServerSecrets(context) { null }.put(key, "[]")
        assertEquals("[]", restart.read(key, removed))
        assertFalse(secure.contains(key))
    }

    private fun failedWrites(store: SharedPreferences) = object : SharedPreferences by store {
        override fun edit(): SharedPreferences.Editor {
            val editor = store.edit()
            return object : SharedPreferences.Editor by editor {
                override fun commit(): Boolean {
                    editor.commit() // Like Android, change the in-memory value even on failure.
                    return false
                }
            }
        }
    }

    @Test fun failedSaveOrSignOutKeepsPreviousValue() {
        val secure = context.getSharedPreferences("test_failed", Context.MODE_PRIVATE)
        val marker = ServerSecrets(context) { secure }.put("account", "old")
        val secrets = ServerSecrets(context) { failedWrites(secure) }
        for (value in listOf("new", "[]")) {
            assertThrows(IllegalStateException::class.java) { secrets.put("account", value) }
            assertEquals("old", secrets.read("account", marker))
        }
    }

    @Test fun migrationKeepsOrdinarySettingsAndRetriesOnlyUncommittedCredentials() = runBlocking {
        val legacy = context.preferencesDataStoreFile("dazzit_settings")
        legacy.parentFile?.mkdirs()
        val theme = stringPreferencesKey("library_theme")
        val signIn = stringPreferencesKey("jellyfin_servers_json")
        val old = preferencesOf(theme to "Default", signIn to "private")
        legacy.sink().buffer().use { PreferencesSerializer.writeTo(old, it) }
        val store = context.getSharedPreferences("test_migration", Context.MODE_PRIVATE)
        val first = SettingsRepository.LegacySettings(context, ServerSecrets(context) { failedWrites(store) })
        val sanitized = first.migrate(emptyPreferences())
        first.cleanUp()
        assertTrue(legacy.exists())
        assertFalse(signIn in sanitized)
        assertEquals("Default", sanitized[theme])
        val retry = SettingsRepository.LegacySettings(context, ServerSecrets(context) { store })
        val recovered = retry.migrate(sanitized.toMutablePreferences().apply { this[theme] = "Changed" })
        retry.cleanUp()
        assertFalse(legacy.exists())
        assertEquals("Changed", recovered[theme])
        assertTrue(ServerSecrets.isMarker(requireNotNull(recovered[signIn])))
        assertEquals("private", store.getString(signIn.name, null))
    }

    @Test fun oneTimeoutSurvivesLaterResolverAndCandidateFailures() {
        val failures = MatchFailures()
        val result = runCatching {
            StreamSettings().resolve<String> {
                if (it == Resolver.InnerTube) throw SocketTimeoutException()
                throw IOException("No playable stream")
            }
        }
        failures.record(requireNotNull(result.exceptionOrNull()))
        failures.record(IOException("No playable stream"))
        assertTrue(failures.connectionFailed)
        assertThrows(kotlin.coroutines.cancellation.CancellationException::class.java) {
            failures.record(kotlin.coroutines.cancellation.CancellationException())
        }
    }

    @Test fun playbackErrorsOnlyApplyToTheOriginalPlayingTrack() {
        val failure = PlaybackFailure("a", "No stream", decoder = true)
        val owner = Thread.currentThread()
        assertTrue(failure.appliesTo(owner, "a", true))
        assertFalse(failure.appliesTo(Thread(), "a", true))
        assertFalse(failure.appliesTo(owner, "b", true))
        assertFalse(failure.appliesTo(owner, "a", false))
        assertFalse(isDecoderFailure(IllegalStateException("Playback speed unsupported")))
    }

    @Test fun transientFocusLossRequiresAnotherGrant() {
        val lost = focusAfterChange(true, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertFalse(lost)
        assertFalse(focusAfterChange(lost, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))
        assertTrue(focusAfterChange(lost, AudioManager.AUDIOFOCUS_GAIN))
        assertTrue(focusAfterChange(true, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))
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
