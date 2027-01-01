package app.dazzit.player

import app.dazzit.player.ui.StartupPlayWish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StartupPlayWishTest {
    @Test fun anEarlyPlayIsHonouredOnce() {
        val wish = StartupPlayWish()
        wish.keep(3L, bypassMechanicalGate = true)
        assertEquals(true, wish.take(3L))
        assertNull(wish.take(3L))
    }

    @Test fun anythingDoneSinceDropsIt() {
        val wish = StartupPlayWish()
        wish.keep(3L, bypassMechanicalGate = false)
        assertNull(wish.take(4L))
        assertNull(wish.take(3L))
    }

    @Test fun noPressMeansNoPlay() {
        assertNull(StartupPlayWish().take(0L))
    }
}
