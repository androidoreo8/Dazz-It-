package app.dazzit.player.stream

import app.dazzit.player.ui.LibraryTrack
import java.io.IOException
import org.json.JSONObject

/** Inspect the current state, never the action offered by a menu button. */
internal fun JSONObject.allowedForDraw(): Boolean = objects(this).none { item ->
    item.optString("likeStatus") == "DISLIKE" || item.optBoolean("isHidden") ||
        item.optBoolean("isDisliked") || !item.optBoolean("isPlayable", true) ||
        item.optBoolean("isPremiumOnly") || item.optBoolean("isPaid") ||
        item.optString("musicVideoType").endsWith("PODCAST_EPISODE") ||
        item.optString("musicItemRendererDisplayPolicy").endsWith("GREY_OUT")
}

/** A song station, artist radio or the account's Home shelf on cold start.
 * No second search, page, player probe or authentication retry during a pull. */
internal fun drawRecommendations(
    seed: LibraryTrack?, attempt: StreamAttempt, allowed: () -> Boolean,
): List<LibraryTrack> {
    var sent = false
    val once: StreamConnection = { url ->
        if (sent || !allowed()) throw IOException("Draw unavailable")
        sent = true
        attempt(url).apply { instanceFollowRedirects = false }
    }
    val video = seed?.videoId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
    if (video != null) return stationTracks(video, attempt.session, once, forDraw = true)
    val artist = seed?.artist?.trim().orEmpty()
    val response = if (artist.isBlank() || artist.any { it in "/\\?=" }) {
        request("browse", JSONObject().put("browseId", "FEmusic_home"), attempt.session, once)
    } else {
        request("search", JSONObject().put("query", "$artist mix"), attempt.session, once)
    }
    return parseTrackNodes(response, forDraw = true)
}
