package app.dazzit.player.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InnerTubeLoginUrlGuardTest {
    @Test
    fun allowsHttpsAndAboutBlankOnly() {
        assertTrue(isAllowedLoginNavigationUrl("https://accounts.google.com/ServiceLogin"))
        assertTrue(isAllowedLoginNavigationUrl("https://accounts.google.co.jp/signin"))
        assertTrue(isAllowedLoginNavigationUrl("https://music.youtube.com/"))
        assertTrue(isAllowedLoginNavigationUrl("about:blank"))
        assertTrue(isAllowedLoginNavigationUrl("ABOUT:BLANK"))

        assertFalse(isAllowedLoginNavigationUrl(null))
        assertFalse(isAllowedLoginNavigationUrl(""))
        assertFalse(isAllowedLoginNavigationUrl("http://music.youtube.com/"))
        assertFalse(isAllowedLoginNavigationUrl("file:///data/local/tmp/x.html"))
        assertFalse(isAllowedLoginNavigationUrl("content://com.example/secret"))
        assertFalse(isAllowedLoginNavigationUrl("javascript:alert(1)"))
        assertFalse(isAllowedLoginNavigationUrl("data:text/html,<script>1</script>"))
        assertFalse(isAllowedLoginNavigationUrl("intent://scan/#Intent;end"))
        assertFalse(isAllowedLoginNavigationUrl("https:///no-host"))
    }

    @Test
    fun youtubeDestinationRequiresHttps() {
        assertTrue(isYoutubeDestination("https://youtube.com/"))
        assertTrue(isYoutubeDestination("https://music.youtube.com/watch?v=1"))
        assertFalse(isYoutubeDestination("http://music.youtube.com/"))
        assertFalse(isYoutubeDestination("http://youtube.com/"))
        assertFalse(isYoutubeDestination("https://notyoutube.com/"))
        assertFalse(isYoutubeDestination("file://music.youtube.com/"))
        assertFalse(isYoutubeDestination(null))
    }
}
