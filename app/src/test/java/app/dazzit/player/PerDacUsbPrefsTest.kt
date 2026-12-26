package app.dazzit.player

import app.dazzit.player.data.DacUsbPreference
import app.dazzit.player.data.PerDacUsbPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerDacUsbPrefsTest {
    @Test
    fun defaultsAreSafeForDirectUsb() {
        val pref = DacUsbPreference()
        assertTrue(pref.directModeEnabled)
        assertFalse(pref.forceSoftwareVolume)
        assertNull(pref.lastVolumeFraction)
    }

    @Test
    fun deviceKeyNormalizesMissingSerialsAndWhitespace() {
        val withSerial = PerDacUsbPrefs.deviceKey(0x2FC6, 0xF0A1, "  SN-001  ", "EPZ TP65")
        val sameSerial = PerDacUsbPrefs.deviceKey(0x2FC6, 0xF0A1, "sn-001", "Different Label")
        assertEquals("2fc6:f0a1:sn-001", withSerial)
        assertEquals(withSerial, sameSerial)

        // Missing/blank/"unknown" serial falls back to normalized device name.
        val missingNull = PerDacUsbPrefs.deviceKey(0x1234, 0x00AB, null, "  USB   DAC  ")
        val missingBlank = PerDacUsbPrefs.deviceKey(0x1234, 0x00AB, "   ", "usb dac")
        val missingUnknown = PerDacUsbPrefs.deviceKey(0x1234, 0x00AB, "Unknown", "USB DAC")
        assertEquals("1234:00ab:usb dac", missingNull)
        assertEquals(missingNull, missingBlank)
        assertEquals(missingNull, missingUnknown)

        // Both serial and name absent still yields a stable key.
        assertEquals("1234:00ab:default", PerDacUsbPrefs.deviceKey(0x1234, 0x00AB, null, null))

        // Distinct serials on the same model stay isolated.
        assertNotEquals(
            PerDacUsbPrefs.deviceKey(0x2FC6, 0xF0A1, "unit-a", "EPZ TP65"),
            PerDacUsbPrefs.deviceKey(0x2FC6, 0xF0A1, "unit-b", "EPZ TP65"),
        )

        // Colons inside serials cannot collide across VID/PID boundaries.
        assertNotEquals(
            PerDacUsbPrefs.deviceKey(0x0001, 0x0002, "3:foo", null),
            PerDacUsbPrefs.deviceKey(0x0001, 0x0003, "2:foo", null),
        )
    }

    @Test
    fun clampsVolumeAndRejectsNonFiniteValues() {
        assertNull(PerDacUsbPrefs.clampVolume(null))
        assertNull(PerDacUsbPrefs.clampVolume(Float.NaN))
        assertNull(PerDacUsbPrefs.clampVolume(Float.POSITIVE_INFINITY))
        assertNull(PerDacUsbPrefs.clampVolume(Float.NEGATIVE_INFINITY))
        assertEquals(0f, PerDacUsbPrefs.clampVolume(-0.25f)!!, 0f)
        assertEquals(1f, PerDacUsbPrefs.clampVolume(1.75f)!!, 0f)
        assertEquals(0.42f, PerDacUsbPrefs.clampVolume(0.42f)!!, 0f)
    }

    @Test
    fun roundTripsJsonAndKeepsDacsIsolated() {
        val tp65 = PerDacUsbPrefs.deviceKey(0x2FC6, 0xF0A1, "tp65-a", "EPZ TP65")
        val dongle = PerDacUsbPrefs.deviceKey(0x0B05, 0x1999, null, "Generic Dongle")

        var map = emptyMap<String, DacUsbPreference>()
        map = PerDacUsbPrefs.put(
            map,
            tp65,
            DacUsbPreference(directModeEnabled = true, forceSoftwareVolume = false, lastVolumeFraction = 0.65f),
        )
        map = PerDacUsbPrefs.put(
            map,
            dongle,
            DacUsbPreference(directModeEnabled = false, forceSoftwareVolume = true, lastVolumeFraction = 1.8f),
        )

        val raw = PerDacUsbPrefs.encodeJson(map)
        val restored = PerDacUsbPrefs.decodeJson(raw)

        assertEquals(2, restored.size)
        assertEquals(
            DacUsbPreference(directModeEnabled = true, forceSoftwareVolume = false, lastVolumeFraction = 0.65f),
            PerDacUsbPrefs.get(restored, tp65),
        )
        assertEquals(
            DacUsbPreference(directModeEnabled = false, forceSoftwareVolume = true, lastVolumeFraction = 1.0f),
            PerDacUsbPrefs.get(restored, dongle),
        )

        // Unknown device returns defaults; removing one DAC preserves the other.
        assertEquals(DacUsbPreference(), PerDacUsbPrefs.get(restored, "ffff:ffff:missing"))
        val afterRemove = PerDacUsbPrefs.remove(restored, tp65)
        assertEquals(1, afterRemove.size)
        assertEquals(DacUsbPreference(), PerDacUsbPrefs.get(afterRemove, tp65))
        assertTrue(PerDacUsbPrefs.get(afterRemove, dongle).forceSoftwareVolume)

        // Non-finite volume values sanitize to null before encoding so JSON stays valid.
        val nanMap = PerDacUsbPrefs.put(emptyMap(), tp65, DacUsbPreference(lastVolumeFraction = Float.NaN))
        val nanRestored = PerDacUsbPrefs.decodeJson(PerDacUsbPrefs.encodeJson(nanMap))
        assertNull(PerDacUsbPrefs.get(nanRestored, tp65).lastVolumeFraction)
    }

    @Test
    fun decodeHandlesCorruptBlankAndUnknownFieldJsonSafely() {
        assertTrue(PerDacUsbPrefs.decodeJson(null).isEmpty())
        assertTrue(PerDacUsbPrefs.decodeJson("   ").isEmpty())
        assertTrue(PerDacUsbPrefs.decodeJson("{not json").isEmpty())

        val raw = """
            {
              "  2FC6:F0A1:SN1  ": {
                "directModeEnabled": false,
                "forceSoftwareVolume": true,
                "lastVolumeFraction": -0.5,
                "futureField": "ignored"
              },
              "   ": {
                "directModeEnabled": false
              }
            }
        """.trimIndent()
        val decoded = PerDacUsbPrefs.decodeJson(raw)
        assertEquals(1, decoded.size)
        assertEquals(
            DacUsbPreference(directModeEnabled = false, forceSoftwareVolume = true, lastVolumeFraction = 0f),
            PerDacUsbPrefs.get(decoded, "2fc6:f0a1:sn1"),
        )
    }
}
