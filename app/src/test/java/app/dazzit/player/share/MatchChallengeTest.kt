package app.dazzit.player.share

import org.junit.Test

class MatchChallengeTest {
    @Test fun publicLinksRoundTripOnlyTheTwoLocalPresets() {
        val prefix = "dazzit-music://share/v1/iz/local/5/10-100-1000-3000-5000-10000-15000-20000-30000/"
        check(MatchChallenge.HOOK.link == prefix + "hook")
        check(MatchChallenge.INTRO.link == prefix + "intro")
        MatchChallenge.entries.forEach { preset ->
            check(MatchChallenge.parse(preset.link) == preset)
        }
    }

    @Test fun rejectScoresExtraFieldsWrongVersionsAndAlteredTiming() {
        val link = MatchChallenge.HOOK.link
        listOf(
            "", "x".repeat(1024), link + "#proof", link + "?score=5", link + "/42",
            link.replace("/v1/", "/v2/"), link.replace("local", "online"),
            link.replace("/5/", "/6/"), link.replace("30000", "31000"),
            link.replace("hook", "%68ook"), link + "\n", link.replace("share", "unknown@share"),
            "dazzit-music://share/v1/offer/match/fake",
        ).forEach { check(MatchChallenge.parse(it) == null) }
    }

    @Test fun previewNeverStagesAndEachAcceptedChoiceStartsAtMostOnce() {
        val inbox = MatchInbox()
        val preset = checkNotNull(MatchChallenge.parse(MatchChallenge.INTRO.link))
        check(inbox.pending == null && !inbox.take(preset))
        inbox.accept(preset)
        check(inbox.pending == preset)
        inbox.accept(MatchChallenge.HOOK)
        check(!inbox.take(preset))
        check(inbox.take(MatchChallenge.HOOK))
        check(!inbox.take(MatchChallenge.HOOK))
        check(inbox.pending == null)
    }
}
