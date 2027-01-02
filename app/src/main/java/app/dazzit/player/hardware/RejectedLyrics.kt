package app.dazzit.player.hardware

import android.content.Context
import app.dazzit.player.data.PerTrackLyricOffsetStore
import app.dazzit.player.ui.LibraryTrack

/** Compare the supplied text and timestamps, even if another provider or a saved copy supplies them. */
internal data class RejectedLyrics(private val keys: Set<String> = emptySet()) {
    val isEmpty: Boolean get() = keys.isEmpty()
    fun accepts(lyrics: TrackLyrics): Boolean = keys.isEmpty() || key(lyrics) !in keys

    companion object {
        private fun key(lyrics: TrackLyrics) =
            MetadataAndArtResolver.sha256Hex(LyricsResolver.formatTrackLyricsAsLrc(lyrics))

        private fun song(track: LibraryTrack) = PerTrackLyricOffsetStore.trackKey(track.id, track.uri?.toString())

        private fun prefs(context: Context) = context.getSharedPreferences("rejected_lyrics", Context.MODE_PRIVATE)

        fun load(context: Context, track: LibraryTrack) =
            RejectedLyrics(prefs(context).getStringSet(song(track), null).orEmpty())

        @Synchronized
        fun set(context: Context, track: LibraryTrack, lyrics: TrackLyrics, rejected: Boolean) {
            val current = load(context, track).keys
            val next = if (rejected) current + key(lyrics) else current - key(lyrics)
            prefs(context).edit().putStringSet(song(track), next.ifEmpty { null }).apply()
        }
    }
}
