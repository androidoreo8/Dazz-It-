package app.dazzit.player

import app.dazzit.player.stream.*
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.*
import org.junit.Test

class StreamPolicyTest {
    @Test fun defaults() {
        val policy = StreamSettings()
        assertEquals(Resolver.InnerTube, policy.preferred)
        assertTrue(policy.fallback && policy.preferLocal)
        assertFalse(policy.mixed)
        assertEquals(5, policy.limitGb)
    }

    @Test fun fallbackWorksBothWays() {
        for (first in Resolver.entries) {
            val tried = mutableListOf<Resolver>()
            val result = StreamSettings(preferred = first).resolve {
                tried.add(it)
                if (it == first) throw IOException()
                it
            }
            assertNotEquals(first, result)
            assertEquals(listOf(first, result), tried)
        }
    }

    @Test fun disabledOrCancelledStopsAfterOneAttempt() {
        for (fallback in listOf(true, false)) {
            var calls = 0
            val failure = runCatching {
                StreamSettings(fallback = fallback).resolve<String> {
                    calls++
                    if (fallback) throw CancellationException()
                    throw IOException()
                }
            }
            assertTrue(failure.isFailure)
            assertEquals(1, calls)
        }
    }

    @Test fun conservativeMatches() {
        val original = Recording("Blue Moon", "A Singer", "Studio", 180000)
        assertTrue(original.matches(Recording("blue moon!", "A Singer - Topic", "", 181000)))
        assertFalse(original.matches(original.copy(title = "Blue Moon (Live)")))
        assertFalse(original.matches(original.copy(album = "2021 Remastered")))
        assertFalse(original.matches(original.copy(artist = "Cover")))
        assertFalse(original.matches(original.copy(ms = 0)))
        assertFalse(original.matches(original.copy(ms = 183000)))
    }
}
