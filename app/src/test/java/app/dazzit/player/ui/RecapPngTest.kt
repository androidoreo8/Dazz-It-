package app.dazzit.player.ui

import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class RecapPngTest {
    @Test fun incompleteImagesNeverPublishAndAreDiscarded() {
        for (fault in listOf("open", "encode", "write", "close", "publish", "ok")) {
            var closed = false
            var discarded = false
            var published = false
            val ok = writeRecapPng(
                open = {
                    if (fault == "open") null else object : ByteArrayOutputStream() {
                        override fun close() {
                            if (fault == "close") throw IOException()
                            closed = true
                        }
                    }
                },
                encode = {
                    if (fault == "write") throw IOException()
                    it.write(byteArrayOf(1, 2, 3))
                    fault != "encode"
                },
                publish = { published = closed; fault != "publish" },
                discard = { discarded = true },
            )
            assertEquals(fault, fault == "ok", ok)
            assertEquals(fault, !ok, discarded)
            assertEquals(fault, fault == "publish" || ok, published)
        }
    }
}
