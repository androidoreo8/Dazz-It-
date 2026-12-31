package app.dazzit.player.share

import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.ui.PeqLibrary
import app.dazzit.player.ui.PeqOutput
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EqShareLibraryTest {
    @Test fun previewAndSaveDoNotReplaceBindOrActivate() {
        val context = RuntimeEnvironment.getApplication()
        var activations = 0
        fun library() = PeqLibrary(context, { PeqOutput("usb:test", "DAC") }) { activations++ }.also { it.start() }
        val store = library()
        val existing = PeqEngine.flatDefault().copy(name = "Shared EQ")
        assertTrue(store.save(existing))
        assertTrue(store.assign(existing.name))
        store.updateCurrent(true, existing)
        val wire = requireNotNull(EqShare.encode(existing.copy(preampDb = -6f)))
        val preview = requireNotNull(EqShare.parse(wire))
        assertEquals(listOf(existing), store.profiles.value)
        assertEquals("Shared EQ 2", store.saveSharedCopy(preview))
        assertEquals("Shared EQ 3", store.saveSharedCopy(preview))
        val reopened = library()
        assertEquals(existing.name, reopened.assigned.value)
        assertEquals(true to existing, reopened.current())
        assertEquals(listOf(existing, preview.copy(name = "Shared EQ 2"), preview.copy(name = "Shared EQ 3")),
            reopened.profiles.value)
        assertEquals(1, activations)
    }
}
