package app.dazzit.player

import android.media.AudioDeviceInfo
import app.dazzit.player.core.HeadphoneJackOverride
import app.dazzit.player.hardware.isWiredPort
import app.dazzit.player.hardware.preferredPortId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DapPortRoutingTest {
    @Test fun selectedBalancedPortWinsRegardlessOfEnumerationOrderOrDirectMode() {
        for (ports in listOf(listOf(35, 44), listOf(44, 35))) {
            for (direct in listOf(true, false)) {
                assertEquals(44, preferredPortId(HeadphoneJackOverride.JACK, ports, 44, 1, direct))
                assertNull(preferredPortId(HeadphoneJackOverride.AUTO, ports, 44, 1, direct))
                assertNull(preferredPortId(HeadphoneJackOverride.JACK, ports, null, 1, direct))
            }
        }
    }

    @Test fun missingPortNeverPinsAnArbitraryDevice() {
        assertNull(preferredPortId(HeadphoneJackOverride.JACK, listOf(35, 25), 44, 1, true))
        assertNull(preferredPortId(HeadphoneJackOverride.JACK, emptyList(), 44, 1, true))
        assertEquals(25, preferredPortId(HeadphoneJackOverride.JACK, listOf(25), 44, 1, false))
        assertEquals(1, preferredPortId(HeadphoneJackOverride.SPEAKER, listOf(35, 44), 44, 1, false))
        assertNull(preferredPortId(HeadphoneJackOverride.AUTO, listOf(35), null, 1, false))
        assertEquals(35, preferredPortId(HeadphoneJackOverride.AUTO, listOf(35), null, 1, true))
    }

    @Test fun wiredClassificationIncludesLineAndAuxButExcludesUsb() {
        assertTrue(isWiredPort(AudioDeviceInfo.TYPE_LINE_ANALOG))
        assertTrue(isWiredPort(AudioDeviceInfo.TYPE_LINE_DIGITAL))
        assertTrue(isWiredPort(AudioDeviceInfo.TYPE_AUX_LINE))
        assertTrue(isWiredPort(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertFalse(isWiredPort(AudioDeviceInfo.TYPE_USB_HEADSET))
    }
}
