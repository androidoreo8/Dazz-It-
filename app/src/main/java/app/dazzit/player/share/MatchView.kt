package app.dazzit.player.share

import app.dazzit.player.ui.screens.IZ_ROUNDS_PER_GAME
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val invite = Regex("[A-HJ-NP-Z2-9]{8}")
private val identifier = Regex("[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}")

internal fun validInvite(code: String) = code.matches(invite)

internal enum class MatchEntry(val action: String) { Invite("create"), Random("find"), Join("join") }

internal fun enterMatch(entry: MatchEntry, code: String = ""): String = buildJsonObject {
    put("v", 2)
    put("action", entry.action)
    if (entry == MatchEntry.Join) {
        require(validInvite(code))
        put("code", code)
    }
}.toString()

/** Only the server can advance a round, confirm a choice or supply a score. */
@Serializable
internal data class MatchView(
    val v: Int,
    val code: String,
    val room: String,
    val state: String,
    val turn: Int,
    val remaining: Long,
    val nonce: String? = null,
    val clue: String? = null,
    val choices: List<String> = emptyList(),
    val answered: Boolean = false,
    val mine: Int? = null,
    val theirs: Int? = null,
) {
    val done get() = state == "finished" || state == "closed"

    fun status() = command("status")
    fun leave() = command("leave")

    fun answer(choice: Int): String? =
        if (state == "active" && !answered && choice in choices.indices) command("answer", choice) else null

    private fun command(action: String, choice: Int? = null) = buildJsonObject {
        put("v", 2)
        put("action", action)
        put("code", code)
        put("room", room)
        if (choice != null) {
            put("turn", turn)
            put("nonce", requireNotNull(nonce))
            put("choice", choice)
        }
    }.toString()

    companion object {
        fun read(body: String, previous: MatchView? = null): MatchView {
            val next = Json.decodeFromString(serializer(), body)
            with(next) {
                require(v == 2 && validInvite(code) && room.matches(identifier))
                require(remaining in 0L..120_000L && turn in 0..IZ_ROUNDS_PER_GAME)
                if (previous != null) {
                    require(!previous.done && code == previous.code && room == previous.room && turn >= previous.turn)
                    if (previous.state == "active") {
                        require(state != "waiting")
                        if (state == "active" && turn == previous.turn) {
                            require(nonce == previous.nonce && clue == previous.clue && choices == previous.choices)
                            require(!previous.answered || answered)
                        }
                    }
                }
                if (state != "finished") require(mine == null && theirs == null)
                if (state != "active") require(nonce == null && clue == null && choices.isEmpty() && !answered)
                when (state) {
                    "waiting" -> require(turn == 0)
                    "active" -> {
                        require(turn < IZ_ROUNDS_PER_GAME && remaining <= 15_000)
                        require(nonce != null && nonce.matches(identifier) && !clue.isNullOrBlank() && clue.length <= 128)
                        require(choices.size == 4 && choices.distinct().size == 4)
                        require(choices.all { it.isNotBlank() && it.length <= 48 })
                    }
                    "finished" -> require(turn == IZ_ROUNDS_PER_GAME && mine != null && theirs != null &&
                        mine in 0..375 && theirs in 0..375)
                    "closed" -> Unit
                    else -> error("Invalid match")
                }
            }
            return next
        }
    }
}
