package app.dazzit.player.share

import org.junit.Test

class MatchViewTest {
    private val room = "fa7e2a78-7826-4df5-b653-25047ca0be56"
    private val nonce = "ea7e2a78-7826-4df5-b653-25047ca0be56"
    private val base = "\"code\":\"ABCDEF23\",\"room\":\"$room\""
    private val waiting = """{"v":2,$base,"state":"waiting","turn":0,"remaining":9000}"""
    private val active = """{"v":2,$base,"state":"active","turn":0,"remaining":8000,"nonce":"$nonce","clue":"Which song?","choices":["A","B","C","D"],"answered":false}"""
    private val result = """{"v":2,$base,"state":"finished","turn":5,"remaining":60000,"mine":375,"theirs":0}"""

    @Test fun canonicalCommandsCarryOnlyAnInviteOrOneBoundChoice() {
        check(enterMatch(MatchEntry.Random) == """{"v":2,"action":"find"}""")
        check(enterMatch(MatchEntry.Invite) == """{"v":2,"action":"create"}""")
        check(enterMatch(MatchEntry.Join, "ABCDEF23") == """{"v":2,"action":"join","code":"ABCDEF23"}""")
        for (bad in listOf("", "ABCDEFG0", "ABCD EF23", "abcdefgh", "ABCDEF23X")) {
            check(runCatching { enterMatch(MatchEntry.Join, bad) }.isFailure)
        }
        val view = MatchView.read(active)
        check(view.answer(2) == """{"v":2,"action":"answer",$base,"turn":0,"nonce":"$nonce","choice":2}""")
        check(view.answer(-1) == null && view.answer(4) == null)
        check(view.status() == """{"v":2,"action":"status",$base}""")
        check(view.leave() == """{"v":2,"action":"leave",$base}""")
    }

    @Test fun reconnectKeepsLockedAnswersAndCanSkipToTheServerResult() {
        val start = MatchView.read(waiting)
        check(start.answer(0) == null)
        val first = MatchView.read(active, start)
        val locked = MatchView.read(active.replace("false", "true"), first)
        check(locked.answer(0) == null)
        check(runCatching { MatchView.read(active, locked) }.isFailure)
        val end = MatchView.read(result, locked)
        check(end.done && end.mine == 375 && end.theirs == 0 && end.answer(0) == null)
        check(runCatching { MatchView.read(active, end) }.isFailure)
    }

    @Test fun rejectWrongRoomStaleRoundLeakedKeyAndPrematureScore() {
        val current = MatchView.read(active)
        for (bad in listOf(
            waiting, active.replace(room, nonce), active.replace(nonce, room),
            active.replace("ABCDEF23", "ABCDEF24"), active.replace("8000", "-1"),
            active.replace("false", "false,\"correct\":1"), active.replace("false", "false,\"mine\":10"),
            result.replace("375", "376"), result.replace("finished", "closed"),
        )) check(runCatching { MatchView.read(bad, current) }.isFailure)
        val next = MatchView.read(active.replace("\"turn\":0", "\"turn\":1").replace(nonce, room), current)
        check(runCatching { MatchView.read(active, next) }.isFailure)
        val closed = MatchView.read(waiting.replace("waiting", "closed"), current)
        check(closed.done && closed.mine == null && closed.answer(0) == null)
    }
}
