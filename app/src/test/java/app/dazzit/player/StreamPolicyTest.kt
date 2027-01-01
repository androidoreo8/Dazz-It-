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
        for (first in Resolver.CHOICES) {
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

    @Test fun directGoesFirstThenTheAddOnAndYouTubesAnswerIsFinal() {
        val first = listOf(Resolver.Direct, Resolver.AddOn)
        fun run(reply: (Resolver) -> Exception?): Pair<List<Resolver>, Result<Resolver>> {
            val tried = mutableListOf<Resolver>()
            return tried to runCatching {
                StreamSettings().resolve(first) { tried += it; reply(it)?.let { e -> throw e }; it }
            }
        }
        assertEquals(listOf(Resolver.Direct), run { null }.first)
        val refusal = PlayerRefusal("YouTube player: ERROR")
        val saved = run { if (it == Resolver.Direct) refusal else null }
        assertEquals(Resolver.AddOn, saved.second.getOrNull())
        val refused = run { if (it == Resolver.Direct) refusal else AddOnFailure("none") }
        assertEquals(first, refused.first)
        assertSame(refusal, refused.second.exceptionOrNull())
        for (stop in listOf(java.net.SocketException(), YouTubeAccessDenied(429, false)))
            assertEquals(listOf(Resolver.Direct), run { stop }.first)
        assertEquals(first + Resolver.InnerTube, run { if (it in first) IOException("format") else null }.first)
    }

    @Test fun onlyTheAddOnsOwnAddressMayBePlain() {
        val id = "aqz-KE-bpKQ"
        assertTrue(YoutubeAddOn.owns("http://127.0.0.1:4000/123e4567-e89b-12d3-a456-426614174000/$id"))
        assertFalse(YoutubeAddOn.owns("http://127.0.0.1.evil.com:4000/123e4567-e89b-12d3-a456-426614174000/$id"))
        assertFalse(YoutubeAddOn.owns("http://192.168.1.2:4000/123e4567-e89b-12d3-a456-426614174000/$id"))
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
