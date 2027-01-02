package app.dazzit.player.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmoothProgressTest {
    @Test fun ordinaryReportsGlideButSeeksAndNewSongsDoNot() {
        assertTrue(progressGlides(0.50f, 0.501f, 200_000L))
        assertFalse("a seek forward", progressGlides(0.50f, 0.60f, 200_000L))
        assertFalse("a seek back", progressGlides(0.50f, 0.499f, 200_000L))
        assertFalse("nothing changed", progressGlides(0.50f, 0.50f, 200_000L))
        assertFalse("no length yet", progressGlides(0f, Float.NaN, 0L))
    }

    @Test fun aGlideOutlastsTheWaitAndStaysBounded() {
        assertEquals(230_000_000L, glideNanos(200_000_000L))
        assertEquals(60_000_000L, glideNanos(1L))
        assertEquals(1_200_000_000L, glideNanos(60_000_000_000L))
    }
}
