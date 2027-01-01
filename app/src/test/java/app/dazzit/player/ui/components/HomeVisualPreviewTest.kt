package app.dazzit.player.ui.components

import org.junit.Test

class HomeVisualPreviewTest {
    @Test fun slotRejectsStaleGenerationsAcrossABandBack() {
        val slot = HomePreviewSlot()
        val a1 = slot.bind("A")
        check(slot.isCurrent(a1) && slot.activeCount == 1 && slot.activeKey == "A")
        val b = slot.bind("B")
        check(!slot.isCurrent(a1) && slot.isCurrent(b) && slot.activeCount == 1)
        val a2 = slot.bind("A")
        check(!slot.isCurrent(a1) && !slot.isCurrent(b) && slot.isCurrent(a2))
        check(a1 != a2 && slot.activeCount == 1)
    }

    @Test fun leaveWhilePreparingInvalidatesInFlightCallback() {
        val slot = HomePreviewSlot()
        val preparing = slot.bind("A")
        slot.leave()
        check(!slot.isCurrent(preparing) && slot.activeCount == 0 && slot.activeKey == null)
        check(!slot.isCurrent(0))
        // Rebinding the same clip after leaving needs the fresh generation.
        val rebound = slot.bind("A")
        check(rebound != preparing && slot.isCurrent(rebound) && !slot.isCurrent(preparing))
    }

    @Test fun budgetAcceptsOnlyMeasuredSilentSizedClips() {
        check(HomePreviewBudget.accepts(3_000, 480, 270, 15.0))
        check(HomePreviewBudget.accepts(1_500, 320, 240, null)) // fps unreported: accepted, see STATUS limitation
        check(!HomePreviewBudget.accepts(3_001, 320, 240, null))
        check(!HomePreviewBudget.accepts(0, 320, 240, null))
        check(!HomePreviewBudget.accepts(2_000, 0, 240, null))
        check(!HomePreviewBudget.accepts(2_000, 1280, 720, null))
        check(!HomePreviewBudget.accepts(2_000, 320, 240, 30.0))
        check(!HomePreviewBudget.accepts(2_000, 320, 240, 0.0))
    }

    @Test fun onlyLocalClipUrisAreEligible() {
        check(HomePreviewBudget.isLocalClipUri("content://media/external/1"))
        check(HomePreviewBudget.isLocalClipUri("FILE:///sdcard/clip.mp4"))
        check(!HomePreviewBudget.isLocalClipUri("https://example.invalid/clip.mp4"))
        check(!HomePreviewBudget.isLocalClipUri("http://127.0.0.1/clip.mp4"))
        check(!HomePreviewBudget.isLocalClipUri(""))
    }

    private fun allowed(
        optIn: Boolean = true,
        motionEnabled: Boolean = true,
        deepPerformance: Boolean = false,
        weakChipset: Boolean = false,
        lifecycleStarted: Boolean = true,
        screenInteractive: Boolean = true,
        expandedPlayerActive: Boolean = false,
        scrollSettled: Boolean = true,
        hasLocalClip: Boolean = true,
    ) = homePreviewAllowed(
        optIn, motionEnabled, deepPerformance, weakChipset, lifecycleStarted,
        screenInteractive, expandedPlayerActive, scrollSettled, hasLocalClip,
    )

    @Test fun gateRequiresEveryStaticFallbackCondition() {
        check(allowed())
        check(!allowed(optIn = false))
        check(!allowed(motionEnabled = false))
        check(!allowed(deepPerformance = true))
        check(!allowed(weakChipset = true))
        check(!allowed(lifecycleStarted = false))
        check(!allowed(screenInteractive = false))
        check(!allowed(expandedPlayerActive = true))
        check(!allowed(scrollSettled = false))
        check(!allowed(hasLocalClip = false))
    }
}
