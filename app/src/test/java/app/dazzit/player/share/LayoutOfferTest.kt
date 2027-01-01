package app.dazzit.player.share

import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.SeekbarStyle
import org.junit.Assert.*
import org.junit.Test

class LayoutOfferTest {
    @Test fun wheelRoundTripsOnlyInTheLibraryField() {
        val code = LayoutOffer.PREFIX + "-/WHEEL/-"
        val offer = LayoutOffer(null, LibraryTheme.DEFAULT, null, wheel = true)
        assertEquals(offer, LayoutOffer.parse(code))
        assertEquals(code, offer.encode())
        assertNull(LayoutOffer.parse(LayoutOffer.PREFIX + "WHEEL/-/-"))
    }

    @Test fun everySelectionRoundTrips() {
        for (p in PlayerUiStyle.selectable + null) for (l in LibraryTheme.entries + null)
            for (s in SeekbarStyle.entries + null) {
                val offer = LayoutOffer(p, l, s)
                if (offer.empty) assertTrue(runCatching { offer.encode() }.isFailure)
                else assertEquals(offer, LayoutOffer.parse(offer.encode()))
            }
    }
    @Test fun onlyExplicitVisualChoicesSurvive() {
        val values = listOf(null, true, false)
        for (w in values) for (c in values) for (f in values) {
            val offer = LayoutOffer(null, null, null, w, c, f)
            if (!offer.empty) assertEquals(offer, LayoutOffer.parse(offer.encode()))
        }
        val base = "dazzit-music://share/v1/display/-/-/-/"
        for (bad in listOf("---", "0x1", "1111", "1", "111/volume", "111?secret", "1%2D0")) {
            assertNull(LayoutOffer.parse(base + bad))
        }
    }

    @Test fun malformedOrPrivateFieldsFailClosed() {
        val prefix = LayoutOffer.PREFIX
        for (bad in listOf("-/-/-", "DEFAULT/-", "DEFAULT/UNKNOWN/-", "DEFAULT/-/-/1",
            "DEFAULT/-/-?token=1", "DEFAULT/../-", "DEFAULT/usb_volume/-", "DEFAULT/%2F/-", "x".repeat(300))) {
            assertNull(LayoutOffer.parse(prefix + bad))
        }
        assertNull(LayoutOffer.parse(prefix.replace("v1", "v2") + "DEFAULT/-/-"))
    }
    @Test fun retiredDazhuPlayerIsDroppedFromIncomingOffers() {
        val prefix = LayoutOffer.PREFIX
        assertNull(LayoutOffer.parse(prefix + "DAZHU_GD/-/-"))
        val lib = LibraryTheme.entries.first()
        assertEquals(LayoutOffer(null, lib, null), LayoutOffer.parse(prefix + "DAZHU_GD/${lib.name}/-"))
        assertEquals(PlayerUiStyle.DAZU_OSU, LayoutOffer.parse(prefix + "DAZU_OSU/-/-")?.player)
    }
}
