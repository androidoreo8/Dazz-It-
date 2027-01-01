package app.dazzit.player.ui.components

import org.junit.Test
import java.util.ArrayDeque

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
        val rebound = slot.bind("A")
        check(rebound != preparing && slot.isCurrent(rebound) && !slot.isCurrent(preparing))
    }

    @Test fun budgetIsConservativeAboutUnknownFps() {
        check(HomePreviewBudget.accepts(3_000, 480, 270, 15.0))
        check(HomePreviewBudget.accepts(1_500, 320, 240, 12.0))
        check(!HomePreviewBudget.accepts(1_500, 320, 240, null)) // unreported fps: static fallback
        check(!HomePreviewBudget.accepts(3_001, 320, 240, 12.0))
        check(!HomePreviewBudget.accepts(0, 320, 240, 12.0))
        check(!HomePreviewBudget.accepts(2_000, 0, 240, 12.0))
        check(!HomePreviewBudget.accepts(2_000, 1280, 720, 12.0))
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

    @Test fun shelfVisibilityUsesOuterListItemKey() {
        check(homePreviewShelfVisible(listOf("home_soundscape_hero", HOME_PREVIEW_SHELF_KEY)))
        check(!homePreviewShelfVisible(listOf("home_soundscape_hero", 3, null)))
        check(!homePreviewShelfVisible(emptyList()))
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
        outerItemVisible: Boolean = true,
        outerScrollSettled: Boolean = true,
        hasLocalClip: Boolean = true,
    ) = homePreviewAllowed(
        optIn, motionEnabled, deepPerformance, weakChipset, lifecycleStarted,
        screenInteractive, expandedPlayerActive, scrollSettled,
        outerItemVisible, outerScrollSettled, hasLocalClip,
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
        check(!allowed(outerItemVisible = false))
        check(!allowed(outerScrollSettled = false))
        check(!allowed(hasLocalClip = false))
    }

    // --- Engine adapter behavior against a fake transport ---

    private class ManualExecutor : PreviewExecutor {
        val queue = ArrayDeque<() -> Unit>()
        override fun post(task: () -> Unit) {
            queue.addLast(task)
        }

        fun drain() {
            while (queue.isNotEmpty()) queue.removeFirst()()
        }
    }

    private class FakeTransport : PreviewTransport {
        val ops = mutableListOf<String>()
        override var onPrepared: (() -> Unit)? = null
        override var onError: (() -> Unit)? = null
        override var onVideoSizeChanged: ((Int, Int) -> Unit)? = null
        var width = 320
        var height = 240
        var duration = 2_000L
        override fun reset() {
            ops += "reset"
        }
        override fun setSurface(surface: Any) {
            ops += "surface"
        }
        override fun load(uri: String) {
            ops += "load:$uri"
        }
        override fun prepareAsync() {
            ops += "prepare"
        }
        override fun start() {
            ops += "start"
        }
        override fun release() {
            ops += "release"
        }
        override val videoWidth: Int get() = width
        override val videoHeight: Int get() = height
        override val durationMs: Long get() = duration
    }

    private class Harness(
        fps: Double? = 12.0,
        configure: (FakeTransport) -> Unit = {},
    ) {
        val slot = HomePreviewSlot()
        val executor = ManualExecutor()
        val transports = mutableListOf<FakeTransport>()
        val engine = HomePreviewEngine(
            slot = slot,
            executor = executor,
            transportFactory = { FakeTransport().also { configure(it); transports += it } },
            fpsProbe = { fps },
            mainPoster = { it() },
        )
        val ready = mutableListOf<Triple<Int, Int, Int>>()
        val sizes = mutableListOf<Triple<Int, Int, Int>>()
        val failures = mutableListOf<Int>()

        init {
            engine.onReady = { gen, w, h -> ready += Triple(gen, w, h) }
            engine.onSize = { gen, w, h -> sizes += Triple(gen, w, h) }
            engine.onFail = { gen -> failures += gen }
        }

        val transport: FakeTransport get() = transports.single()
    }

    @Test fun engineStartsOnlyAfterMeasuredBudgetPasses() {
        val h = Harness()
        val gen = h.slot.bind("a")
        h.engine.bind(gen, "content://clip/a", Any())
        h.executor.drain()
        check(h.transport.ops == listOf("reset", "surface", "load:content://clip/a", "prepare"))
        h.transport.onPrepared?.invoke()
        h.executor.drain()
        check(h.transport.ops.last() == "start")
        check(h.ready == listOf(Triple(gen, 320, 240)))
        check(h.failures.isEmpty())
    }

    @Test fun stalePreparedAndErrorFromSwappedSourceAreIgnored() {
        val h = Harness()
        val genA = h.slot.bind("a")
        h.engine.bind(genA, "content://clip/a", Any())
        h.executor.drain()
        val stalePrepared = h.transport.onPrepared
        val staleError = h.transport.onError
        val staleSize = h.transport.onVideoSizeChanged
        val genB = h.slot.bind("b")
        h.engine.bind(genB, "content://clip/b", Any())
        h.executor.drain()
        // Rebind is serialized: reset ran before the second load.
        check(
            h.transport.ops == listOf(
                "reset", "surface", "load:content://clip/a", "prepare",
                "reset", "surface", "load:content://clip/b", "prepare",
            )
        )
        stalePrepared?.invoke()
        staleError?.invoke()
        staleSize?.invoke(640, 360)
        h.executor.drain()
        check("start" !in h.transport.ops && h.ready.isEmpty() && h.failures.isEmpty() && h.sizes.isEmpty())
        h.transport.onPrepared?.invoke()
        h.executor.drain()
        check(h.ready == listOf(Triple(genB, 320, 240)))
    }

    @Test fun leaveWhilePreparingDropsThePreparedCallback() {
        val h = Harness()
        val gen = h.slot.bind("a")
        h.engine.bind(gen, "content://clip/a", Any())
        h.executor.drain()
        h.slot.leave()
        h.engine.stop()
        h.transport.onPrepared?.invoke()
        h.executor.drain()
        check("start" !in h.transport.ops && h.ready.isEmpty() && h.failures.isEmpty())
    }

    @Test fun budgetFailuresResetAndReportOnceWithoutStarting() {
        val cases: List<Harness> = listOf(
            Harness(configure = { it.duration = 3_001 }),
            Harness(configure = { it.duration = 0 }),
            Harness(configure = { it.width = 1280 }),
            Harness(configure = { it.width = 0 }),
            Harness(fps = null),
            Harness(fps = 30.0),
        )
        for (h in cases) {
            val gen = h.slot.bind("a")
            h.engine.bind(gen, "content://clip/a", Any())
            h.executor.drain()
            h.transport.onPrepared?.invoke()
            h.executor.drain()
            check("start" !in h.transport.ops)
            check(h.failures == listOf(gen) && h.ready.isEmpty())
            check(h.transport.ops.last() == "reset")
        }
    }

    @Test fun remoteClipIsRejectedBeforeLoad() {
        val h = Harness()
        val gen = h.slot.bind("a")
        h.engine.bind(gen, "https://example.invalid/clip.mp4", Any())
        h.executor.drain()
        check(h.transport.ops.none { it.startsWith("load:") })
        check(h.failures == listOf(gen))
    }

    @Test fun oneTransportServesRepeatedBindsUntilLeaseRelease() {
        val h = Harness()
        for (key in listOf("a", "b", "a")) {
            val gen = h.slot.bind(key)
            h.engine.bind(gen, "content://clip/$key", Any())
            h.executor.drain()
            h.transport.onPrepared?.invoke()
            h.executor.drain()
        }
        check(h.transports.size == 1)
        check(h.transport.ops.count { it == "start" } == 3)
        h.engine.releasePlayer()
        h.executor.drain()
        val gen = h.slot.bind("c")
        h.engine.bind(gen, "content://clip/c", Any())
        h.executor.drain()
        // Release queued before the new bind ran first, and only then was a new
        // transport created: at most one live decoder at any moment.
        check(h.transports.size == 2)
        val first = h.transports[0]
        val releaseAt = first.ops.indexOf("release")
        check(releaseAt >= 0 && first.ops.last() == "release")
        check(h.transports[1].ops.first() == "reset")
    }
}
