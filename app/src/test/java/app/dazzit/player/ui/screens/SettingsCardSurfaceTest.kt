package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCardSurfaceTest {
    @Test
    fun sharedSettingsShapesUseHigContinuousRadii() {
        val card = SettingsCardShape as ContinuousRoundedShape
        assertEquals(HigRadius.group, card.radius)
        assertFalse(card.topOnly)

        val control = SettingsControlShape as ContinuousRoundedShape
        assertEquals(HigRadius.control, control.radius)
        assertFalse(control.topOnly)
    }

    @Test
    fun unifiedSettingsCardsAvoidMaterialCardAndTranslucentVeils() {
        val root = generateSequence(File(".").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/java").isDirectory }
            ?: error("Could not locate repo root from ${File(".").absolutePath}")

        val files = listOf(
            "app/src/main/java/app/dazzit/player/ui/screens/SettingsSharedRows.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/SettingsLyricsSection.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/SettingsAdvancedAndDiagnosticsSections.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/SettingsDiagnosticsCards.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/CustomAccentSheet.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/AudiophileNetworkSettingsPanel.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/StreamingConnectCards.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/StreamingDiscordCard.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/StreamingScrobblingCard.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/StreamingAddonSources.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/StorageAndSyncSettingsCards.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/ModuleDetailsScreen.kt",
            "app/src/main/java/app/dazzit/player/ui/screens/LibrarySettingsComponents.kt",
            "app/src/main/java/app/dazzit/player/ui/components/BackupAndUpdaterCards.kt",
            "app/src/main/java/app/dazzit/player/ui/components/SmartLyricSyncSettingsCard.kt",
            "app/src/main/java/app/dazzit/player/ui/components/SpeedPitchPanel.kt",
            "app/src/main/java/app/dazzit/player/ui/components/FinishPicker.kt",
        )

        val violations = mutableListOf<String>()
        for (rel in files) {
            val content = File(root, rel).readText()
            content.lineSequence().forEachIndexed { idx, line ->
                val trimmed = line.trim()
                if (trimmed.contains("OutlinedCard(") ||
                    trimmed.contains("cardVeil(") ||
                    Regex("""surfaceContainer(Low|Lowest|High|Highest)?\b""").containsMatchIn(trimmed)
                ) {
                    violations += "$rel:${idx + 1}: $trimmed"
                }
            }
        }
        assertTrue("Non-standard settings card surfaces found:\n${violations.joinToString("\n")}", violations.isEmpty())
    }
}
