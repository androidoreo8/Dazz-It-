package app.dazzit.player

import uniffi.dazzit_core.ToneMode
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import uniffi.dazzit_core.AudioFormat
import uniffi.dazzit_core.LocalCodec
import uniffi.dazzit_core.OutputStatus
import uniffi.dazzit_core.PlaybackObserver
import uniffi.dazzit_core.PlaybackState
import uniffi.dazzit_core.Player
import uniffi.dazzit_core.TrackSource
import uniffi.dazzit_core.helloFromRust

/**
 * Debug screen (P1a: hardware probe).
 *  - "Ping Rust": proves Kotlin <-> Rust still works.
 *  - "Scan outputs": lists audio outputs and what the system offers.
 *  - "Bit-perfect ...": asks Android for bit-perfect mode on the USB DAC,
 *    then reports the facts to Rust, which decides the label.
 *  - "USB: read DAC descriptors": looks at the DAC's USB audio descriptors (read-only).
 *  - "Copy report": copies everything on screen so you can paste it to your assistant.
 */
class MainActivity : Activity() {

    private lateinit var log: TextView
    private val player = Player()
    private lateinit var probe: AudioProbe
    private lateinit var usbProbe: UsbProbe

    private val observer = object : PlaybackObserver {
        // Rust calls these from its own thread, so hop to the UI thread.
        override fun onStateChanged(state: PlaybackState) = append("Rust says state: ${describe(state)}")
        override fun onTrackEnded() = append("Rust says: track ended")
        override fun onOutputStatusChanged(status: OutputStatus) = append("Rust says label: $status")
        override fun onStreamStats(bufferMs: UInt, underruns: UInt) =
            append("Rust says stats: buffer=${bufferMs}ms underruns=$underruns")
        override fun onError(message: String) = append("Rust ERROR: $message")
    }

    private fun describe(s: PlaybackState): String = when (s) {
        is PlaybackState.Stopped -> "Stopped"
        is PlaybackState.Buffering -> "Buffering"
        is PlaybackState.RenegotiatingHardware ->
            "Renegotiating to ${s.targetFormat.sampleRate} Hz / ${s.targetFormat.bitDepth} bit"
        is PlaybackState.Playing -> "Playing ${s.positionMs}/${s.durationMs} ms"
        is PlaybackState.Paused -> "Paused at ${s.positionMs} ms"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        probe = AudioProbe(getSystemService(Context.AUDIO_SERVICE) as AudioManager)
        usbProbe = UsbProbe(this) { append(it) }

        log = TextView(this).apply {
            textSize = 13f
            setTextIsSelectable(true)
            typeface = android.graphics.Typeface.MONOSPACE
        }

        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(button("Ping Rust") { player.emitTestEvents() })
            addView(button("Scan outputs") { append(probe.scan()) })
            addView(button("Bit-perfect: highest rate") { tryBp(null) })
            addView(button("Bit-perfect: 44.1 kHz") { tryBp(44100) })
            addView(button("Bit-perfect: 96 kHz") { tryBp(96000) })
            addView(button("USB: read DAC descriptors (safe)") { usbProbe.start(false) })
            addView(button("USB: take over DAC, read rates (pauses its audio)") { usbProbe.start(true) })
            addView(button("Pair · 96/24 · locate end click") { usbProbe.start(false, 96000, 24, mode = ToneMode.PAIRED) })
            addView(button("Pair · 44.1/16 · locate end click") { usbProbe.start(false, 44100, 16, mode = ToneMode.PAIRED) })
            addView(button("Long · 96/24 · 32 ms · 10 s") { usbProbe.start(false, 96000, 24, mode = ToneMode.DEEP_QUEUE, seconds = 10) })
            addView(button("Long · 96/24 · 12 ms · 10 s") { usbProbe.start(false, 96000, 24, seconds = 10) })
            addView(button("Long · 44.1/16 · 12 ms · 10 s") { usbProbe.start(false, 44100, 16, seconds = 10) })
            addView(button("A · 96/24 · 12 ms") { usbProbe.start(false, 96000, 24) })
            addView(button("B · 96/24 · 32 ms") { usbProbe.start(false, 96000, 24, mode = ToneMode.DEEP_QUEUE) })
            addView(button("C · 96/24 · 12 ms · feedback OFF") { usbProbe.start(false, 96000, 24, false) })
            addView(button("D · 44.1/16 · 12 ms") { usbProbe.start(false, 44100, 16) })
            addView(button("44.1/16 · 32 ms") { usbProbe.start(false, 44100, 16, mode = ToneMode.DEEP_QUEUE) })
            addView(button("Gain control · quieter source") { usbProbe.start(false, 96000, 24, mode = ToneMode.QUIET_SOURCE) })
            addView(button("Gain control · rewrite current") { usbProbe.start(false, 96000, 24, mode = ToneMode.REWRITE_CURRENT) })
            addView(button("Clear bit-perfect request") { append(probe.clear()) })
            addView(button("Copy report") { copyReport() })
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 64, 32, 32)
            addView(ScrollView(this@MainActivity).apply { addView(buttons) }, LinearLayout.LayoutParams(-1, 0, 2f))
            addView(ScrollView(this@MainActivity).apply { addView(log) }, LinearLayout.LayoutParams(-1, 0, 1f))
        })

        player.setObserver(observer)
        append(helloFromRust())
    }

    override fun onDestroy() {
        usbProbe.stop()
        super.onDestroy()
    }

    private fun tryBp(rate: Int?) {
        val result = probe.tryBitPerfect(rate)
        append(result.report)
        val facts = result.facts ?: return
        // Pretend a 24-bit FLAC is loaded so Rust has something to label.
        val fmt = facts.actualFormat ?: AudioFormat(44100u, 16u, 2u)
        player.loadSource(TrackSource.LocalFile("probe.flac", LocalCodec.FLAC), fmt)
        player.reportOutputFacts(facts)
        append("Label now: ${player.currentStatus()}")
        append("(Expected: PROCESSING for now. Rust refuses BIT_PERFECT until volume handling is verified in P1b.)")
    }

    private fun copyReport() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Dazzit report", log.text))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    private fun append(line: String) = runOnUiThread { log.append(line + "\n\n") }
}
