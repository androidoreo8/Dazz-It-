package app.dazzit.player.share

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.dazzit.player.integrations.widdit.findActivity
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.screens.IZ_ROUNDS_PER_GAME
import com.google.firebase.auth.FirebaseAuth

@Composable
internal fun OnlineLobby(start: (MatchEntry, String) -> Unit, back: () -> Unit) {
    Text("Dazz Off!", style = HigType.title2)
    val signedIn = remember { runCatching { FirebaseAuth.getInstance().currentUser != null }.getOrDefault(false) }
    if (signedIn) {
        Text("Guess five songs from clues in 15 seconds each.")
        Text("Each hit earns 25 points times your streak.", style = HigType.footnote)
        HigButton("Find a player", { start(MatchEntry.Random, "") })
        HigButton("Invite a friend", { start(MatchEntry.Invite, "") }, style = HigButtonStyle.Tinted)
        var code by remember { mutableStateOf("") }
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filterNot(Char::isWhitespace).uppercase() },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Invite code") },
            singleLine = true,
        )
        HigButton("Join", { start(MatchEntry.Join, code) }, enabled = validInvite(code),
            style = HigButtonStyle.Tinted)
    } else {
        Text("Sign in through Widdit first.")
    }
    HigButton("Back", back, style = HigButtonStyle.Plain)
}

@Composable
internal fun OnlineRound(match: OnlineMatch, scroll: ScrollState, close: () -> Unit) {
    val activity = LocalContext.current.findActivity()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(match, lifecycle) {
        match.play(lifecycle) { activity?.isChangingConfigurations == true }
    }
    val view = match.view
    val problem = match.message
    LaunchedEffect(view?.state, view?.turn, problem) { scroll.scrollTo(0) }
    val announcement = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when {
        problem != null -> Text(problem, announcement)
        view == null -> Text("Connecting…", announcement)
        view.state == "waiting" -> {
            if (match.entry == MatchEntry.Invite) {
                Text("Share this code with a friend")
                Text(view.code.chunked(4).joinToString(" "), style = HigType.title1)
            } else {
                Text("Finding a player…")
            }
            Text("Time left  ${(view.remaining + 999) / 1000}s", style = HigType.footnote)
        }
        view.state == "active" -> key(view.nonce) {
            Text("Round ${view.turn + 1} of $IZ_ROUNDS_PER_GAME", style = HigType.headline)
            Text(view.clue.orEmpty(), announcement, style = HigType.body)
            when {
                view.answered -> Text("Answer locked")
                match.pending -> Text("Sending answer…")
                else -> Text("${(view.remaining + 999) / 1000} seconds left")
            }
            val enabled = !view.answered && !match.pending && !match.reconnecting
            HigListSection {
                view.choices.forEachIndexed { index, title ->
                    HigListRow(
                        title = title,
                        showDivider = index != view.choices.lastIndex,
                        onClick = if (enabled) ({ match.pick(view, index) }) else null,
                    )
                }
            }
        }
        view.state == "finished" -> {
            val mine = requireNotNull(view.mine)
            val theirs = requireNotNull(view.theirs)
            val result = when {
                mine > theirs -> "You won"
                mine < theirs -> "Opponent won"
                else -> "Draw"
            }
            Text(result, announcement, style = HigType.title1)
            HigListSection {
                HigListRow("You", trailing = { Text("$mine", style = HigType.headline) })
                HigListRow("Opponent", trailing = { Text("$theirs", style = HigType.headline) }, showDivider = false)
            }
        }
        else -> Text("Match ended without a score.", announcement)
    }
    if (match.reconnecting && problem == null) Text("Reconnecting…", announcement)
    if (view?.done == true || problem != null) {
        HigButton("Done", close)
    } else {
        HigButton("Leave", close, style = HigButtonStyle.Tinted, destructive = true)
    }
}
