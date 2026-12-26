package app.dazzit.player

import app.dazzit.player.ui.screens.izMatchesTitle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IzGuessTest {
    @Test fun keepsUnicodeAndShortTitles() {
        assertTrue(izMatchesTitle("\u591c", "\u591c", "artist"))
        assertTrue(izMatchesTitle("A", "\uff21", "artist"))
        assertFalse(izMatchesTitle("\u304b", "\u304c", "artist"))
        assertFalse(izMatchesTitle("", "\u591c", "artist"))
    }

    @Test fun toleratesCreditsAndArtistButNotFragments() {
        assertTrue(izMatchesTitle("Cafe", "Caf\u00e9 (feat. A)", "B"))
        assertTrue(izMatchesTitle("B - Two Words", "Two Words", "B"))
        assertTrue(izMatchesTitle("Two Words - B", "Two Words", "B"))
        assertFalse(izMatchesTitle("Words", "Two Words", "B"))
        assertFalse(izMatchesTitle("Two Words Apart", "Two Words", "B"))
        assertFalse(izMatchesTitle("Ghost", "Ghost (Rock version)", "muque"))
    }

    @Test fun normalizesMultilingualMarksApostrophesAndInvisibleChars() {
        assertTrue(izMatchesTitle("tieng viet", "ti\u1ebfng vi\u1ec7t", "artist"))
        assertTrue(izMatchesTitle("tinh yeu", "t\u00ecnh y\u00eau", "artist"))
        assertTrue(izMatchesTitle("\uff76\uff9e", "\u30ac", "artist"))
        assertFalse(izMatchesTitle("\uff76", "\u30ac", "artist"))
        assertTrue(izMatchesTitle("\u30cf\u309a", "\u30d1", "artist"))
        assertFalse(izMatchesTitle("\u30cf", "\u30d1", "artist"))
        assertTrue(izMatchesTitle("\uc0ac\ub791", "\u1109\u1161\u1105\u1161\u11bc", "artist"))
        assertTrue(izMatchesTitle("Istanbul", "\u0130stanbul", "artist"))
        assertFalse(izMatchesTitle("\u0438", "\u0439", "artist"))
        assertTrue(izMatchesTitle("Don't", "Don\u2019t", "artist"))
        assertTrue(izMatchesTitle("Don't", "Don\u2018t", "artist"))
        assertTrue(izMatchesTitle("Don't", "Don\u02bct", "artist"))
        assertTrue(izMatchesTitle("Dont", "Don\u02bct", "artist"))
        assertTrue(izMatchesTitle("Love", "\ufeffLo\u200bve\u2060", "artist"))
        assertTrue(izMatchesTitle("Remix", "Re\u00admix", "artist"))
        assertTrue(izMatchesTitle("Cafe", "Cafe\u200b\u0301", "artist"))
        assertTrue(izMatchesTitle("\u541b\u306e\u540d\u306f", "\u300c\u541b\u306e\u540d\u306f\u3002\u300d", "RADWIMPS"))
        assertTrue(izMatchesTitle("Cafe", "\uff23\uff41\uff46\u00e9\uff08\uff46\uff45\uff41\uff54\uff0e\u3000\uff21\uff09", "artist"))
    }

    @Test fun handlesCreditVariantsAndPreservesEditions() {
        assertTrue(izMatchesTitle("Track", "Track (2024 Remaster)", "artist"))
        assertTrue(izMatchesTitle("Track", "Track [2011 Remastered]", "artist"))
        assertTrue(izMatchesTitle("Track", "Track (featuring Guest)", "artist"))
        assertTrue(izMatchesTitle("Track", "Track (ft. Guest)", "artist"))
        assertTrue(izMatchesTitle("Track", "Track (Live at Budokan)", "artist"))
        assertFalse(izMatchesTitle("Track", "Track (2024 Version)", "artist"))
        assertFalse(izMatchesTitle("Track", "Track (Acoustic version)", "artist"))
        assertFalse(izMatchesTitle("Live", "Live (feature film)", "artist"))
        assertTrue(izMatchesTitle("Live", "(Live)", "artist"))
    }

    @Test fun matchesPunctuationOnlyTitlesStrictlyAndRejectsBlank() {
        assertTrue(izMatchesTitle("???", "???", "artist"))
        assertTrue(izMatchesTitle("\uff1f\uff1f\uff1f", "???", "artist"))
        assertFalse(izMatchesTitle("!!!", "???", "artist"))
        assertFalse(izMatchesTitle("   ", "   ", "artist"))
        assertFalse(izMatchesTitle("\u200b", "\u200b", "artist"))
        assertFalse(izMatchesTitle("artist", "Two Words", "artist"))
    }
}
