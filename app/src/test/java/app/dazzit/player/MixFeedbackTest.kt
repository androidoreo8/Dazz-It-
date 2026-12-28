package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AutomixStatus
import app.dazzit.player.core.CamelotKey
import app.dazzit.player.core.MixCueCache
import app.dazzit.player.core.TrackMixProfile
import app.dazzit.player.ui.components.mixNotice
import app.dazzit.player.ui.screens.cuePosition
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MixFeedbackTest {
    @Test fun cueCacheTracksLocalRevisions() {
        val context = RuntimeEnvironment.getApplication()
        val file = File.createTempFile("cue", ".test", context.cacheDir)
        val uri = Uri.fromFile(file)
        val profile = TrackMixProfile(128f, CamelotKey(11, 'B'), -13f, 240L, 510L, 171000L)
        MixCueCache.save(context, uri, 120000, profile)
        assertEquals(profile, MixCueCache.load(context, uri, 120000))
        assertNull(MixCueCache.load(context, uri, 60000))
        assertTrue(file.setLastModified(file.lastModified() + 60000))
        assertNull(MixCueCache.load(context, uri, 120000))
        file.delete()
    }

    @Test fun noticesFollowEngineReadiness() {
        val idle = AutomixStatus(enabled = true)
        assertNull(idle.mixNotice())
        assertNull(idle.copy(ready = true).mixNotice())
        assertEquals("Analyzing Mix...", idle.copy(nextAnalyzing = true).mixNotice())
        assertEquals("Buffering Mix...", idle.copy(buffering = true).mixNotice())
        assertEquals("Mix Ready ? -0:09", idle.copy(ready = true, startsInSec = 9).mixNotice())
        assertEquals("AutoMixing", idle.copy(inMix = true, ready = true).mixNotice())
        assertNull(idle.copy(inMix = true, handedOver = true).mixNotice())
    }

    @Test fun cueMatchesTheWaveViewport() {
        assertNull(cuePosition(null, 100, 0f, false))
        assertNull(cuePosition(95, 100, 0f, true))
        assertEquals(0.95f, cuePosition(95, 100, 0f, false)!!, 0.001f)
        assertEquals(0.5f, cuePosition(95, 100, 0.95f, true)!!, 0.001f)
    }
}
