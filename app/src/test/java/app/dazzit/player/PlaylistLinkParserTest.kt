package app.dazzit.player

import app.dazzit.player.core.ParsedPlaylistLink
import app.dazzit.player.core.PlaylistLinkParser
import app.dazzit.player.core.PlaylistProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistLinkParserTest {
    @Test
    fun parsesSpotifyPlaylistUrls() {
        val expected = ParsedPlaylistLink(
            provider = PlaylistProvider.SPOTIFY,
            playlistId = "37i9dQZF1DXcBWIGoYBM5M",
            normalizedUrl = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
        )
        assertEquals(
            expected,
            PlaylistLinkParser.parse("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"),
        )
        assertEquals(
            expected,
            PlaylistLinkParser.parse("  http://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M/?si=abc123&utm_source=copy-link#top  "),
        )
        assertEquals(
            expected,
            PlaylistLinkParser.parse("https://open.spotify.com/intl-en/playlist/37i9dQZF1DXcBWIGoYBM5M?si=xyz"),
        )
        assertEquals(
            expected,
            PlaylistLinkParser.parse("https://open.spotify.com/intl-pt-br/playlist/37i9dQZF1DXcBWIGoYBM5M"),
        )
        assertEquals(
            expected,
            PlaylistLinkParser.parse("https://open.spotify.com/embed/playlist/37i9dQZF1DXcBWIGoYBM5M"),
        )
        assertEquals(
            expected,
            PlaylistLinkParser.parse("https://open.spotify.com/user/spotify/playlist/37i9dQZF1DXcBWIGoYBM5M"),
        )
        assertEquals(
            expected,
            PlaylistLinkParser.parse("HTTPS://PLAY.SPOTIFY.COM/playlist/37i9dQZF1DXcBWIGoYBM5M"),
        )
    }

    @Test
    fun parsesAppleMusicPlaylistUrls() {
        assertEquals(
            ParsedPlaylistLink(
                provider = PlaylistProvider.APPLE_MUSIC,
                playlistId = "pl.f4d106fed2bd41149aaacabb233eb5eb",
                normalizedUrl = "https://music.apple.com/us/playlist/pl.f4d106fed2bd41149aaacabb233eb5eb",
            ),
            PlaylistLinkParser.parse(
                "https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb?l=en-US",
            ),
        )
        assertEquals(
            ParsedPlaylistLink(
                provider = PlaylistProvider.APPLE_MUSIC,
                playlistId = "pl.u-8aAVZ6qcvy1234",
                normalizedUrl = "https://music.apple.com/jp/playlist/pl.u-8aAVZ6qcvy1234",
            ),
            PlaylistLinkParser.parse(
                "https://music.apple.com/JP/playlist/%E3%83%88%E3%83%83%E3%83%97100/pl.u-8aAVZ6qcvy1234/",
            ),
        )
        assertEquals(
            ParsedPlaylistLink(
                provider = PlaylistProvider.APPLE_MUSIC,
                playlistId = "pl.f4d106fed2bd41149aaacabb233eb5eb",
                normalizedUrl = "https://music.apple.com/gb/playlist/pl.f4d106fed2bd41149aaacabb233eb5eb",
            ),
            PlaylistLinkParser.parse(
                "https://embed.music.apple.com/gb/playlist/pl.f4d106fed2bd41149aaacabb233eb5eb",
            ),
        )
        assertEquals(
            ParsedPlaylistLink(
                provider = PlaylistProvider.APPLE_MUSIC,
                playlistId = "pl.rp-1234abcd",
                normalizedUrl = "https://music.apple.com/playlist/pl.rp-1234abcd",
            ),
            PlaylistLinkParser.parse("https://music.apple.com/playlist/pl.rp-1234abcd"),
        )
        assertEquals(
            ParsedPlaylistLink(
                provider = PlaylistProvider.APPLE_MUSIC,
                playlistId = "pl.rp-1234abcd",
                normalizedUrl = "https://music.apple.com/playlist/pl.rp-1234abcd",
            ),
            PlaylistLinkParser.parse("https://music.apple.com/playlist/my-mix/pl.rp-1234abcd"),
        )
    }

    @Test
    fun parsesQobuzPlaylistUrls() {
        val expected = ParsedPlaylistLink(
            provider = PlaylistProvider.QOBUZ,
            playlistId = "2530541",
            normalizedUrl = "https://open.qobuz.com/playlist/2530541",
        )
        assertEquals(expected, PlaylistLinkParser.parse("https://open.qobuz.com/playlist/2530541"))
        assertEquals(expected, PlaylistLinkParser.parse("https://play.qobuz.com/playlist/2530541/"))
        assertEquals(expected, PlaylistLinkParser.parse("https://www.qobuz.com/us-en/playlist/hi-res-jazz/2530541"))
        assertEquals(expected, PlaylistLinkParser.parse("https://qobuz.com/fr/playlist/2530541?utm=share"))
    }

    @Test
    fun parsesDeezerPlaylistUrls() {
        val expected = ParsedPlaylistLink(
            provider = PlaylistProvider.DEEZER,
            playlistId = "908622995",
            normalizedUrl = "https://www.deezer.com/playlist/908622995",
        )
        assertEquals(expected, PlaylistLinkParser.parse("https://deezer.com/us/playlist/908622995"))
        assertEquals(expected, PlaylistLinkParser.parse("https://www.deezer.com/fr/playlist/908622995/"))
        assertEquals(expected, PlaylistLinkParser.parse("https://www.deezer.com/fr-fr/playlist/908622995?utm_source=app"))
        assertEquals(expected, PlaylistLinkParser.parse("https://www.deezer.com/playlist/908622995"))
    }

    @Test
    fun parsesYouTubeMusicPlaylistUrls() {
        assertEquals(
            ParsedPlaylistLink(
                provider = PlaylistProvider.YOUTUBE_MUSIC,
                playlistId = "PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i",
                normalizedUrl = "https://music.youtube.com/playlist?list=PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i",
            ),
            PlaylistLinkParser.parse(
                "https://music.youtube.com/playlist?list=PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i&si=share123",
            ),
        )
        assertEquals(
            ParsedPlaylistLink(
                provider = PlaylistProvider.YOUTUBE_MUSIC,
                playlistId = "LM",
                normalizedUrl = "https://music.youtube.com/playlist?list=LM",
            ),
            PlaylistLinkParser.parse("http://music.youtube.com/playlist/?list=LM"),
        )
        assertEquals(
            ParsedPlaylistLink(
                provider = PlaylistProvider.YOUTUBE_MUSIC,
                playlistId = "OLAK5uy_n01234-abc",
                normalizedUrl = "https://music.youtube.com/playlist?list=OLAK5uy_n01234-abc",
            ),
            PlaylistLinkParser.parse("https://music.youtube.com/playlist?feature=share&list=OLAK5uy_n01234-abc"),
        )
        assertEquals(
            ParsedPlaylistLink(
                provider = PlaylistProvider.YOUTUBE_MUSIC,
                playlistId = "PLsame",
                normalizedUrl = "https://music.youtube.com/playlist?list=PLsame",
            ),
            PlaylistLinkParser.parse("https://music.youtube.com/playlist?list=PLsame&list=PLsame"),
        )
    }

    @Test
    fun rejectsMalformedNonHttpAndUnsupportedUrls() {
        val rejected = listOf(
            null,
            "",
            "   \t\n  ",
            "not a url",
            "open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            "spotify:playlist:37i9dQZF1DXcBWIGoYBM5M",
            "ftp://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            "javascript:alert(1)",
            "file:///playlist/37i9dQZF1DXcBWIGoYBM5M",
            "https://open.spotify.com@evil.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            "https://open.spotify.com:99999/playlist/37i9dQZF1DXcBWIGoYBM5M",
            "https://open.spotify.com/playlist/abc def",
            "https://open.spotify.com/album/37i9dQZF1DXcBWIGoYBM5M",
            "https://open.spotify.com/playlist/",
            "https://open.spotify.com/playlist//37i9dQZF1DXcBWIGoYBM5M",
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M/tracks",
            "https://open.spotify.com/playlist/bad-id!",
            "https://music.apple.com/us/album/foo/123456",
            "https://music.apple.com/us/playlist/",
            "https://music.apple.com/us/playlist/just-a-slug",
            "https://music.apple.com/us/playlist/pl.",
            "https://music.apple.com/us/playlist/slug/pl.123/extra",
            "https://open.qobuz.com/album/12345",
            "https://open.qobuz.com/playlist/not-numeric",
            "https://open.qobuz.com/playlist/",
            "https://www.deezer.com/track/908622995",
            "https://www.deezer.com/us/playlist/abc",
            "https://deezer.page.link/xyz123",
            "https://music.youtube.com/playlist",
            "https://music.youtube.com/playlist?list=",
            "https://music.youtube.com/playlist?list=x",
            "https://music.youtube.com/playlist?list=PLone&list=PLtwo",
            "https://music.youtube.com/playlist?list=%E0%A4%A",
            "https://music.youtube.com/playlist/extra?list=PL12345",
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=PL12345",
            "https://www.youtube.com/playlist?list=PL12345",
            "https://tidal.com/browse/playlist/12345678",
            "https://example.com/playlist/12345",
            "https://open.spotify.com/playlist/../playlist/37i9dQZF1DXcBWIGoYBM5M",
            "https://open.spotify.com/playlist/abc%2Fdef",
        )
        for (raw in rejected) {
            assertNull("Expected null for: $raw", PlaylistLinkParser.parse(raw))
        }
    }
}
