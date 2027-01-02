package app.dazzit.player.integrations.widdit

import com.google.firebase.firestore.FirebaseFirestoreException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidditPrivacyTest {
    @Test
    fun displayNameNeverFallsBackToEmail() {
        assertEquals("Listener", resolveWidditDisplayName("", null))
        assertEquals("Listener", resolveWidditDisplayName("   ", "   "))
        assertEquals("Ada", resolveWidditDisplayName("", "  Ada  "))
        assertEquals("DJ", resolveWidditDisplayName("  DJ  ", "Ada"))
    }

    @Test
    fun releaseLogFormatCarriesOnlyClassAndCode() {
        val fsError = FirebaseFirestoreException(
            "PERMISSION_DENIED on widdit_rooms/ABCD1234 uid=secret-uid",
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
        )
        val formattedFs = formatSafeErrorForLog(fsError)
        assertEquals("FirebaseFirestoreException(PERMISSION_DENIED)", formattedFs)
        assertFalse(formattedFs.contains("widdit_rooms"))
        assertFalse(formattedFs.contains("ABCD1234"))
        assertFalse(formattedFs.contains("secret-uid"))

        val generic = IllegalStateException("room=ROOM99 path=/users/u123")
        val formattedGeneric = formatSafeErrorForLog(generic)
        assertEquals("IllegalStateException", formattedGeneric)
        assertFalse(formattedGeneric.contains("ROOM99"))
        assertFalse(formattedGeneric.contains("u123"))
    }
}
