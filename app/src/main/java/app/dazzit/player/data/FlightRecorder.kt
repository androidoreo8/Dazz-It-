package app.dazzit.player.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Only fixed categories and numbers cross this boundary. Never accept log detail. */
internal class FlightRecorder(private val now: () -> Long = System::nanoTime) {
    enum class PcmPath { RUST_AAUDIO, RUST_AUDIOTRACK, MEDIACODEC_AUDIOTRACK }
    enum class Pcm { I16, I24, I32, F32, UNKNOWN }
    private data class Open(val path: PcmPath, val channels: Int, val decoded: Pcm, val output: Pcm)
    private enum class Kind { PCM_OPEN, FRAME, VSYNC, ART, SCAN, OP, CACHE, MEMORY, FREEZE, USB_UNDERRUN, DISCONNECT, FOCUS, USB_REQUEST, USB_ALLOWED, USB_UNAVAILABLE, USB_OPEN, USB_RETIRE, USB_RELEASE_ATTEMPT, USB_INTERFACE }
    private data class Slot(
        var open: Open? = null,
        var id: Long = 0, var ms: Long = 0, var kind: Kind = Kind.FRAME,
        var value: Long = 0, var budget: Long = 0, var layout: Long = -1,
        var draw: Long = -1, var sync: Long = -1, var interval: Long = 0, var dropped: Int = 0, var refresh: Float = 0f,
    )
    // Keep recent evidence even when navigating back to Diagnostics wraps the frame ring.
    private data class Second(
        val second: Long, var hz: Float = 0f, var intervals: Int = 0, var duration: Long = 0,
        var measured: Int = 0, var missed: Int = 0, var lost: Int = 0, var window: String? = null, var environment: String? = null,
    )
    private val history = arrayOfNulls<Second>(60)
    private var latestBucket = 0
    private fun bucket(ms: Long): Second {
        val second = ms / 1000
        history[latestBucket]?.let {
            if (it.second == second) return it
            latestBucket = (latestBucket + 1) % history.size
        }
        return Second(second).also { history[latestBucket] = it }
    }

    @Synchronized fun windowSample(hz: Float?, preferred: Int?, actual: Int?, saver: Boolean?, thermal: Int?, focus: Boolean?, modeHz: Float? = null, gc: Long? = null) {
        if (!active.value) return
        bucket((now() - start) / 1_000_000).window =
            "windowHz=$hz modeHz=$modeHz processGC=$gc requestedMode=$preferred activeMode=$actual saver=$saver thermal=$thermal focused=$focus"
    }

    private val slots = Array(256) { Slot() }
    private var count = 0
    private var cursor = 0
    private var serial = 0L
    private var start = 0L
    private var lastStamp = 0L
    private var lastFrameDuration = 0L
    private var hits = 0L
    private var misses = 0L
    private val active = MutableStateFlow(false)
    val enabled = active.asStateFlow()

    @Synchronized fun enable(on: Boolean) {
        if (on == active.value) return
        if (on) clear()
        active.value = on
    }

    @Synchronized fun clear() {
        latestBucket = 0
        history.fill(null)
        count = 0
        cursor = 0
        lastStamp = 0
        start = now()
        hits = 0
        misses = 0
    }

    @Synchronized fun breakCadence() { lastStamp = 0 }

    private fun append(kind: Kind, value: Long): Slot {
        val slot = slots[cursor]
        cursor = (cursor + 1) % slots.size
        count = minOf(count + 1, slots.size)
        slot.id = ++serial
        slot.ms = (now() - start) / 1_000_000
        slot.open = null
        slot.kind = kind
        slot.value = value
        return slot
    }

    @Synchronized fun frame(
        stamp: Long, total: Long, hz: Float, deadline: Long, layout: Long, draw: Long,
        sync: Long, dropped: Int, fallback: Boolean = false,
    ) {
        if (!active.value) return
        val delta = if (lastStamp > 0 && dropped == 0) stamp - lastStamp else 0
        // A long gap can be idle, but a measured frame spanning the entire
        // interval is evidence of work. Never infer work from fallback ticks.
        val covered = !fallback && delta > 0 && lastFrameDuration >= delta
        lastFrameDuration = if (fallback) 0L else total
        lastStamp = stamp
        if (fallback && delta <= 0 || !fallback && total <= 0) return
        val s = append(if (fallback) Kind.VSYNC else Kind.FRAME, if (fallback) delta else total)
        s.budget = frameBudgetNs(deadline, hz)
        s.refresh = if (hz in 1f..1000f) hz else 0f
        s.interval = if (covered || delta in 1..250_000_000L) delta else 0
        s.layout = layout
        s.draw = draw
        s.sync = sync
        s.dropped = dropped
        if (!fallback) {
            val b = bucket(s.ms)
            b.hz = s.refresh
            b.lost += dropped
            if (s.interval > 0) {
                b.duration += s.interval
                b.intervals++
            }
            if (s.budget > 0) {
                b.measured++
                if (total > s.budget) b.missed++
            }
        }
    }

    @Synchronized fun operation(name: String, ms: Float) {
        if (!active.value || !ms.isFinite() || ms < 8) return
        append(when {
            name.startsWith("Artwork Decode (") -> Kind.ART
            name.startsWith("Library Scan (") -> Kind.SCAN
            else -> Kind.OP
        }, (ms * 1000).toLong())
    }

    @Synchronized fun cache(hit: Boolean) {
        if (!active.value) return
        if (hit) hits++ else misses++
    }

    @Synchronized fun sample(heapMb: Long, gcCount: Long, thermal: Int) {
        if (!active.value) return
        append(Kind.CACHE, hits).layout = misses
        append(Kind.MEMORY, heapMb).apply { layout = gcCount; draw = thermal.toLong() }
        bucket((now() - start) / 1_000_000).environment = "heapMB=$heapMb processGC=$gcCount thermalStatus=$thermal"
    }

