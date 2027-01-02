package app.dazzit.player.data

import app.dazzit.player.data.FlightRecorder.Pcm
import app.dazzit.player.data.FlightRecorder.PcmPath
import org.junit.Test
import kotlin.concurrent.thread

class FlightRecorderTest {
    @Test fun pcmOpenRecordsOnlyOptedInStreamFacts() {
        val r = FlightRecorder()
        r.pcmOpen(PcmPath.RUST_AAUDIO, 44100, 2, Pcm.F32, Pcm.I16)
        check("PCM_OPEN" !in r.report())
        r.enable(true)
        r.pcmOpen(PcmPath.RUST_AAUDIO, 44100, 2, Pcm.F32, Pcm.I16)
        r.pcmOpen(PcmPath.MEDIACODEC_AUDIOTRACK, 48000, 1, Pcm.I24, Pcm.F32)
        r.enable(false)
        r.pcmOpen(PcmPath.RUST_AUDIOTRACK, 96000, 2, Pcm.F32, Pcm.F32)
        val report = r.report()
        check("PCM_OPEN RUST_AAUDIO streamHz=44100 channels=2 decoded=F32 output=I16" in report)
        check("MEDIACODEC_AUDIOTRACK streamHz=48000 channels=1 decoded=I24 output=F32" in report)
        check("RUST_AUDIOTRACK" !in report)
    }

    @Test fun optInFreezeClearAndRedaction() {
        val r = FlightRecorder()
        val secret = "invented /private/path 192.0.2.1 token=abc"
        r.playback("USB underruns")
        check("USB_UNDERRUN" !in r.report())
        r.enable(true)
        r.operation("Artwork Decode ($secret)", 12f)
        r.playback(secret)
        r.playback("USB underruns")
        r.cache(false)
        r.sample(12, -1, -1)
        r.enable(false)
        val frozen = r.report()
        check(secret !in frozen && "ART us=12000" in frozen && "USB_UNDERRUN" in frozen)
        check("misses=1" in frozen && "thermalStatus=-1" in frozen)
        r.playback("AUDIO_BECOMING_NOISY")
        check(frozen == r.report())
        r.clear()
        check("#" !in r.report())
    }

    @Test fun concurrentWrap() {
        var clock = 0L
        val r = FlightRecorder { ++clock * 1_000_000 }
        r.enable(true)
        List(4) { thread { repeat(1000) { r.operation("private", 10f) } } }.forEach { it.join() }
        val rows = r.report().lines().filter { it.startsWith("#") }
        check(rows.size == 256)
        rows.forEachIndexed { i, line -> check(line.startsWith("#${3745+i} +${3745+i}ms OP")) }
    }

    @Test fun measuredStallCountsButIdleAndMissingReportsDoNot() {
        fun estimate(previousCost: Long, dropped: Int = 0, detached: Boolean = false): String {
            val r = FlightRecorder()
            r.enable(true)
            fun frame(at: Long, cost: Long, lost: Int = 0) =
                r.frame(at, cost, 60f, -1, -1, -1, -1, lost)
            frame(1_000_000_000, 5_000_000)
            frame(1_016_666_667, previousCost)
            if (detached) r.breakCadence()
            frame(1_516_666_667, 5_000_000, dropped)
            return r.report().lineSequence().first()
        }
        val stalled = estimate(500_000_000)
        check("FPS 4 " in stalled) { stalled }
        check("FPS 60 " in estimate(5_000_000))
        check("FPS 60 " in estimate(499_999_999)) // Partial coverage cannot explain the whole idle gap.
        check("FPS 60 " in estimate(500_000_000, dropped = 1))
        check("FPS 60 " in estimate(500_000_000, detached = true))
    }

    @Test fun refreshFrameCostAndFallback() {
        val r = FlightRecorder()
        r.enable(true)
        fun frame(n: Int, hz: Float, deadline: Long = -1, dropped: Int = 0, fallback: Boolean = false) =
            r.frame(n * 16_666_667L, 12_000_000, hz, deadline, 8_000_000, 100, -1, dropped, fallback)
        frame(1, 60f)
        frame(2, 120f)
        frame(3, Float.NaN)
        frame(4, 120f, 16_000_000)
        val report = r.report()
        check("FPS 60 " in report && "Over budget 1/3" in report && "budget=unknown" in report)
        check("p95 12000" in report && "suspected=layout" in report)
        r.clear()
        frame(1, 60f)
        frame(2, 60f, dropped = 2)
        check("FPS unknown" in r.report())
        r.clear()
        frame(1, 60f, fallback = true)
        frame(2, 60f, fallback = true)
        check("FPS unknown" in r.report() && "VSYNC us=" in r.report())
    }
}
