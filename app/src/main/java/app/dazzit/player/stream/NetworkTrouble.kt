package app.dazzit.player.stream

import android.content.Context
import android.net.ConnectivityManager
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

private val busyServer = Regex("""HTTP (?:408|429|5\d\d)""")

/** A later empty search or bad candidate cannot disprove an earlier timeout. */
internal class MatchFailures {
    var connectionFailed = false
        private set

    fun record(error: Throwable) {
        if (error is kotlin.coroutines.cancellation.CancellationException) throw error
        if (isConnectionTrouble(error)) connectionFailed = true
    }
}

/** True when a song may still exist and only the connection or the server failed. */
internal fun isConnectionTrouble(error: Throwable): Boolean =
    generateSequence(error) { it.cause }.take(8).any {
        it is UnknownHostException || it is InterruptedIOException || it is SocketException || it is SSLException ||
            busyServer.containsMatchIn(it.message.orEmpty())
    }

internal fun isOffline(context: Context): Boolean =
    context.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null
