package app.dazzit.player

import app.dazzit.player.hardware.TagWriteResult
import app.dazzit.player.ui.BatchWrites
import org.junit.Assert.*
import org.junit.Test

class BatchWritesTest {
    @Test fun failedOrUnconfirmedEditsDoNotCount() {
        val writes = BatchWrites()
        val denied = TagWriteResult(false, needsPermission = true, message = "")
        assertFalse(writes.record("track.mp3", denied, true, true, true))
        assertFalse(writes.record("other.mp3", denied.copy(needsPermission = false, recoveryPath = "/copy.bak")))
        assertFalse(writes.record("missing", TagWriteResult(true, message = ""), sidecar = true))
        val summary = writes.summary(0)
        assertTrue(summary.contains("track.mp3 — Allow file edits"))
        assertTrue(summary.contains("other.mp3 — Restore the original from /copy.bak"))
        assertTrue(summary.contains("0 lyrics · 0 covers · 0 tags"))
        assertTrue(writes.record("ok", TagWriteResult(true, writtenEmbedded = true, message = ""), true, true))
        assertTrue(writes.record("ok", TagWriteResult(true, writtenSidecarUri = "file:///a.lrc", message = ""), sidecar = true))
        assertTrue(writes.summary(0).contains("1 lyrics · 1 covers · 1 tags"))
    }
}
