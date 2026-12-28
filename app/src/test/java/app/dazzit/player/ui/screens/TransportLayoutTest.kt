package app.dazzit.player.ui.screens

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportLayoutTest {
    @Test fun navigationAndTransportStaySeparated() {
        for (count in 2..3) for (width in 180..720) for (anchor in 0..2) {
            val row = TransportLayout(width.dp, true, anchor, 64.dp, 0.dp, 48.dp, 56.dp, count, true)
            assertTrue(row.button >= 44.dp && row.primary > row.button)
            assertTrue(row.group <= width.dp)
            if (width >= 212) assertTrue(row.showNav)
            if (!row.showNav) continue
            val nav = when (row.nav) {
                Alignment.CenterStart -> 0.dp
                Alignment.Center -> (width.dp - row.button) / 2
                else -> width.dp - row.button
            }
            val start = when (row.buttons) {
                Alignment.CenterStart -> row.gap
                Alignment.Center -> (width.dp - row.group) / 2
                else -> width.dp - row.group - if (anchor == 2) row.gap else 0.dp
            }
            assertTrue(nav + row.button + row.spacing <= start || start + row.group + row.spacing <= nav)
        }
    }
}
