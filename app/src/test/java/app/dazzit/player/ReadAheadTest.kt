package app.dazzit.player

import app.dazzit.player.stream.*
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class ReadAheadTest {
    @Test fun networkSpeedControlsWindow() {
        assertEquals(CacheMode.AUTO, StreamSettings().mode)
        assertEquals(DEFAULT_STREAM_BUFFER_SECONDS, StreamSettings().bufferSeconds)
        val auto = BufferWindow(CacheMode.AUTO, 128)
        auto.sample(64000, 500)
        assertEquals(15, auto.seconds)
        auto.sample(64000, 2000)
        assertEquals(30, auto.seconds)
        auto.sample(64000, 4000)
        assertEquals(60, auto.seconds)
        val fixedDefault = BufferWindow(CacheMode.AHEAD, 128)
        fixedDefault.sample(64000, 4000)
        assertEquals(15, fixedDefault.seconds)
        val fixedCustom = BufferWindow(CacheMode.AHEAD, 128, targetBufferSeconds = 30)
        fixedCustom.sample(64000, 4000)
        assertEquals(30, fixedCustom.seconds)
    }

    @Test(timeout = 5000) fun seekAndComplete() {
        val file = File.createTempFile("song", ".test")
        val data = ByteArray(12 * BLOCK + 13) { (it % 197).toByte() }
        val complete = CountDownLatch(1)
        val reader = ReadAhead(file, data.size.toLong(), BufferWindow(CacheMode.AHEAD, 32),
            data.copyOf(BLOCK), { pos, n -> data.copyOfRange(pos.toInt(), pos.toInt() + n) }, {})
        try {
            reader.commitWhenComplete { complete.countDown() }
            val bytes = ByteArray(BLOCK)
            assertEquals(13, reader.read(12L * BLOCK, bytes, 0, BLOCK))
            assertEquals(1L, complete.count)
            for (i in 0 until 12) {
                assertEquals(BLOCK, reader.read(i.toLong() * BLOCK, bytes, 0, BLOCK))
                assertArrayEquals(data.copyOfRange(i * BLOCK, (i + 1) * BLOCK), bytes)
            }
            assertEquals(-1, reader.read(data.size.toLong(), bytes, 0, BLOCK))
            assertTrue(complete.await(2, TimeUnit.SECONDS))
            assertArrayEquals(data, file.readBytes())
        } finally { reader.close(); file.delete() }
    }

    @Test(timeout = 5000) fun explicitRangeRefusalIsNotRetried() {
        val file = File.createTempFile("song", ".test")
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val reader = ReadAhead(file, BLOCK * 2L, BufferWindow(CacheMode.AUTO, 128),
            ByteArray(BLOCK), { _, _ ->
                calls.incrementAndGet()
                throw YouTubeAccessDenied(403, usedSavedSession = false)
            }, {})
        try {
            assertTrue(runCatching {
                reader.commitWhenComplete { fail("Refused song must not publish") }
                reader.read(BLOCK.toLong(), ByteArray(1), 0, 1)
            }.exceptionOrNull() is IOException)
            assertEquals(1, calls.get())
        } finally { reader.close(); file.delete() }
    }

    @Test(timeout = 5000) fun shortRangeDoesNotPublish() {
        val file = File.createTempFile("song", ".test")
        val reader = ReadAhead(file, BLOCK * 2L, BufferWindow(CacheMode.AUTO, 128),
            ByteArray(BLOCK), { _, _ -> ByteArray(1) }, {})
        try {
            assertTrue(runCatching {
                reader.commitWhenComplete { fail("Incomplete song") }
                reader.read(BLOCK.toLong(), ByteArray(1), 0, 1)
            }.exceptionOrNull() is IOException)
        } finally { reader.close(); file.delete() }
    }
}
