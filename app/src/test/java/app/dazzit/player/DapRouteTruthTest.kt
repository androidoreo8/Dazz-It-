package app.dazzit.player

import app.dazzit.player.core.HeadphoneJackOverride
import app.dazzit.player.hardware.WiredPortDescriptor
import app.dazzit.player.hardware.WiredRouteMatchState
import app.dazzit.player.hardware.resolveWiredRouteTruth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DapRouteTruthTest {
    private val portA = WiredPortDescriptor(id = 10, label = "Headphones #10 - Wired", type = 4)
    private val portB = WiredPortDescriptor(id = 20, label = "Analog #20 - Line Out", type = 5)
    private val speaker = WiredPortDescriptor(id = 1, label = "Speaker", type = 2)

    @Test fun zeroWiredPortsReportsNoWiredPortCleanly() {
        val truth = resolveWiredRouteTruth(
            mode = HeadphoneJackOverride.AUTO,
            wiredPorts = emptyList(),
            requestedPortId = null,
            actualRoutedPort = speaker,
            directEnabled = false,
        )
        assertEquals(0, truth.wiredPortCount)
        assertEquals(WiredRouteMatchState.NO_WIRED_PORT, truth.matchState)
        assertFalse(truth.hasFirmwareAmbiguity)
        assertEquals("Speaker", truth.actualLabel)
        assertFalse(truth.note.contains("Bit-Perfect", ignoreCase = true))

        val noActual = resolveWiredRouteTruth(
            mode = HeadphoneJackOverride.JACK,
            wiredPorts = emptyList(),
            requestedPortId = null,
            actualRoutedPort = null,
            directEnabled = true,
        )
        assertEquals(WiredRouteMatchState.NO_WIRED_PORT, noActual.matchState)
        assertEquals("None", noActual.actualLabel)
    }

    @Test fun singleLogicalPortReportsFirmwareAmbiguityWithoutGuessingJackSize() {
        val singlePort = WiredPortDescriptor(id = 7, label = "Wired Headphones", type = 4)
        val truth = resolveWiredRouteTruth(
            mode = HeadphoneJackOverride.JACK,
            wiredPorts = listOf(singlePort),
            requestedPortId = 7,
            actualRoutedPort = singlePort,
            directEnabled = true,
        )
        assertEquals(1, truth.wiredPortCount)
        assertEquals(WiredRouteMatchState.SINGLE_LOGICAL_PORT, truth.matchState)
        assertTrue(truth.hasFirmwareAmbiguity)
        assertEquals("Wired Headphones", truth.requestedLabel)
        assertEquals("Wired Headphones", truth.actualLabel)
        assertTrue(
            truth.note.contains(
                "Firmware exposes 1 logical wired port (physical 3.5 mm or 4.4 mm jack cannot be confirmed by Android)",
            ),
        )
        assertTrue(truth.note.contains("cannot be confirmed"))
        assertFalse(truth.note.contains("3.5 mm confirmed", ignoreCase = true))
        assertFalse(truth.note.contains("4.4 mm confirmed", ignoreCase = true))
        assertFalse(truth.note.contains("Bit-Perfect", ignoreCase = true))
    }

    @Test fun twoWiredPortsHandleAutoMatchedMismatchAndSpeakerOverride() {
        val ports = listOf(portA, portB)

        val auto = resolveWiredRouteTruth(
            mode = HeadphoneJackOverride.AUTO,
            wiredPorts = ports,
            requestedPortId = null,
            actualRoutedPort = portA,
            directEnabled = false,
        )
        assertEquals(WiredRouteMatchState.SYSTEM_AUTO, auto.matchState)
        assertEquals("System Auto", auto.requestedLabel)
        assertEquals(portA.label, auto.actualLabel)
        assertFalse(auto.hasFirmwareAmbiguity)

        val matched = resolveWiredRouteTruth(
            mode = HeadphoneJackOverride.JACK,
            wiredPorts = ports,
            requestedPortId = portB.id,
            actualRoutedPort = portB,
            directEnabled = true,
        )
        assertEquals(WiredRouteMatchState.MATCHED, matched.matchState)
        assertEquals(portB.label, matched.requestedLabel)
        assertEquals(portB.label, matched.actualLabel)
        assertFalse(matched.hasFirmwareAmbiguity)

        val mismatch = resolveWiredRouteTruth(
            mode = HeadphoneJackOverride.JACK,
            wiredPorts = ports,
            requestedPortId = portB.id,
            actualRoutedPort = portA,
            directEnabled = true,
        )
        assertEquals(WiredRouteMatchState.MISMATCH, mismatch.matchState)
        assertEquals(portB.label, mismatch.requestedLabel)
        assertEquals(portA.label, mismatch.actualLabel)
        assertTrue(mismatch.note.contains(portB.label))
        assertTrue(mismatch.note.contains(portA.label))
        assertFalse(mismatch.note.contains("Bit-Perfect", ignoreCase = true))

        val speakerOverride = resolveWiredRouteTruth(
            mode = HeadphoneJackOverride.SPEAKER,
            wiredPorts = ports,
            requestedPortId = portB.id,
            actualRoutedPort = speaker,
            directEnabled = false,
        )
        assertEquals(WiredRouteMatchState.SPEAKER_OVERRIDE, speakerOverride.matchState)
        assertEquals("Speaker", speakerOverride.requestedLabel)
        assertEquals("Speaker", speakerOverride.actualLabel)
        assertFalse(speakerOverride.hasFirmwareAmbiguity)
    }

    @Test fun portRemovalAndReconnectionUpdateRouteTruthCleanly() {
        val portC = WiredPortDescriptor(id = 30, label = "Aux #30 - Balanced", type = 19)

        // Previously selected portB disappears from wiredPorts while portA & portC remain.
        val removed = resolveWiredRouteTruth(
            mode = HeadphoneJackOverride.JACK,
            wiredPorts = listOf(portA, portC),
            requestedPortId = portB.id,
            actualRoutedPort = portA,
            directEnabled = true,
        )
        assertEquals(WiredRouteMatchState.MISMATCH, removed.matchState)
        assertTrue(removed.requestedLabel.contains("unavailable", ignoreCase = true))
        assertTrue(removed.note.contains("#${portB.id}"))
        assertTrue(
            removed.note.contains("removed", ignoreCase = true) ||
                removed.note.contains("unavailable", ignoreCase = true),
        )
        assertEquals(portA.label, removed.actualLabel)

        // portB disappears and no wired ports remain at all.
        val removedLast = resolveWiredRouteTruth(
            mode = HeadphoneJackOverride.JACK,
            wiredPorts = emptyList(),
            requestedPortId = portB.id,
            actualRoutedPort = speaker,
            directEnabled = true,
        )
        assertEquals(WiredRouteMatchState.NO_WIRED_PORT, removedLast.matchState)
        assertTrue(removedLast.note.contains("#${portB.id}"))

        // portB reconnects and Android routes to it again.
        val reconnected = resolveWiredRouteTruth(
            mode = HeadphoneJackOverride.JACK,
            wiredPorts = listOf(portA, portB),
            requestedPortId = portB.id,
            actualRoutedPort = portB,
            directEnabled = true,
        )
        assertEquals(WiredRouteMatchState.MATCHED, reconnected.matchState)
        assertEquals(portB.label, reconnected.requestedLabel)
        assertEquals(portB.label, reconnected.actualLabel)
        assertFalse(reconnected.hasFirmwareAmbiguity)
    }
}
