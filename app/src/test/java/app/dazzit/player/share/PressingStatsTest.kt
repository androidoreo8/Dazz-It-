package app.dazzit.player.share

import app.dazzit.player.data.JournalRange
import org.junit.Test

class PressingStatsTest {
    @Test fun onlySelectedRangeAndCoarseTotals() {
        for (range in JournalRange.entries) {
            val encoded = checkNotNull(PressingStats.from(range, 4, 179999)).link
            check(encoded == "dazzit-music://share/v1/pressing/${range.name}/4/2")
            check(PressingStats.parse(encoded)?.link == encoded)
        }
        check(PressingStats.from(JournalRange.ALL, 0, 0) == null)
        check(PressingStats.from(JournalRange.ALL, 1, 0)?.duration == "Time unavailable")
        check(PressingStats.from(JournalRange.ALL, 0, 1)?.duration == "Under one minute")
    }

    @Test fun malformedAndExtendedLinksFailClosed() {
        val prefix = "dazzit-music://share/v1/pressing/"
        for (suffix in listOf("ALL/0/-", "ALL/-2/3", "ALL/1/-3", "ALL/+1/3", "ALL/1/02",
            "ALL/1/2/extra", "ALL/1/2?name=x", "OTHER/1/3", "ALL/1/9999999999999999999")) {
            check(PressingStats.parse(prefix + suffix) == null)
        }
    }
}
