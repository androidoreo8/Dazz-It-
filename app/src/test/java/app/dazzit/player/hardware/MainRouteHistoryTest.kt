package app.dazzit.player.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainRouteHistoryTest {
    @Test fun mixerRequiresTheSingleNegotiatedMainPort() {
        assertEquals(42, confirmedMixerPort(42, setOf(42)))
        assertEquals(null, confirmedMixerPort(42, emptySet()))
        assertEquals(null, confirmedMixerPort(42, setOf(43)))
        assertEquals(null, confirmedMixerPort(42, setOf(42, 43)))
        assertEquals(null, confirmedMixerPort(null, setOf(42)))
        assertEquals(null, confirmedMixerPort(-1, setOf(-1)))
    }

    @Test fun identicalDirectDacsInEitherUnplugOrder() {
        for (order in listOf(listOf(42, 43), listOf(43, 42))) {
            val routes = MainRouteHistory()
            routes.onDirectUsb(42)
            // USB host numbers may overlap Android audio port numbers.
            assertTrue(routes.lostAndroid(setOf(42, 43)).isEmpty())
            for (removed in order) assertEquals(removed == 42, routes.lostUsb(removed))
            assertFalse(routes.lostUsb(42))
        }
    }

    @Test fun identicalAndroidDacsInEitherUnplugOrder() {
        for (order in listOf(listOf(42, 43), listOf(43, 42))) {
            val routes = MainRouteHistory()
            routes.onAndroid(setOf(42), { setOf(42, 43) }, { true })
            assertFalse(routes.lostUsb(42))
            for (removed in order) {
                assertEquals(removed == 42, routes.lostAndroid(setOf(removed)).isNotEmpty())
            }
            assertFalse(routes.hasIdentity())
        }
    }

    @Test fun fallbackBeforeRemovalKeepsOnlyMissingPorts() {
        val routes = MainRouteHistory()
        routes.onAndroid(setOf(42, 43), { setOf(42, 43) }, { true })
        routes.onAndroid(setOf(7), { setOf(7, 43) }, { true })
        assertEquals(setOf(42), routes.lostAndroid(setOf(42, 43)))
        assertTrue(routes.lostAndroid(setOf(42)).isEmpty())
        assertEquals(setOf(7), routes.lostAndroid(setOf(7)))
    }

    @Test fun directFallbackBeforeBroadcastPreservesOnlyActualLoss() {
        for (connected in listOf(true, false)) {
            val routes = MainRouteHistory()
            routes.onDirectUsb(42)
            routes.onAndroid(setOf(7), { setOf(7) }, { connected })
            assertEquals(!connected, routes.lostUsb(42))
        }
    }
}
