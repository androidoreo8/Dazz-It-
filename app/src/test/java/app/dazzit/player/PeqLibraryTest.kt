package app.dazzit.player

import android.content.Context
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.ui.PeqLibrary
import app.dazzit.player.ui.PeqOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PeqLibraryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val dac = PeqOutput("usb:one", "DAC")
    private val headphones = PeqOutput("bt:a", "Headphones")
    private var output: PeqOutput? = dac
    private val applied = mutableListOf<PeqPreset>()
    private val preset = PeqPreset(
        "Studio", -4.175f,
        listOf(PeqBand(false, FilterKind.LOW_SHELF, 77.15f, 4.123f, 0.7071f)),
    )

    private fun library() = PeqLibrary(context, { output }) { applied.add(it) }.also { it.start() }

    @Test fun renameAndDeleteUpdateEveryBindingAtomically() {
        val store = library()
        assertTrue(store.save(preset))
        assertTrue(store.assign(preset.name))
        output = headphones
        assertTrue(store.refresh())
        assertNull(store.assigned.value)
        assertTrue(store.assign(preset.name))
        assertTrue(store.rename(preset.name, " Reference "))
        val reopened = library()
        assertEquals("Reference", reopened.assigned.value)
        assertTrue(reopened.activateAssigned())
        assertEquals(preset.copy(name = "Reference"), applied.last())
        output = dac
        assertTrue(reopened.activateAssigned())
        assertTrue(reopened.delete("Reference"))
        assertNull(reopened.assigned.value)
        output = headphones
        assertFalse(library().activateAssigned())
        assertTrue(library().profiles.value.isEmpty())
    }

    @Test fun duplicateNamesAndInvalidEditsPreserveSavedProfiles() {
        val store = library()
        store.save(preset)
        repeat(2) { assertTrue(store.duplicate("Studio")) }
        assertFalse(store.rename("Studio", "Studio copy"))
        assertFalse(store.rename("Studio", "  "))
        assertFalse(store.assign("Missing"))
        assertEquals(listOf("Studio", "Studio copy", "Studio copy 2"), library().profiles.value.map { it.name })
        assertTrue(applied.isEmpty())
    }

    @Test fun changeOfSameTypeDoesNotLeakAssignmentOrActivateOnRefresh() {
        val store = library()
        store.save(preset)
        store.assign("Studio")
        output = PeqOutput("usb:two", "DAC")
        assertFalse(store.assign("Studio"))
        assertFalse(store.activateAssigned())
        assertNull(store.assigned.value)
        assertFalse(store.refresh())
        output = dac
        assertTrue(store.refresh())
        assertEquals(1, applied.size)
        assertTrue(store.assign(null))
        assertFalse(library().activateAssigned())
        output = null
        assertTrue(store.refresh())
        assertNull(store.device.value)
        assertFalse(store.assign("Studio"))
    }
}
