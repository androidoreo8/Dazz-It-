package app.dazzit.player

import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.FlowDiscFinish
import app.dazzit.player.data.FlowVariant
import app.dazzit.player.data.VinylPlayerConfig
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.ui.components.flowFlingTarget
import app.dazzit.player.ui.components.flowSlotOffset
import app.dazzit.player.ui.components.flowSlotScale
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowVariantTest {
    // Mirrors the settings repository's stored-config format.
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun clearPressingsPersistIndependentlyAndOlderSettingsMatchArt() {
        assertTrue(json.decodeFromString<CoverFlowConfig>("{}").translucentMatchesArtwork)
        assertTrue(json.decodeFromString<VinylPlayerConfig>("{}").translucentMatchesArtwork)
        val flow = CoverFlowConfig(translucentMatchesArtwork = false)
        val player = VinylPlayerConfig(translucentMatchesArtwork = false)
        assertEquals(false, json.decodeFromString<CoverFlowConfig>(json.encodeToString(flow)).clamped().translucentMatchesArtwork)
        assertEquals(false, json.decodeFromString<VinylPlayerConfig>(json.encodeToString(player)).clamped().translucentMatchesArtwork)
    }

    @Test
    fun newInstallsDefaultToCoversWithSolidDiscs() {
        assertEquals(FlowVariant.COVERS, CoverFlowConfig().variant)
        assertEquals(FlowDiscFinish.OPAQUE, CoverFlowConfig().discFinish)
    }

    @Test
    fun settingsSavedBeforeDiscsKeepTheirValuesAndShowCovers() {
        val old = """{"coverSizeDp":200.0,"sideTiltDeg":40.0,"showReflection":false}"""
        val loaded = json.decodeFromString<CoverFlowConfig>(old)
        assertEquals(FlowVariant.COVERS, loaded.variant)
        assertEquals(FlowDiscFinish.OPAQUE, loaded.discFinish)
        assertEquals(200f, loaded.coverSizeDp, 0.001f)
        assertEquals(40f, loaded.sideTiltDeg, 0.001f)
        assertEquals(false, loaded.showReflection)
    }

    @Test
    fun discChoiceSurvivesSaveAndLoadAndClamping() {
        val chosen = CoverFlowConfig(variant = FlowVariant.DISCS, discFinish = FlowDiscFinish.TRANSLUCENT)
        val loaded = json.decodeFromString<CoverFlowConfig>(json.encodeToString(chosen)).clamped()
        assertEquals(FlowVariant.DISCS, loaded.variant)
        assertEquals(FlowDiscFinish.TRANSLUCENT, loaded.discFinish)
    }

    @Test
    fun themeIsShownAsFlowButKeepsItsStoredName() {
        assertEquals(LibraryTheme.COVER_FLOW, LibraryTheme.fromStoredName("COVER_FLOW"))
        assertEquals("Flow", LibraryTheme.COVER_FLOW.title)
    }

    @Test
    fun swipeSettlesInsideTheLibrary() {
        fun target(mode: LibraryScrollMode, velocity: Float, from: Float = 5f, last: Int = 20) =
            flowFlingTarget(mode, from, velocity, dragPx = 0f, stepPx = 100f, active = 5, last = last)

        assertEquals(6, target(LibraryScrollMode.ONE_STEP, -900f))
        assertEquals(4, target(LibraryScrollMode.ONE_STEP, 900f))
        assertEquals(5, target(LibraryScrollMode.ONE_STEP, 0f))
        assertEquals(7, target(LibraryScrollMode.FIXED, -5000f, from = 6.6f))
        assertTrue(target(LibraryScrollMode.EXPONENTIAL, -2000f) > 5)
        assertEquals(0, target(LibraryScrollMode.EXPONENTIAL, 100_000f))
        assertEquals(20, target(LibraryScrollMode.LINEAR, -100_000f))
        assertEquals(0, target(LibraryScrollMode.LINEAR, -100_000f, last = 0))
    }

    @Test
    fun discsSpreadSymmetricallyAndShrinkAwayFromTheCentre() {
        assertEquals(0f, flowSlotOffset(0f, 200f, 90f), 0.001f)
        assertEquals(200f, flowSlotOffset(1f, 200f, 90f), 0.001f)
        assertEquals(-290f, flowSlotOffset(-2f, 200f, 90f), 0.001f)
        assertEquals(1f, flowSlotScale(0f), 0.001f)
        assertTrue(flowSlotScale(1f) < 1f)
        assertTrue(flowSlotScale(3f) < flowSlotScale(1f))
    }
}
