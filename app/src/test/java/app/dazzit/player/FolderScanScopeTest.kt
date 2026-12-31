package app.dazzit.player

import app.dazzit.player.hardware.FolderScanScope
import org.junit.Assert.*
import org.junit.Test

class FolderScanScopeTest {
    @Test fun literalDescendantsOnly() {
        val root = """/storage/ABCD-1234/Music/50%_\A"""
        assertEquals("""/storage/ABCD-1234/Music/50\%\_\\A/%""", FolderScanScope.like(root))
        assertTrue(FolderScanScope.contains(root, "$root/album/file"))
        for (outside in listOf(null, root, "$root-old/a", "$root/../other", "$root/./file",
            "$root//file", "/storage/ABCD-1234/Music/sibling", root.lowercase() + "/file")) {
            assertFalse(FolderScanScope.contains(root, outside))
        }
    }

    @Test fun treeAndDocumentCannotWidenScope() {
        val parent = "primary:Music"
        val child = "$parent/Jazz"
        assertEquals(child, FolderScanScope.document(parent, child, true))
        assertEquals(child, FolderScanScope.document(child, null, true))
        assertEquals(child, FolderScanScope.document("primary:", child, true))
        for (wrong in listOf(parent, "primary:Music/Jazz2", "$child/../Other", "ABCD-1234:Music")) {
            assertNull(FolderScanScope.document(child, wrong, true))
        }
        assertEquals("opaque-child", FolderScanScope.document("opaque-root", "opaque-child", false))
    }
}
