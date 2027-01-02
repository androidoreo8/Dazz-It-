package app.dazzit.player.share

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import java.nio.ByteBuffer
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class EqShareTest {
    private val band = PeqBand(true, FilterKind.PEAKING, 123.45f, 2.375f, 0.7071f)
    private val profile = PeqPreset("Private name", -4.25f, listOf(band), leftTrimDb = -2.1f)

    @Test fun exactPublicSnapshotOmitsNameAndDormantChannel() {
        val raw = requireNotNull(EqShare.encode(profile))
        assertEquals(raw, EqShare.encode(profile.copy(name = "content://test/private", rightBands = listOf(band))))
        assertEquals(profile.copy(name = "Shared EQ"), EqShare.parse(raw))
        val stereo = profile.copy(dualChannel = true, rightBands = FilterKind.entries.map {
            band.copy(kind = it, enabled = false)
        })
        assertEquals(stereo.copy(name = "Shared EQ"), EqShare.parse(requireNotNull(EqShare.encode(stereo))))
    }

    @Test fun strictVersionFlagsShapeAndRanges() {
        val raw = requireNotNull(EqShare.encode(profile))
        for (bad in listOf(raw.replace("/v1/", "/v2/"), raw + "=", raw + "?x", raw.dropLast(1),
                raw + "A".repeat(1024), raw.replace("/eq/", "/offer/"))) assertNull(EqShare.parse(bad))
        fun changed(edit: (ByteBuffer) -> Unit): String {
            val data = Base64.getUrlDecoder().decode(raw.removePrefix(EqShare.PREFIX))
            edit(ByteBuffer.wrap(data))
            return EqShare.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(data)
        }
        assertNull(EqShare.parse(changed { it.put(0, 2) }))
        assertNull(EqShare.parse(changed { it.put(1, -1) }))
        assertNull(EqShare.parse(changed { it.put(15, 127) }))
        assertNull(EqShare.parse(changed { it.putFloat(3, Float.NaN) }))
        assertNull(EqShare.parse(changed { it.putFloat(7, -8f) }))
        assertNull(EqShare.parse(changed { it.putFloat(16, 0f) }))
        assertNull(EqShare.parse(changed { it.putFloat(20, Float.POSITIVE_INFINITY) }))
        assertNull(EqShare.parse(changed { it.putFloat(24, -1f) }))
    }

    @Test fun rejectOversizedOrRuntimeProfilesInsteadOfTruncating() {
        val large = profile.copy(bands = List(56) { band })
        val wire = requireNotNull(EqShare.encode(large))
        assertTrue(wire.length <= 1024)
        assertEquals(56, EqShare.parse(wire)?.bands?.size)
        assertNull(EqShare.encode(large.copy(dualChannel = true, rightBands = listOf(band))))
        assertNull(EqShare.encode(profile.copy(easyEqTail = 1)))
        assertNull(EqShare.encode(profile.copy(bands = emptyList())))
    }
}
