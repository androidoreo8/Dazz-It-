package app.dazzit.player.ui.screens

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MixtapeTest {
    private fun song(i: Int, artist: String = "Artist $i") =
        LibraryTrack("s$i", "Song $i", artist, "Album $i", LocalCodec.FLAC, AudioFormat(44_100, 16, 2), 1000L, 900, addedAtMs = i.toLong())

    private val library = List(40) { song(it) }
    private val plays = (0..9).associate { "s$it" to 8 } + (10..19).associate { "s$it" to 1 }

    private fun fill(
        old: List<LibraryTrack> = emptyList(), hold: Set<String> = emptySet(), passed: Set<String> = emptySet(),
        mood: TapeMood = TapeMood.Mix, from: List<LibraryTrack> = library,
    ) = fillTape(old, hold, passed, mood, from, plays, emptySet()) { it.first() }

    @Test fun aMixBlendsFavouritesWithSongsThatRarelyPlay() {
        val tape = fill()
        assertEquals(10, tape.distinctBy { it.id }.size)
        val counts = tape.map { plays[it.id] ?: 0 }
        assertTrue(counts.count { it >= 3 } in 3..5)
        assertTrue(counts.count { it == 0 } >= 3)
    }

    @Test fun keptSongsStayInPlaceAndSwappedOnesDoNotReturn() {
        val first = fill()
        val hold = setOf(first[2].id, first[7].id)
        val next = fill(first, hold, first.map { it.id }.toSet())
        assertEquals(first[2], next[2])
        assertEquals(first[7], next[7])
        assertEquals(hold, next.map { it.id }.toSet() intersect first.map { it.id }.toSet())
    }

    @Test fun oneArtistCannotFillTheTapeWhileOthersAreLeft() {
        val crowd = List(30) { song(it, "Same") } + List(12) { song(100 + it) }
        assertEquals(2, fill(from = crowd).count { it.artist == "Same" })
        assertEquals(10, fill(from = crowd.take(30)).size)
    }

    @Test fun changingTheCatalogDropsUnavailablePinsButKeepsOthersAcrossMoods() {
        val before = library.take(10)
        val after = fill(before, setOf("s0", "s1"), mood = TapeMood.Unheard, from = library.drop(1))
        assertEquals(before[1], after[1])
        assertTrue(after.none { it.id == "s0" })
        assertTrue(after.filterNot { it.id == "s1" }.all { it.id !in plays })
    }

    @Test fun moodsReadOnlyPlaysLikesAndDates() {
        assertTrue(fill(mood = TapeMood.Unheard).all { it.id !in plays })
        assertTrue(fill(mood = TapeMood.Familiar).all { plays.getValue(it.id) >= 3 })
        assertEquals("s39", fill(mood = TapeMood.Recent).first().id)
    }

    @Test fun aSmallLibraryMakesAShortTapeWithoutRepeats() {
        assertEquals(3, fill(from = library.take(3), passed = setOf("s0", "s1", "s2")).distinct().size)
        assertEquals(emptyList<LibraryTrack>(), fill(from = emptyList()))
    }

    @Test fun tapesAreNamedAfterTheMoment() {
        assertEquals("Friday Night", tapeName(LocalDateTime.of(2027, 1, 2, 1, 0), emptySet()))
        assertEquals("Saturday Morning 3", tapeName(LocalDateTime.of(2027, 1, 2, 9, 0), setOf("Saturday Morning", "Saturday Morning 2")))
    }
}
