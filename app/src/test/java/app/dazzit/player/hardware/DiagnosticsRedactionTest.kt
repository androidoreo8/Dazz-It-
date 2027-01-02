package app.dazzit.player.hardware

import app.dazzit.player.integrations.DiscordSocialRpcBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticsRedactionTest {
    @Test
    fun redactCrashTextRemovesSensitiveDataAndKeepsClassAndFrames() {
        val raw = """
            IllegalStateException: Failed https://user:pass@example.com/a?token=secret for alice@example.com
            path /storage/emulated/0/Music/track.flac and C:\Users\alice\song.mp3
            Authorization: Bearer supersecretvalue12345
            jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.sig_part_987654
            token=abcd1234efgh5678ijkl9012mnop
                at app.dazzit.player.MainActivity.onCreate(MainActivity.kt:526)
                at app.dazzit.player.Foo.bar-impl(Foo.kt:12)
            Caused by: java.io.IOException: read failed at /data/user/0/app.dazzit.player/files/secret.bin
                ... 4 more
        """.trimIndent()

        val redacted = PlaybackDiagnosticsLog.redactCrashText(raw)
        assertTrue(redacted.contains("IllegalStateException:"))
        assertTrue(redacted.contains("Caused by: java.io.IOException:"))
        assertTrue(redacted.contains("at app.dazzit.player.MainActivity.onCreate(MainActivity.kt:526)"))
        assertTrue(redacted.contains("at app.dazzit.player.Foo.bar-impl(Foo.kt:12)"))
        assertTrue(redacted.contains("... 4 more"))

        assertFalse(redacted.contains("example.com"))
        assertFalse(redacted.contains("alice@example.com"))
        assertFalse(redacted.contains("/storage/emulated/0/Music/track.flac"))
        assertFalse(redacted.contains("C:\\Users\\alice\\song.mp3"))
        assertFalse(redacted.contains("supersecretvalue12345"))
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(redacted.contains("abcd1234efgh5678ijkl9012mnop"))
        assertFalse(redacted.contains("/data/user/0/app.dazzit.player/files/secret.bin"))
    }

    @Test
    fun discordRpcEventTypeAllowsOnlyShortEventCodes() {
        assertEquals("READY", DiscordSocialRpcBridge.rpcEventType("""{"cmd":"DISPATCH","evt":"READY","data":{"user":"secret"}}"""))
        assertEquals("SET_ACTIVITY", DiscordSocialRpcBridge.rpcEventType("""{"cmd":"SET_ACTIVITY","args":{"token":"secret"}}"""))
        assertEquals("unknown", DiscordSocialRpcBridge.rpcEventType("""{"evt":"secret message with spaces"}"""))
        assertEquals("unknown", DiscordSocialRpcBridge.rpcEventType("not json"))
        assertEquals("unknown", DiscordSocialRpcBridge.rpcEventType(null))
    }
}
