package app.dazzit.player.share

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.withStarted
import app.dazzit.player.BuildConfig
import app.dazzit.player.net.SecureDns
import com.google.firebase.auth.FirebaseAuth
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private val matchHttp by lazy {
    OkHttpClient.Builder()
        .dns(SecureDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()
}

private class MatchProblem(val label: String) : Exception()

/** Owned by the open sheet across rotation. No credentials in view state or saved state. */
internal class OnlineMatch(val entry: MatchEntry, private val code: String) {
    var view by mutableStateOf<MatchView?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    private var queued by mutableStateOf<String?>(null)
    val pending get() = queued != null
    var reconnecting by mutableStateOf(false)
        private set
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val account = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()

    fun pick(shown: MatchView, index: Int) {
        val current = view ?: return
        // A poll can update the countdown between pointer down and release.
        if (shown.nonce != current.nonce || pending || reconnecting) return
        val answer = current.answer(index) ?: return
        queued = answer
        wake.trySend(Unit)
    }

    suspend fun play(lifecycle: Lifecycle, rotating: () -> Boolean) {
        var lastContact = SystemClock.elapsedRealtime()
        var retryJoin = entry == MatchEntry.Join
        try {
            if (account == null) throw MatchProblem("Sign in through Widdit first.")
            var command = view?.status() ?: enterMatch(entry, code)
            while (view?.done != true && message == null) {
                lifecycle.withStarted { }
                val previous = view
                val sendingChoice = command == queued
                val next = try {
                    request(command, previous)
                } catch (_: IOException) {
                    // The server can return the same guest seat if the first reply was lost.
                    if (previous == null && retryJoin) {
                        retryJoin = false
                        reconnecting = true
                        delay(1_000)
                        continue
                    }
                    if (previous == null || SystemClock.elapsedRealtime() - lastContact >= 20_000) {
                        throw MatchProblem("Connection lost.")
                    }
                    // A lost answer acknowledgement is ambiguous. Ask before accepting a new tap.
                    reconnecting = true
                    if (sendingChoice) queued = null
                    delay(1_000)
                    command = previous.status()
                    continue
                }
                lastContact = SystemClock.elapsedRealtime()
                reconnecting = false
                if (sendingChoice) queued = null
                if (next == null) {
                    // The deadline or another device beat this answer.
                    command = requireNotNull(previous).status()
                    continue
                }
                view = next
                if (next.done) break
                if (next.turn != previous?.turn || next.answered) queued = null
                if (!pending) withTimeoutOrNull(1_200) { wake.receive() }
                command = queued ?: next.status()
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (problem: MatchProblem) {
            message = problem.label
        } catch (_: Exception) {
            message = "Couldn’t open the match."
        } finally {
            val last = view
            if (!rotating() && last != null && !last.done) {
                withContext(NonCancellable) {
                    // If the network is gone the server closes the seat after the grace period.
                    runCatching { withTimeoutOrNull(6_000) { request(last.leave(), last) } }
                }
            }
        }
    }

    private suspend fun request(command: String, previous: MatchView?): MatchView? {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null || user.uid != account) throw MatchProblem("Sign in through Widdit first.")
        val token = user.getIdToken(false).await().token ?: throw MatchProblem("Sign in through Widdit first.")
        return withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(BuildConfig.DAZZ_OFF_ORIGIN + "/match")
                .header("Authorization", "Bearer $token")
                .post(command.toByteArray().toRequestBody("application/json".toMediaType()))
                .build()
            matchHttp.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val source = requireNotNull(response.body).source()
                        require(!source.request(4097L))
                        MatchView.read(source.readUtf8(), previous).also {
                            if (entry == MatchEntry.Join) require(it.code == code)
                        }
                    }
                    401 -> throw MatchProblem("Sign in again through Widdit.")
                    409 -> if (previous != null && command != previous.status()) null
                        else throw MatchProblem("Match unavailable.")
                    410 -> throw MatchProblem("Match expired.")
                    429 -> throw MatchProblem("Try again in a minute.")
                    in 500..599 -> throw IOException()
                    else -> throw MatchProblem("Match unavailable.")
                }
            }
        }
    }
}
