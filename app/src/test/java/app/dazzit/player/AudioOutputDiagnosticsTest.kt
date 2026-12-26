package app.dazzit.player

import android.media.AudioDeviceInfo
import app.dazzit.player.hardware.OutputPortSnapshot
import app.dazzit.player.hardware.RouteMatchState
import app.dazzit.player.hardware.WiredPortTopology
import app.dazzit.player.hardware.diagnoseAudioRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputDiagnosticsTest {
    private val speaker = OutputPortSnapshot(id = 1, type = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
    private val wiredA = OutputPortSnapshot(id = 10, type = AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
    private val wiredB = OutputPortSnapshot(id = 11, type = AudioDeviceInfo.TYPE_LINE_ANALOG)
    private val wiredC = OutputPortSnapshot(id = 12, type = AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
    private val usbDac = OutputPortSnapshot(id = 20, type = AudioDeviceInfo.TYPE_USB_DEVICE, label = "USB DAC")

    private fun assertNoJackSizeGuess(summary: String) {
        val lower = summary.lowercase()
        assertFalse("Summary must not guess 3.5 mm: $summary", lower.contains("3.5"))
        assertFalse("Summary must not guess 4.4 mm: $summary", lower.contains("4.4"))
        assertFalse("Summary must not guess 2.5 mm: $summary", lower.contains("2.5"))
    }

    @Test fun singleLogicalWiredPortReportsCannotDistinguishSocketsWithoutGuessingSize() {
        val diag = diagnoseAudioRoute(
            visiblePorts = listOf(speaker, wiredA, usbDac),
            requestedDeviceId = wiredA.id,
            actualDeviceId = wiredA.id,
        )

        assertEquals(RouteMatchState.MATCHED, diag.routeMatch)
        assertTrue(diag.requestedPortVisible)
        assertTrue(diag.actualPortVisible)
        assertEquals(WiredPortTopology.SINGLE_LOGICAL_PORT, diag.wiredTopology)
        assertTrue(diag.singleLogicalWiredPort)
        assertEquals(setOf(wiredA.id), diag.visibleWiredPortIds)
        assertTrue(diag.addedWiredPortIds.isEmpty())
        assertTrue(diag.removedWiredPortIds.isEmpty())
        assertTrue(diag.reconnectedWiredPortIds.isEmpty())
        assertTrue(diag.summary.contains("1 logical port"))
        assertTrue(diag.summary.contains("cannot be distinguished"))
        assertNoJackSizeGuess(diag.summary)
    }

    @Test fun twoWiredPortsReportMultipleLogicalPortsAndCompareRequestedVsActual() {
        val matched = diagnoseAudioRoute(
            visiblePorts = listOf(speaker, wiredA, wiredB),
            requestedDeviceId = wiredB.id,
            actualDeviceId = wiredB.id,
        )
        assertEquals(RouteMatchState.MATCHED, matched.routeMatch)
        assertEquals(WiredPortTopology.MULTIPLE_PORTS, matched.wiredTopology)
        assertFalse(matched.singleLogicalWiredPort)
        assertEquals(listOf(wiredA.id, wiredB.id), matched.wiredPorts.map { it.id })
        assertTrue(matched.summary.contains("2 logical ports"))
        assertNoJackSizeGuess(matched.summary)

        val mismatch = diagnoseAudioRoute(
            visiblePorts = listOf(speaker, wiredA, wiredB),
            requestedDeviceId = wiredB.id,
            actualDeviceId = wiredA.id,
            previous = matched,
        )
        assertEquals(RouteMatchState.MISMATCH, mismatch.routeMatch)
        assertTrue(mismatch.summary.contains("requested #11, actual #10"))
        assertTrue(mismatch.removedWiredPortIds.isEmpty())
        assertTrue(mismatch.addedWiredPortIds.isEmpty())
        assertNoJackSizeGuess(mismatch.summary)
    }

    @Test fun singlePortRemovalAndReconnectionTrackLifecycleAccurately() {
        val connected = diagnoseAudioRoute(
            visiblePorts = listOf(speaker, wiredA),
            requestedDeviceId = wiredA.id,
            actualDeviceId = wiredA.id,
        )
        val removed = diagnoseAudioRoute(
            visiblePorts = listOf(speaker),
            requestedDeviceId = wiredA.id,
            actualDeviceId = speaker.id,
            previous = connected,
        )
        assertEquals(WiredPortTopology.NONE, removed.wiredTopology)
        assertFalse(removed.singleLogicalWiredPort)
        assertEquals(RouteMatchState.MISMATCH, removed.routeMatch)
        assertFalse(removed.requestedPortVisible)
        assertTrue(removed.actualPortVisible)
        assertEquals(listOf(wiredA.id), removed.removedWiredPortIds)
        assertEquals(setOf(wiredA.id), removed.disconnectedWiredPortIds)
        assertTrue(removed.reconnectedWiredPortIds.isEmpty())
        assertTrue(removed.summary.contains("Removed wired port(s): #10"))
        assertNoJackSizeGuess(removed.summary)

        val reconnected = diagnoseAudioRoute(
            visiblePorts = listOf(speaker, wiredA),
            requestedDeviceId = wiredA.id,
            actualDeviceId = wiredA.id,
            previous = removed,
        )
        assertEquals(WiredPortTopology.SINGLE_LOGICAL_PORT, reconnected.wiredTopology)
        assertTrue(reconnected.singleLogicalWiredPort)
        assertEquals(RouteMatchState.MATCHED, reconnected.routeMatch)
        assertEquals(listOf(wiredA.id), reconnected.reconnectedWiredPortIds)
        assertTrue(reconnected.addedWiredPortIds.isEmpty())
        assertTrue(reconnected.removedWiredPortIds.isEmpty())
        assertTrue(reconnected.disconnectedWiredPortIds.isEmpty())
        assertTrue(reconnected.summary.contains("Reconnected wired port(s): #10"))
        assertNoJackSizeGuess(reconnected.summary)
    }

    @Test fun twoPortPartialRemovalAndReconnectionAndNewPortIdDoNotFakeSameSocket() {
        val both = diagnoseAudioRoute(
            visiblePorts = listOf(speaker, wiredA, wiredB),
            requestedDeviceId = wiredB.id,
            actualDeviceId = wiredB.id,
        )
        val oneRemoved = diagnoseAudioRoute(
            visiblePorts = listOf(speaker, wiredA),
            requestedDeviceId = wiredB.id,
            actualDeviceId = wiredA.id,
            previous = both,
        )
        assertEquals(WiredPortTopology.SINGLE_LOGICAL_PORT, oneRemoved.wiredTopology)
        assertTrue(oneRemoved.singleLogicalWiredPort)
        assertEquals(listOf(wiredB.id), oneRemoved.removedWiredPortIds)
        assertEquals(setOf(wiredB.id), oneRemoved.disconnectedWiredPortIds)

        val newIdAppeared = diagnoseAudioRoute(
            visiblePorts = listOf(speaker, wiredA, wiredC),
            requestedDeviceId = wiredB.id,
            actualDeviceId = wiredC.id,
            previous = oneRemoved,
        )
        assertEquals(WiredPortTopology.MULTIPLE_PORTS, newIdAppeared.wiredTopology)
        assertEquals(listOf(wiredC.id), newIdAppeared.addedWiredPortIds)
        assertTrue(newIdAppeared.reconnectedWiredPortIds.isEmpty())
        assertEquals(setOf(wiredB.id), newIdAppeared.disconnectedWiredPortIds)
        assertEquals(RouteMatchState.MISMATCH, newIdAppeared.routeMatch)

        val originalReturned = diagnoseAudioRoute(
            visiblePorts = listOf(speaker, wiredA, wiredB, wiredC),
            requestedDeviceId = wiredB.id,
            actualDeviceId = wiredB.id,
            previous = newIdAppeared,
        )
        assertEquals(listOf(wiredB.id), originalReturned.reconnectedWiredPortIds)
        assertTrue(originalReturned.disconnectedWiredPortIds.isEmpty())
        assertEquals(RouteMatchState.MATCHED, originalReturned.routeMatch)
        assertNoJackSizeGuess(originalReturned.summary)
    }

    @Test fun handlesDuplicateIdsSystemRoutedPendingAndUnspecifiedStates() {
        val deduped = diagnoseAudioRoute(
            visiblePorts = listOf(wiredA, wiredA, speaker),
            requestedDeviceId = null,
            actualDeviceId = wiredA.id,
        )
        assertEquals(WiredPortTopology.SINGLE_LOGICAL_PORT, deduped.wiredTopology)
        assertEquals(RouteMatchState.SYSTEM_ROUTED, deduped.routeMatch)
        assertTrue(deduped.actualPortVisible)

        val pending = diagnoseAudioRoute(
            visiblePorts = listOf(speaker),
            requestedDeviceId = wiredA.id,
            actualDeviceId = null,
        )
        assertEquals(RouteMatchState.PENDING_OR_UNKNOWN, pending.routeMatch)
        assertFalse(pending.requestedPortVisible)
        assertFalse(pending.actualPortVisible)

        val unspecified = diagnoseAudioRoute(visiblePorts = emptyList())
        assertEquals(RouteMatchState.UNSPECIFIED, unspecified.routeMatch)
        assertEquals(WiredPortTopology.NONE, unspecified.wiredTopology)
    }
}
