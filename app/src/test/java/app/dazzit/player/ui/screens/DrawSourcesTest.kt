package app.dazzit.player.ui.screens

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.stream.DiscoveryFilter
import app.dazzit.player.stream.SongCache
import app.dazzit.player.stream.StreamAttempt
import app.dazzit.player.stream.drawRecommendations
import app.dazzit.player.stream.parseStation
import app.dazzit.player.ui.LibraryTrack
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DrawSourcesTest {
    private val local = LibraryTrack("one", "Local song", "Artist", "", LocalCodec.FLAC,
        AudioFormat(44100, 16, 2), 180_000, 900)
    private fun online(video: String) = local.copy(id = "yt:$video", title = video, videoId = video)
    private val song = online("abcdefghijk")

    @Test fun localModeAndNetworkFailureKeepThePhonePool() {
        val phone = listOf(local)
        for (source in DrawCatalog.entries) {
            val localMode = drawPool(source, phone, listOf(song), true)
            assertEquals(phone, localMode.tracks)
            assertNull(localMode.notice)
        }
        for (source in listOf(DrawCatalog.Online, DrawCatalog.Mixed)) {
            val failed = drawPool(source, phone, null, false)
            assertEquals(phone, failed.tracks)
            assertNotNull(failed.notice)
        }
        assertEquals(listOf(song), drawPool(DrawCatalog.Online, phone, listOf(song), false).tracks)
        val duplicate = online("lmnopqrstuv").copy(title = local.title)
        assertEquals(listOf(local, song), drawPool(DrawCatalog.Mixed, phone, listOf(duplicate, song, song), false).tracks)
    }

    @Test fun drawSkipsHiddenDislikedAndPaidRowsWithoutMistakingAnActionForAState() {
        fun row(video: String, field: String, value: Any) = JSONObject().put("playlistPanelVideoRenderer",
            JSONObject().put("videoId", video).put(field, value).put("title",
                JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Title")))))
        val data = JSONObject().put("rows", JSONArray()
            .put(row("abcdefghijk", "likeStatus", "DISLIKE"))
            .put(row("bbbbbbbbbbb", "isHidden", true))
            .put(row("ccccccccccc", "isPremiumOnly", true))
            .put(row("ddddddddddd", "isPlayable", false))
            .put(row("eeeeeeeeeee", "action", "DISLIKE")))
        assertEquals(listOf("eeeeeeeeeee"), parseStation(data, forDraw = true).map { it.videoId })
    }

    @Test fun cachedRowsAreFilteredAgainBeforeDrawing() {
        DiscoveryFilter.load(RuntimeEnvironment.getApplication())
        val before = DiscoveryFilter.enabled
        try {
            DiscoveryFilter.enabled = true
            val rows = listOf(song, song, online("bbbbbbbbbbb"), online("ccccccccccc"),
                online("ddddddddddd"), online("eeeeeeeeeee"), online("fffffffffff").copy(title = "AI cover"),
                online("ggggggggggg").copy(streamUnavailable = true), local, online("wrong"))
            val allowed = onlineDrawChoices(rows, rows[2], setOf(rows[3].id), setOf("ddddddddddd"),
                mapOf(rows[5].id to 1f), null, null)
            assertEquals(listOf(song), allowed)
            assertEquals(emptyList<LibraryTrack>(), onlineDrawChoices(allowed, null, emptySet(), emptySet(),
                emptyMap(), null, emptySet()))
            assertEquals(allowed, onlineDrawChoices(allowed, null, emptySet(), emptySet(),
                emptyMap(), setOf(song.drawKey()), setOf(song.id)))
        } finally {
            DiscoveryFilter.enabled = before
        }
    }

    @Test fun retryableFailureDoesNotOpenAnotherRequest() {
        var requests = 0
        val cache = SongCache(RuntimeEnvironment.getApplication(), openConnection = {
            requests++
            throw IOException("HTTP 500")
        }, onCacheUpdated = {})
        val attempt = StreamAttempt(null, cache)
        assertThrows(IOException::class.java) { drawRecommendations(song, attempt) { false } }
        assertEquals(0, requests)
        assertThrows(IOException::class.java) { drawRecommendations(song, attempt) { true } }
        assertEquals(1, requests)
    }

    @Test fun discoveryTintsReflectListeningAndAffinity() {
        assertEquals(DrawTint.Gold, discoveryTier(song, 0, true, emptySet()).tint)
        assertEquals(DrawTint.Violet, discoveryTier(song, 0, false, setOf("artist")).tint)
        assertEquals(DrawTint.Blue, discoveryTier(song, 1, false, emptySet()).tint)
        assertEquals(DrawTint.Accent, discoveryTier(song, 20, true, emptySet()).tint)
    }
}
