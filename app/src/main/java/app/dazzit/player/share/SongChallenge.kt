package app.dazzit.player.share

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.screens.IZ_ROUNDS_PER_GAME
import app.dazzit.player.ui.screens.IZ_SNIPPET_STEPS_MS
import app.dazzit.player.ui.screens.IzSession
import app.dazzit.player.ui.screens.isLocalSource
import app.dazzit.player.ui.screens.izGuessKey
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The same songs in the same order, with the sender's rounds to beat. Songs travel as short marks,
 * never as names, so the code does not spoil the answers. Self-reported, like every shared total.
 */
internal class SongChallenge private constructor(val hook: Boolean, val marks: List<String>, val rounds: List<Int>) {
    /** Worked out from the rounds, so a code cannot claim a score its rounds do not earn. */
    val score: Int = rounds.fold(IzSession()) { session, step ->
        session.finish(won = step > 0, stepIndex = step - 1, stepCount = IZ_SNIPPET_STEPS_MS.size)
    }.score
    val solved: Int get() = rounds.count { it > 0 }
    val start: String get() = (if (hook) MatchChallenge.HOOK else MatchChallenge.INTRO).label
    val link: String
        get() = PREFIX + (if (hook) "hook" else "intro") + "/" + rounds.joinToString("") + "/" + marks.joinToString("-")

    /** The listener's own copies in order, or null for each one they do not have. */
    fun find(library: List<LibraryTrack>): List<LibraryTrack?> {
        val wanted = marks.toSet()
        val found = HashMap<String, LibraryTrack>()
        for (track in library) {
            if (found.size == wanted.size) break
            val mark = mark(track.title, track.artist)
            if (mark in wanted) found.putIfAbsent(mark, track)
        }
        return marks.map(found::get)
    }

    companion object {
        private const val PREFIX = "dazzit-music://share/v1/iz/songs/"
        private val markShape = Regex("[0-9a-f]{12}")

        fun mark(title: String, artist: String): String {
            fun key(text: String) = izGuessKey(text).ifEmpty { text.trim().lowercase() }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest((key(title) + "\u0000" + key(artist)).toByteArray())
            return digest.take(6).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }

        fun from(hook: Boolean, songs: List<Pair<String, String>>, rounds: List<Int>): SongChallenge? {
            if (songs.size != rounds.size) return null
            return create(hook, songs.map { (title, artist) -> mark(title, artist) }, rounds)
        }

        private fun create(hook: Boolean, marks: List<String>, rounds: List<Int>): SongChallenge? =
            if (marks.size in 1..IZ_ROUNDS_PER_GAME && marks.size == rounds.size &&
                marks.all(markShape::matches) && rounds.all { it in 0..IZ_SNIPPET_STEPS_MS.size }
            ) SongChallenge(hook, marks, rounds) else null

        fun parse(raw: String): SongChallenge? {
            if (raw.length > 160 || !raw.startsWith(PREFIX)) return null
            val parts = raw.removePrefix(PREFIX).split('/')
            if (parts.size != 3 || parts[1].any { it !in '0'..'9' }) return null
            return create(parts[0] == "hook", parts[2].split('-'), parts[1].map { it - '0' })
                ?.takeIf { it.link == raw }
        }
    }
}

/** Holds an accepted challenge until the quiz lobby starts it. Never saved. */
internal object SongChallengeInbox {
    var pending by mutableStateOf<SongChallenge?>(null)
}

@Composable
internal fun SongChallengePanel(challenge: SongChallenge, onClose: () -> Unit) {
    Text("Iz Dazz It?", style = MaterialTheme.typography.titleLarge)
    Text("${challenge.score} points to beat", style = MaterialTheme.typography.titleMedium)
    Text("${challenge.start}, ${challenge.solved} of ${challenge.rounds.size} solved")
    Text("Hold the mode button on Home to open Iz Dazz It? when ready.")
    HigButton("Accept challenge", {
        SongChallengeInbox.pending = challenge
        onClose()
    })
}

/** Starts only with every song present, so both people hear the same set. */
@Composable
internal fun SongChallengeStart(library: List<LibraryTrack>, onStart: (SongChallenge, List<LibraryTrack>) -> Unit) {
    val challenge = SongChallengeInbox.pending ?: return
    val songs by produceState<List<LibraryTrack?>?>(null, challenge, library) {
        value = null
        value = withContext(Dispatchers.Default) { challenge.find(library.filter { it.isLocalSource() }) }
    }
    val copies = songs ?: return
    val ready = copies.filterNotNull()
    Text("${challenge.score} points to beat")
    if (ready.size == copies.size) {
        HigButton("Start challenge", {
            SongChallengeInbox.pending = null
            onStart(challenge, ready)
        })
    } else Text("You have ${ready.size} of its ${copies.size} songs on this device.")
    HigButton("Remove challenge", { SongChallengeInbox.pending = null }, style = HigButtonStyle.Tinted)
}

/** After a game: how it compares, and a code so someone else can try the same songs. */
@Composable
internal fun SongChallengeRecap(rival: SongChallenge?, mine: SongChallenge?) {
    if (mine == null) return
    if (rival != null) {
        Text(when {
            mine.score > rival.score -> "You won, ${mine.score} to ${rival.score}"
            mine.score < rival.score -> "They won, ${rival.score} to ${mine.score}"
            else -> "A tie at ${mine.score}"
        }, style = MaterialTheme.typography.titleMedium)
    }
    var visible by remember(mine.link) { mutableStateOf(false) }
    HigButton(if (visible) "Hide code" else "Challenge someone", { visible = !visible }, style = HigButtonStyle.Tinted)
    if (visible) {
        Text("Same songs, same order. They need their own copies.")
        OfferQr(mine.link)
    }
}
