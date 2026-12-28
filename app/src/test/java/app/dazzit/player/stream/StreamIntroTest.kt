package app.dazzit.player.stream

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class StreamIntroTest {
    @Test fun earlierOfQuarterRemainingAndThirtyFiveSeconds() {
        assertFalse(streamCueDue(0, 0))
        assertFalse(streamCueDue(144999, 200000))
        assertTrue(streamCueDue(150000, 200000))
        assertFalse(streamCueDue(64999, 100000))
        assertTrue(streamCueDue(65000, 100000))
        assertFalse(streamCueDue(100000, 100000))
    }

    @Test fun warmedBlocksAreReadableWithoutRefetching() {
        val file = File.createTempFile("intro", ".audio")
        val bytes = ByteArray(8 * BLOCK) { (it / BLOCK).toByte() }
        val calls = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        try {
            ReadAhead(file, bytes.size + 5L, BufferWindow(CacheMode.AHEAD, 128, 5), bytes,
                { start, count -> calls.add(start); ByteArray(count) { 9 } }, {}).use { reader ->
                val result = ByteArray(1)
                for (block in 0 until 8) {
                    assertEquals(1, reader.read(block * BLOCK.toLong(), result, 0, 1))
                    assertEquals(block, result[0].toInt())
                }
                assertEquals(1, reader.read(bytes.size.toLong(), result, 0, 1))
                assertEquals(9, result[0].toInt())
                assertEquals(listOf(bytes.size.toLong()), calls.toList())
            }
        } finally { file.delete() }
    }
}
