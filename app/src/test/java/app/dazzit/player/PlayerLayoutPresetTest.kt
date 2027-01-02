package app.dazzit.player

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.DeckLayoutMode
import app.dazzit.player.core.FreeformLayoutPrefs
import app.dazzit.player.core.FreeformLayoutStoreState
import app.dazzit.player.core.FreeformModuleId
import app.dazzit.player.core.defaultFreeformModules
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerLayoutPresetTest {
    @Test fun applyingSavedPresetAfterReloadRestoresTheWholeLayout() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = FreeformLayoutPrefs
        for (mode in DeckLayoutMode.entries) {
            val style = mode.name
            val modules = defaultFreeformModules().toMutableMap()
            modules[FreeformModuleId.DOCK] = modules.getValue(FreeformModuleId.DOCK).copy(hidden = true)
            modules[FreeformModuleId.TITLE] = modules.getValue(FreeformModuleId.TITLE).copy(collapsed = true)
            modules[FreeformModuleId.STAGE] = modules.getValue(FreeformModuleId.STAGE).copy(
                offsetX = 12f, offsetY = -22f, scale = 0.83f, zOrder = 9)
            val saved = FreeformLayoutStoreState(layoutMode = mode, modules = modules,
                moduleOrder = FreeformModuleId.entries.reversed())
            prefs.restoreState(app, style, saved)
            prefs.saveCustomPreset(app, style, "Mine")
            val preset = prefs.parseAllStyles(prefs.encodeStyles(prefs.states.value)).getValue(style)
                .presets.single { it.name == "Mine" }
            prefs.resetToDefault(app, style)
            prefs.setLayoutMode(app, style, DeckLayoutMode.entries.first { it != mode })
            prefs.applyPreset(app, style, preset)
            val actual = prefs.states.value.getValue(style)
            assertEquals(saved.layoutMode, actual.layoutMode)
            assertEquals(saved.moduleOrder, actual.moduleOrder)
            assertEquals(saved.modules, actual.modules)
        }
    }

    @Test fun legacyPresetsKeepCurrentModeAndOrder() {
        val json = """{"DEFAULT":{"mode":"FREEFORM","order":["DOCK","DOCK","UNKNOWN"],
            "custom_presets":[{"name":"Old","modules":{"TITLE":{"h":true}}}]}}"""
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = FreeformLayoutPrefs
        val old = prefs.parseAllStyles(json).getValue("DEFAULT")
        prefs.restoreState(app, "DEFAULT", old)
        prefs.applyPreset(app, "DEFAULT", old.presets.single { it.name == "Old" })
        val actual = prefs.states.value.getValue("DEFAULT")
        assertEquals(DeckLayoutMode.FREEFORM, actual.layoutMode)
        assertEquals(FreeformModuleId.DOCK, actual.moduleOrder.first())
        assertEquals(FreeformModuleId.entries.size, actual.moduleOrder.distinct().size)
        assertTrue(actual.modules.getValue(FreeformModuleId.TITLE).hidden)
    }
}
