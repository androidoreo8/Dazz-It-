package app.dazzit.player.ui.components

import android.media.AudioDeviceInfo.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DualDazzLabTest {
    private val wired = 7 to TYPE_WIRED_HEADPHONES
    private val usb = 8 to TYPE_USB_HEADSET
    private val bt = 9 to TYPE_BLUETOOTH_A2DP

    @Test fun onlyOneOfEachOnSupportedAndroid() {
        assertEquals(DualPorts(7, 9), dualPorts(36, listOf(wired, bt, 2 to TYPE_BUILTIN_SPEAKER)))
        assertEquals(DualPorts(8, 10), dualPorts(36, listOf(10 to TYPE_BLE_HEADSET, usb)))
        assertNull(dualPorts(35, listOf(wired, bt)))
        assertNull(dualPorts(36, listOf(wired, usb, bt)))
        assertNull(dualPorts(36, listOf(wired, bt, 10 to TYPE_BLE_HEADSET)))
    }

    @Test fun unresolvedMainIsNotProofOfIdle() {
        assertEquals(true, dualMainIdle(null, false, emptySet()))
        assertEquals(false, dualMainIdle(0, false, emptySet()))
        assertEquals(false, dualMainIdle(null, true, emptySet()))
        assertEquals(false, dualMainIdle(null, false, setOf(7, 9)))
        assertEquals(false, dualMainIdle(8, true, setOf(7)))
    }

    @Test fun noGuessesOrFallbacks() {
        assertNull(dualPorts(36, listOf(wired, 7 to TYPE_BLUETOOTH_A2DP)))
        assertNull(dualPorts(36, listOf(0 to TYPE_USB_DEVICE, bt)))
        assertNull(dualPorts(36, listOf(2 to TYPE_BUILTIN_SPEAKER, bt)))
        assertNull(dualPorts(36, listOf(wired, 3 to TYPE_BLUETOOTH_SCO)))
        assertNull(dualPorts(36, listOf(wired, 4 to TYPE_BLE_SPEAKER)))
        assertNull(dualPorts(36, listOf(5 to TYPE_USB_ACCESSORY, bt)))
    }
}
