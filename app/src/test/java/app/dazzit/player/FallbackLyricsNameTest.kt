package app.dazzit.player

import app.dazzit.player.hardware.AudioTagWriter
import org.junit.Assert.*
import org.junit.Test

class FallbackLyricsNameTest {
    @Test fun sameNameAndTruncatedNamesStaySeparateAndStable() {
        for (name in listOf("01", "a:b", "long".repeat(40))) {
            val first = AudioTagWriter.fallbackLyricsName(name, "albumA/01.flac")
            assertEquals(first, AudioTagWriter.fallbackLyricsName(name, "albumA/01.flac"))
            assertNotEquals(first, AudioTagWriter.fallbackLyricsName(name, "albumB/01.flac"))
            assertNotEquals("$name.lrc", first)
            assertTrue(first.endsWith(".lrc"))
        }
    }
}
