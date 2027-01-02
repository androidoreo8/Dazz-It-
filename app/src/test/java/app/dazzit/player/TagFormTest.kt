package app.dazzit.player

import app.dazzit.player.core.FileNaming
import app.dazzit.player.core.SharedTag
import app.dazzit.player.core.TagField
import app.dazzit.player.core.changedTags
import app.dazzit.player.core.cleanTagInput
import app.dazzit.player.core.fileNameFor
import app.dazzit.player.core.sharedTags
import app.dazzit.player.core.tagEditOf
import app.dazzit.player.hardware.numbering
import app.dazzit.player.hardware.tagYear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagFormTest {
    private val album = listOf(
        mapOf(TagField.TITLE to "One", TagField.ALBUM to "Blue", TagField.YEAR to "1999", TagField.GENRE to "Jazz"),
        mapOf(TagField.TITLE to "Two", TagField.ALBUM to "Blue", TagField.YEAR to "2001", TagField.GENRE to "Jazz"),
    )

    @Test
    fun aGroupShowsWhatItsSongsShare() {
        val shared = sharedTags(album)
        assertEquals(SharedTag("Blue"), shared[TagField.ALBUM])
        assertEquals(SharedTag(mixed = true), shared[TagField.YEAR])
        assertEquals(SharedTag(), shared[TagField.COMMENT])
    }

    @Test
    fun onlyRealChangesAreWritten() {
        val shared = sharedTags(album)
        val untouched = shared.mapValues { it.value.value }
        assertTrue(changedTags(shared, untouched).isEmpty())
        assertTrue(tagEditOf(changedTags(shared, untouched)).isEmpty)

        val typed = untouched + mapOf(TagField.YEAR to "2002", TagField.GENRE to "", TagField.ALBUM to " ")
        val changes = changedTags(shared, typed)
        // A mixed field takes the new value, an emptied one is removed, and an album name can't be wiped.
        assertEquals(mapOf(TagField.GENRE to "", TagField.YEAR to "2002"), changes)
        val edit = tagEditOf(changes)
        assertEquals("2002", edit.year)
        assertEquals("", edit.genre)
        assertNull(edit.album)
        assertNull(edit.title)
    }

    @Test
    fun emptyNumbersRemoveAndTypedNumbersAreClean() {
        val before = mapOf(TagField.TRACK to SharedTag("3"), TagField.DISC to SharedTag("1"))
        val edit = tagEditOf(changedTags(before, mapOf(TagField.TRACK to "", TagField.DISC to "2")))
        assertEquals(0, edit.track)
        assertEquals(2, edit.disc)
        assertNull(edit.trackTotal)
        assertEquals("12", cleanTagInput(TagField.TRACK, "1a2"))
        assertEquals("2004-05-01", cleanTagInput(TagField.YEAR, "2004-05-01 x"))
    }

    @Test
    fun fileNamesAreSafeAndKeepTheirType() {
        val tags = mapOf(TagField.TITLE to "What? / Why", TagField.ARTIST to "AC/DC", TagField.TRACK to "4")
        assertEquals("04 What_ _ Why.flac", fileNameFor(FileNaming.TRACK_TITLE, tags, "old.flac"))
        assertEquals("AC_DC - What_ _ Why.mp3", fileNameFor(FileNaming.ARTIST_TITLE, tags, "a.b.mp3"))
        assertNull(fileNameFor(FileNaming.KEEP, tags, "old.flac"))
        assertNull(fileNameFor(FileNaming.TITLE, mapOf(TagField.TITLE to " "), "old.flac"))
        assertNull(fileNameFor(FileNaming.TITLE, mapOf(TagField.TITLE to "old"), "old.flac"))
        val long = fileNameFor(FileNaming.TITLE, mapOf(TagField.TITLE to "夜".repeat(200)), "x.m4a")!!
        assertTrue(long.toByteArray().size <= 205)
    }

    @Test
    fun androidsOwnTagFormatsAreUnderstood() {
        assertEquals("3" to "12", numbering("3/12"))
        assertEquals("7" to "", numbering("7"))
        assertEquals("" to "", numbering("0/0"))
        assertEquals("2004", tagYear("", "20040101T000000.000Z"))
        assertEquals("", tagYear("", "19040101T000000.000Z"))
        assertEquals("1987", tagYear("1987", ""))
    }

    @Test fun mixedGenresSurviveBulkEditsUnlessExplicitlyChanged() {
        val original = sharedTags(listOf(mapOf(TagField.GENRE to "Grid"), mapOf(TagField.GENRE to "Tile")))
        val fields = mapOf(TagField.GENRE to "", TagField.ALBUM to "Shapes")
        check(tagEditOf(changedTags(original, fields)).genre == null)
        val edited = fields + (TagField.GENRE to "Grid; Tile")
        check(tagEditOf(changedTags(original, edited)).genre == "Grid; Tile")
    }
}