    @Synchronized fun pcmOpen(path: PcmPath, rate: Int, channels: Int, decoded: Pcm, output: Pcm) {
        if (!active.value) return
        append(Kind.PCM_OPEN, rate.toLong()).open = Open(path, channels, decoded, output)
    }

    @Synchronized fun usbRelease(released: Boolean, connected: Boolean) {
        if (!active.value) return
        append(Kind.USB_INTERFACE, if (released) 1L else 0L).layout = if (connected) 1L else 0L
    }

    @Synchronized fun playback(event: String) {
        if (!active.value) return
        append(when (event) {
            "USB request" -> Kind.USB_REQUEST
            "USB allowed" -> Kind.USB_ALLOWED
            "USB unavailable" -> Kind.USB_UNAVAILABLE
            "USB open" -> Kind.USB_OPEN
            "USB retire" -> Kind.USB_RETIRE
            "USB release attempt" -> Kind.USB_RELEASE_ATTEMPT
            "Possible UI freeze" -> Kind.FREEZE
            "USB underruns" -> Kind.USB_UNDERRUN
            "AUDIO_BECOMING_NOISY" -> Kind.DISCONNECT
            "AUDIOFOCUS_LOSS", "AUDIOFOCUS_LOSS_TRANSIENT" -> Kind.FOCUS
            else -> return
        }, 0)
    }

    // Copy only on explicit request. Sort and format outside the capture lock.
    fun report(): String {
        val (seconds, rows) = synchronized(this) {
            history.filterNotNull().map { it.copy() } to
            List(count) { slots[(cursor + slots.size - count + it) % slots.size].copy() }
        }
        if (rows.isEmpty() && seconds.isEmpty()) return "No events recorded"
        val frames = rows.filter { it.kind == Kind.FRAME }
        val times = frames.map { it.value }.sorted()
        fun percentile(p: Int) = if (times.isEmpty()) "unknown" else
            (times[(times.size * p - 1) / 100] / 1000).toString()
        val timed = frames.filter { it.budget > 0 }
        val callbacks = rows.filter { it.kind == Kind.VSYNC && it.interval > 0 }
        val intervals = frames.filter { it.interval > 0 }
        val fps = if (intervals.isEmpty()) "unknown" else
            kotlin.math.round(1e9 * intervals.size / intervals.sumOf { it.interval }).toInt().toString()
        return buildString {
            appendLine("Estimated active FPS $fps (unexplained gaps over 250 ms and dropped reports excluded)")
            if (callbacks.isNotEmpty()) appendLine("Callback Hz ${(1e9 * callbacks.size / callbacks.sumOf { it.interval }).toInt()}")
            appendLine("FrameMetrics FPS estimate only. VSYNC fallback measures callbacks, not rendered FPS.")
            appendLine("Measured frame us p50 ${percentile(50)} p95 ${percentile(95)} p99 ${percentile(99)}")
            appendLine("Over budget ${timed.count { it.value > it.budget }}/${timed.size} known deadlines or refresh estimates. Dropped reports ${frames.sumOf { it.dropped }}")
            appendLine("Measured stages in us. Suspected contributors only. CPU/GPU cause unknown. -1 unavailable.")
            for (b in seconds.sortedBy { it.second }) {
                val estimate = if (b.duration > 0) kotlin.math.round(b.intervals * 1e9 / b.duration).toInt().toString() else "unknown"
                append("+${b.second}s lastDisplayHz=${if (b.hz > 0) b.hz else "unknown"} activeFPS=$estimate intervals=${b.intervals} over=${b.missed}/${b.measured} lost=${b.lost}")
                b.environment?.let { append(" $it") }
                b.window?.let { append(" $it") }
                appendLine()
            }
            for (s in rows) {
                append("#${s.id} +${s.ms}ms ${s.kind}")
                when (s.kind) {
                    Kind.FRAME, Kind.VSYNC -> {
                        fun us(n: Long) = if (n < 0) -1L else n / 1000
                        append(" us=${us(s.value)} budget=${if (s.budget == 0L) "unknown" else us(s.budget)}")
                        append(" displayHz=${if (s.refresh > 0f) s.refresh else "unknown"} intervalUs=${us(s.interval)} lost=${s.dropped}")
                        if (s.kind == Kind.FRAME) {
                            append(" layout=${us(s.layout)} draw=${us(s.draw)} sync=${us(s.sync)}")
                            if (s.budget > 0 && s.value > s.budget) {
                                val largest = maxOf(s.layout, s.draw, s.sync)
                                val suspect = when {
                                    largest < s.budget / 2 -> "unknown"
                                    largest == s.layout -> "layout"
                                    largest == s.draw -> "draw"
                                    else -> "sync"
                                }
                                append(" suspected=$suspect")
                            }
                        }
                    }
                    Kind.PCM_OPEN -> s.open?.let {
                        append(" ${it.path} streamHz=${s.value} channels=${it.channels} decoded=${it.decoded} output=${it.output}")
                    }
                    Kind.USB_INTERFACE -> append(" releaseInterface=${s.value == 1L} usbfsConnect=${s.layout == 1L}")
                    Kind.MEMORY -> append(" heapMB=${s.value} processGC=${s.layout} thermalStatus=${s.draw}")
                    Kind.CACHE -> append(" hits=${s.value} misses=${s.layout}")
                    Kind.ART, Kind.SCAN, Kind.OP -> append(" us=${s.value}")
                    else -> Unit
                }
                appendLine()
            }
        }
    }
}

internal val flight = FlightRecorder()
