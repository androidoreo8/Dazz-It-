package app.dazzit.player.net

import app.dazzit.player.hardware.StreamDownloadManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL

class CancellableHttpTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun stoppingEndsABlockedReadAndRejectsTheRetry() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val url = URL("http://127.0.0.1:${server.localPort}/song")
            val retry = CompletableDeferred<Throwable?>()
            val job = async(Dispatchers.IO) {
                withCancellableHttp {
                    fun read() = openHttp(url).apply { connectTimeout = 5_000; readTimeout = 60_000 }.responseCode
                    runCatching { read() }
                    retry.complete(runCatching { read() }.exceptionOrNull())
                }
            }
            // The peer accepts and stays silent, so only cancellation can end the read.
            val peer = withContext(Dispatchers.IO) { server.accept() }
            withTimeout(10_000) { job.cancelAndJoin() }
            assertTrue(withTimeout(10_000) { retry.await() } is CancellationException)
            peer.close()
        }
    }

    @Test
    fun callersOutsideTheBlockKeepTheirOwnConnection() = runBlocking {
        val url = URL("http://127.0.0.1:9/song")
        assertFalse(openHttp(url) is OkHttpUrlConnection)
        withCancellableHttp { assertTrue(openHttp(url) is OkHttpUrlConnection) }
        assertFalse(openHttp(url) is OkHttpUrlConnection)
    }

    @Test
    fun anUnfinishedDownloadLeavesNoFile() {
        assertThrows(IOException::class.java) {
            runBlocking {
                with(StreamDownloadManager) {
                    withDownloadFile(folder.root, "part") { file ->
                        file.writeText("half")
                        throw IOException("stopped")
                    }
                }
            }
        }
        assertEquals(0, folder.root.list()!!.size)
    }
}
