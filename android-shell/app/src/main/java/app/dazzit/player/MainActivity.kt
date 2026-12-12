package app.dazzit.player

import uniffi.dazzit_core.ToneMode
import android.app.Activity
import android.content.Intent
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

    private lateinit var statusLine: TextView
    private lateinit var log: TextView
    private val player = Playback.player
    private val equalizer by lazy { Equalizer(this, player) { append(it) } }
    private val active get() = Playback.active
    private lateinit var probe: AudioProbe
    private lateinit var usbProbe: UsbProbe

    private val renderPlayback: () -> Unit = {
        statusLine.text = Playback.status()
        log.text = Playback.history.toString()
    }

    private val library by lazy { MusicLibrary(this, saved, ::append, ::route) }

    private fun route(tracks: List<android.net.Uri>, direct: Boolean) {
        if (direct) usbProbe.start(direct = { play(tracks, true) })
        else play(tracks, false)
    }

    private val saved by lazy { SavedQueue(this, ::append) }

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

        statusLine = TextView(this).apply { textSize = 17f; text = "Dazz-It · Local playback" }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(button("Music library · search and play") { library.show() })
            addView(button("Index music files") {
                if (UsbProbe.busy.get()) append("Stop playback before indexing music.")
                else startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "audio/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }, 75)
            })
            addView(button("Saved queue · edit or play") { saved.show(::route) })
            addView(button("Add music to queue") {
                if (UsbProbe.busy.get()) append("Stop playback before adding music.")
                else startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "audio/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }, 74)
            })
            addView(button("Android mixer · choose tracks") {
                if (UsbProbe.busy.get()) append("Stop playback or wait for USB release.")
                else startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "audio/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }, 71)
            })
            addView(button("Direct TP65 · choose tracks · −36 dB ceiling") {
                usbProbe.start(direct = {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "audio/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }, 72)
                })
            })
            addView(button("Pause / resume") { Playback.pause(!Playback.paused) })
            addView(button("Stop music") { active?.stop() })
            addView(button("Parametric EQ") { equalizer.show() })
            addView(android.widget.CheckBox(this@MainActivity).apply {
                text = "A=432 Hz · slow A440 by 1.82% · Processing"
                isChecked = Playback.tuning
                setOnClickListener {
                    if (active != null) {
                        isChecked = Playback.tuning
                        append("Stop before changing tuning.")
                    } else {
                        Playback.tuning = isChecked
                        renderPlayback()
                    }
                }
            })
            addView(button("Import EQ · Poweramp / APO parametric .txt") {
                if (active != null) append("Stop playback before opening a preset.")
                else startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/*"
                }, 73)
            })
            addView(button("Import measurement · REW text / CSV") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }, 76)
            })
            addView(button("Credits & licenses") {
                val notices = assets.open("audio-notices.txt").bufferedReader().use { it.readText() }
                android.app.AlertDialog.Builder(this@MainActivity).setTitle("Credits & licenses")
                    .setMessage("Measurement directory · Squiglink (squig.link)\nMeasurements credited to the selected reviewer on the graph.\n\n"+notices)
                    .setPositiveButton("Close",null).show()
            })
            addView(button("Copy report") { copyReport() })
            addView(button("Ping Rust") { if (active == null) player.emitTestEvents() })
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
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 64, 32, 32)
            addView(statusLine)
            addView(ScrollView(this@MainActivity).apply { addView(buttons) }, LinearLayout.LayoutParams(-1, 0, 2f))
            addView(ScrollView(this@MainActivity).apply { addView(log) }, LinearLayout.LayoutParams(-1, 0, 1f))
        })

        Playback.listener = renderPlayback
        renderPlayback()
        append(helloFromRust())
    }

    @Deprecated("Framework document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if ((requestCode == 73 || requestCode == 76) && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            Thread {
                runCatching {
                    val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                        val buf = CharArray(if (requestCode == 76) 2000001 else 65537)
                        var n = 0
                        while (n < buf.size) {
                            val got = it.read(buf, n, buf.size-n)
                            if (got < 0) break
                            n += got
                        }
                        require(n < buf.size) { "Text file exceeds import limit" }
                        String(buf, 0, n)
                    } ?: error("Cannot read preset")
                    val curve = if (requestCode == 76) uniffi.dazzit_core.measurementCurve(text) else null
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) runCatching {
                            if (curve != null) {
                                Measurements.current = Measurements.Curve("Local file",uri.lastPathSegment?.substringAfterLast('/') ?: "Imported",curve)
                                equalizer.show()
                            } else equalizer.imported(text)
                        }
                            .onFailure { append("EQ import failed: ${it.message}") }
                    }
                }.onFailure { append("EQ import failed: ${it.message}") }
            }.start()
            return
        }
        if ((requestCode !in 71..72 && requestCode !in 74..75) || resultCode != RESULT_OK) return
        val clip = data?.clipData
        val uris = if (clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                   else listOfNotNull(data?.data)
        if (requestCode == 75) return library.index(uris)
        if (requestCode == 74) saved.add(uris) else play(uris, requestCode == 72)
    }

    private fun play(uris: List<android.net.Uri>, direct: Boolean) {
        if (uris.size !in 1..32) return append("Select 1–32 tracks.")
        if (!UsbProbe.busy.compareAndSet(false, true)) return append("Audio busy.")
        Playback.start(this, uris, direct)
    }

    override fun onDestroy() {
        if (Playback.listener === renderPlayback) Playback.listener = null
        usbProbe.stop()
        super.onDestroy()
    }

    private fun tryBp(rate: Int?) {
        if (active != null) return append("Stop local playback first.")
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

    private fun append(line: String) = Playback.append(line)
}
