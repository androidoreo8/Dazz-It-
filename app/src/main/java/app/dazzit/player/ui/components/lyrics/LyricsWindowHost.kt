package app.dazzit.player.ui.components.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.dazzit.player.data.LyricsWindowStyle

/**
 * Clean dispatcher routing each [LyricsWindowStyle] to its own dedicated,
 * visually distinct renderer (zero shared copy-pasted LazyColumn).
 */
@Composable
fun LyricsWindowHost(
    style: LyricsWindowStyle,
    state: LyricsRenderState,
    modifier: Modifier = Modifier,
) {
    when (style) {
        LyricsWindowStyle.KARAOKE_STAGE -> KaraokeStageLyricsView(state, modifier)
        LyricsWindowStyle.SPOTIFY -> SpotifyEditorialLyricsView(state, modifier)
        LyricsWindowStyle.YOUTUBE_MUSIC -> YoutubeCleanLyricsView(state, modifier)
        LyricsWindowStyle.CINEMA,
        LyricsWindowStyle.MINIMAL_SINGLE_LINE,
        -> CinemaFocusLyricsView(state, modifier)
        LyricsWindowStyle.DUET, LyricsWindowStyle.PAPER,
        LyricsWindowStyle.CLASSIC_LEFT, LyricsWindowStyle.CLASSIC_CENTERED,
        LyricsWindowStyle.NOCTURNE,
        LyricsWindowStyle.APPLE_MUSIC,
        LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE,
        -> DefaultAppleLyricsView(state, modifier)
    }
}
