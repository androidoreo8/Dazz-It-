package app.dazzit.player

import app.dazzit.player.ui.PreDazzMain
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.ui.components.PreDazzRouteKind
import app.dazzit.player.ui.components.PreDazzRouteOption
import app.dazzit.player.ui.components.canUsePreDazzCue
import app.dazzit.player.ui.components.classifyPreDazzCombo
import app.dazzit.player.ui.components.formatPreDazzComboLabel
import app.dazzit.player.ui.components.isSamePreDazzRoute
import app.dazzit.player.ui.components.parsePreDazzStatusJson
import app.dazzit.player.ui.components.resolveMainRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreDazzRouteLogicTest {

    private fun aaudio(id: String, deviceId: Int) = PreDazzRouteOption(
        id = id,
        label = "AAudio $id",
        subtitle = "Android Audio",
        kind = PreDazzRouteKind.AAUDIO,
        deviceId = deviceId,
    )

    private fun directUsb(id: String, deviceId: Int = -1, bus: Int = 0, addr: Int = 0) = PreDazzRouteOption(
        id = id,
        label = "USB $id",
        subtitle = "Direct USB",
        kind = PreDazzRouteKind.DIRECT_USB,
        deviceId = deviceId,
        usbBus = bus,
        usbAddr = addr,
        isUsbAudio = true,
        usbDeviceName = id,
    )

    @Test
    fun classifyAllFourCombos() {
        assertEquals(
            "DirectUsbMainAndAaudioCue",
            classifyPreDazzCombo(directUsb("main", bus = 1, addr = 2), aaudio("cue", deviceId = 7)),
        )
        assertEquals(
            "AaudioMainAndDirectUsbCue",
            classifyPreDazzCombo(aaudio("main", deviceId = 5), directUsb("cue", bus = 1, addr = 3)),
        )
        assertEquals(
            "DualAaudio",
            classifyPreDazzCombo(aaudio("main", deviceId = 5), aaudio("cue", deviceId = 7)),
        )
        assertEquals(
            "DualDirectUsb",
            classifyPreDazzCombo(directUsb("main", bus = 1, addr = 2), directUsb("cue", bus = 1, addr = 3)),
        )
    }

    @Test
    fun isSameRouteAaudioByPositiveDeviceId() {
        assertTrue(isSamePreDazzRoute(aaudio("a", 42), aaudio("b", 42)))
        assertFalse(isSamePreDazzRoute(aaudio("a", 42), aaudio("b", 43)))
        assertFalse(isSamePreDazzRoute(aaudio("a", 0), aaudio("b", 0)))
        assertFalse(isSamePreDazzRoute(aaudio("a", -1), aaudio("b", -1)))
    }

    @Test
    fun isSameRouteDirectUsbByTopologyOrFd() {
        assertTrue(isSamePreDazzRoute(directUsb("a", 0), directUsb("b", 0)))
        assertFalse(isSamePreDazzRoute(directUsb("a"), directUsb("b")))
        assertFalse(isSamePreDazzRoute(directUsb("a", bus = 2), directUsb("b", bus = 2)))
        assertFalse(isSamePreDazzRoute(directUsb("a", addr = 2), directUsb("b", addr = 2)))
        assertTrue(isSamePreDazzRoute(directUsb("a", deviceId = -1, bus = 2, addr = 9), directUsb("b", deviceId = -1, bus = 2, addr = 9)))
        assertFalse(isSamePreDazzRoute(directUsb("a", deviceId = -1, bus = 2, addr = 9), directUsb("b", deviceId = -1, bus = 2, addr = 10)))
        assertTrue(isSamePreDazzRoute(directUsb("a", deviceId = 14, bus = 0, addr = 0), directUsb("b", deviceId = 14, bus = 0, addr = 0)))
        assertFalse(isSamePreDazzRoute(directUsb("a", deviceId = 14, bus = 0, addr = 0), directUsb("b", deviceId = 15, bus = 0, addr = 0)))
    }

    @Test
    fun nonUsbAndroidOutputDoesNotCollideWithUsbFd() {
        assertFalse(isSamePreDazzRoute(aaudio("a", 5), directUsb("b", deviceId = 5, bus = 1, addr = 2)))
        assertFalse(isSamePreDazzRoute(directUsb("a", deviceId = 5), aaudio("b", 5)))
    }

    @Test
    fun sameDacAcrossDirectUsbAndAndroidAudio() {
        val direct = directUsb("desktop", bus = 1, addr = 2).copy(label = "ACME Studio-DAC 42")
        val android = aaudio("usb", 8).copy(
            label = "studio DAC-42",
            isUsbAudio = true,
            outputType = OutputDeviceType.USB_DAC,
        )
        val other = android.copy(label = "Portable Headset")
        assertTrue(isSamePreDazzRoute(direct, android))
        assertTrue(isSamePreDazzRoute(android, direct))
        assertFalse(isSamePreDazzRoute(direct, other))
        assertTrue(isSamePreDazzRoute(direct, other, sameUsbHardware = true))
        assertTrue(isSamePreDazzRoute(other, direct, sameUsbHardware = true))
        assertFalse(isSamePreDazzRoute(direct, aaudio("wired", 7), sameUsbHardware = true))
        assertFalse(canUsePreDazzCue(direct, other, listOf(direct, other)))
        val second = directUsb("portable", bus = 1, addr = 3).copy(label = other.label)
        assertTrue(canUsePreDazzCue(direct, other, listOf(direct, second, other)))
        assertFalse(canUsePreDazzCue(direct, android, listOf(direct, second, android)))
        val unknown = android.copy(label = "USB Audio (Android)")
        assertFalse(canUsePreDazzCue(direct, unknown, listOf(direct, second, unknown)))
    }

    @Test
    fun directUsbCueSelectableWithPermissionForAaudioMainAndDualDirectUsb() {
        val wired = aaudio("wired", 7).copy(outputType = OutputDeviceType.HEADSET)
        val dac1 = directUsb("desktop", bus = 1, addr = 2).copy(label = "Desktop DAC")
        val dac2 = directUsb("portable", bus = 1, addr = 3).copy(label = "Portable DAC")
        val routes = listOf(wired, dac1, dac2)

        assertEquals(dac1, resolveMainRoute(routes, PreDazzMain(usbPath = "desktop")))
        assertTrue(canUsePreDazzCue(dac1, wired, routes))
        assertTrue(canUsePreDazzCue(wired, dac1, routes))
        assertTrue(canUsePreDazzCue(dac1, dac2, routes))
        assertFalse(canUsePreDazzCue(dac1, dac1, routes))
        assertFalse(canUsePreDazzCue(wired, dac1.copy(needsPermission = true), routes))
        assertFalse(canUsePreDazzCue(dac1, dac2.copy(needsPermission = true), routes))
        assertFalse(canUsePreDazzCue(wired, dac1.copy(usbBus = 0, usbAddr = 0), routes))
        assertFalse(canUsePreDazzCue(dac1, wired.copy(deviceId = 0), routes))
        assertFalse(canUsePreDazzCue(wired, wired, routes))
    }

    @Test
    fun crossStackAaudioMainBlocksSameOrAmbiguousDirectUsbCue() {
        val dac1 = directUsb("desktop", bus = 1, addr = 2).copy(label = "ACME Studio-DAC 42")
        val dac2 = directUsb("portable", bus = 1, addr = 3).copy(label = "Portable DAC")
        val mainSameAsDac1 = aaudio("usb", 8).copy(
            label = "studio DAC-42",
            isUsbAudio = true,
            outputType = OutputDeviceType.USB_DAC,
        )
        val mainGeneric = mainSameAsDac1.copy(label = "USB Audio (Android)")

        // Single physical DAC attached: cross-stack Direct USB cue is blocked.
        assertFalse(canUsePreDazzCue(mainSameAsDac1, dac1, listOf(mainSameAsDac1, dac1)))
        assertFalse(canUsePreDazzCue(mainGeneric, dac1, listOf(mainGeneric, dac1)))

        // Two physical DACs: matching DAC is blocked, distinct DAC is allowed.
        val twoDacs = listOf(mainSameAsDac1, dac1, dac2)
        assertFalse(canUsePreDazzCue(mainSameAsDac1, dac1, twoDacs))
        assertTrue(canUsePreDazzCue(mainSameAsDac1, dac2, twoDacs))
        assertFalse(canUsePreDazzCue(mainSameAsDac1, dac2.copy(needsPermission = true), twoDacs))

        // Generic Android USB label cannot distinguish which of the two DACs is Main.
        val ambiguous = listOf(mainGeneric, dac1, dac2)
        assertFalse(canUsePreDazzCue(mainGeneric, dac1, ambiguous))
        assertFalse(canUsePreDazzCue(mainGeneric, dac2, ambiguous))
    }

    @Test
    fun allFourActiveCombosPassEligibilityAndClassify() {
        val wired = aaudio("wired", 7).copy(outputType = OutputDeviceType.HEADSET)
        val bt = aaudio("bt", 8).copy(outputType = OutputDeviceType.BLUETOOTH)
        val dac1 = directUsb("dac1", bus = 1, addr = 2).copy(label = "DAC One")
        val dac2 = directUsb("dac2", bus = 1, addr = 3).copy(label = "DAC Two")
        val routes = listOf(wired, bt, dac1, dac2)

        assertTrue(canUsePreDazzCue(dac1, wired, routes))
        assertEquals("DirectUsbMainAndAaudioCue", classifyPreDazzCombo(dac1, wired))

        assertTrue(canUsePreDazzCue(wired, dac1, routes))
        assertEquals("AaudioMainAndDirectUsbCue", classifyPreDazzCombo(wired, dac1))

        assertTrue(canUsePreDazzCue(wired, bt, routes))
        assertEquals("DualAaudio", classifyPreDazzCombo(wired, bt))

        assertTrue(canUsePreDazzCue(dac1, dac2, routes))
        assertEquals("DualDirectUsb", classifyPreDazzCombo(dac1, dac2))
    }

    @Test
    fun bluetoothMainUsesTypeEvenWhenADacIsAttached() {
        val wired = aaudio("wired", 7).copy(outputType = OutputDeviceType.HEADSET)
        val bluetooth = aaudio("bt", 8).copy(outputType = OutputDeviceType.BLUETOOTH)
        val dac = directUsb("desktop")
        val routes = listOf(wired, dac, bluetooth)
        val main = resolveMainRoute(routes, PreDazzMain(androidId = 8))
        assertEquals(bluetooth, main)
        assertFalse(canUsePreDazzCue(main, bluetooth, routes))
        assertTrue(canUsePreDazzCue(main, wired, routes))
    }

    @Test
    fun unknownOrDisconnectedMainBlocksCue() {
        val a = aaudio("a", 7).copy(outputType = OutputDeviceType.BLUETOOTH)
        val b = directUsb("b", bus = 1, addr = 3)
        val routes = listOf(a, b)
        for (live in listOf(PreDazzMain(), PreDazzMain(androidId = 9), PreDazzMain(usbPath = "gone"))) {
            val main = resolveMainRoute(routes, live)
            assertFalse(canUsePreDazzCue(main, a, routes))
            assertFalse(canUsePreDazzCue(main, b, routes))
        }
    }

    @Test
    fun liveBackendAndPortDistinguishIdenticalDacs() {
        val a = directUsb("a", bus = 1, addr = 2)
        val b = directUsb("b", bus = 1, addr = 3).copy(label = a.label)
        val android = aaudio("usb", 8).copy(label = a.label, isUsbAudio = true, outputType = OutputDeviceType.USB_DAC)
        val routes = listOf(a, b, android)
        assertEquals(android, resolveMainRoute(routes, PreDazzMain(androidId = 8)))
        assertFalse(canUsePreDazzCue(android, b, routes))
        val main = resolveMainRoute(routes, PreDazzMain(usbPath = "b"))
        assertEquals(b, main)
        assertFalse(canUsePreDazzCue(main, android, routes))
        assertTrue(canUsePreDazzCue(main, a, routes))
    }

    @Test
    fun staleOrAmbiguousDevicesInvalidateCueEvenWhenMainIsUnchanged() {
        val main = aaudio("main", 7)
        val cue = directUsb("cue", bus = 1, addr = 3)
        val android = aaudio("other", 42)
        for (output in listOf(cue, android)) {
            assertTrue(canUsePreDazzCue(main, output, listOf(main, output)))
            assertFalse(canUsePreDazzCue(main, output, listOf(main)))
            assertFalse(canUsePreDazzCue(main, output, listOf(output)))
            assertFalse(canUsePreDazzCue(main, output, listOf(main, output, output)))
        }
        assertFalse(canUsePreDazzCue(main, cue, listOf(main, cue.copy(needsPermission = true))))
        assertFalse(canUsePreDazzCue(main, android, listOf(main, android.copy(deviceId = 43))))
    }

    @Test
    fun formatComboLabels() {
        assertEquals("USB DAC → Android Audio", formatPreDazzComboLabel("DirectUsbMainAndAaudioCue"))
        assertEquals("Android Audio → USB DAC", formatPreDazzComboLabel("AaudioMainAndDirectUsbCue"))
        assertEquals("Dual Android Audio", formatPreDazzComboLabel("DualAaudio"))
        assertEquals("Dual USB DAC", formatPreDazzComboLabel("DualDirectUsb"))
        assertEquals("Dual Output", formatPreDazzComboLabel(null))
        assertEquals("Dual Output", formatPreDazzComboLabel("unknown"))
    }

    @Test
    fun unsignedRustCountersSaturateWithoutLosingPlaybackState() {
        val status = parsePreDazzStatusJson(
            """{"state":"Paused","position_ms":9223372036854775808,"duration_ms":18446744073709551615,"underruns":4294967295,"volume":1.5}""",
        )
        assertEquals("Paused", status.state)
        assertEquals(Long.MAX_VALUE, status.positionMs)
        assertEquals(Long.MAX_VALUE, status.durationMs)
        assertEquals(Int.MAX_VALUE, status.underruns)
        assertEquals(1f, status.volume, 0f)
        assertNull(status.lastError)
    }

    @Test
    fun invalidCountersAndBlankStatusAreSafe() {
        assertNotNull(parsePreDazzStatusJson("""{"duration_ms":18446744073709551616}""").lastError)
        assertNotNull(parsePreDazzStatusJson("""{"underruns":"oops"}""").lastError)
        assertEquals("Stopped", parsePreDazzStatusJson(" ").state)
    }

    @Test
    fun parseStatusJsonPlayingErrorAndMalformed() {
        val playing = parsePreDazzStatusJson(
            """{"state":"Playing","route_combo":"DirectUsbMainAndAaudioCue","position_ms":12500,"duration_ms":180000,"volume":0.75,"underruns":2,"last_error":null}"""
        )
        assertEquals("Playing", playing.state)
        assertEquals("DirectUsbMainAndAaudioCue", playing.routeCombo)
        assertEquals(12500L, playing.positionMs)
        assertEquals(180000L, playing.durationMs)
        assertEquals(0.75f, playing.volume, 0.001f)
        assertEquals(2, playing.underruns)
        assertNull(playing.lastError)

        val errored = parsePreDazzStatusJson(
            """{"state":"Stopped","route_combo":null,"position_ms":0,"duration_ms":0,"volume":1.0,"underruns":0,"last_error":"Output busy"}"""
        )
        assertEquals("Stopped", errored.state)
        assertNull(errored.routeCombo)
        assertEquals("Output busy", errored.lastError)

        val malformed = parsePreDazzStatusJson("{not-valid-json")
        assertEquals("Stopped", malformed.state)
        assertNotNull(malformed.lastError)
    }
}
