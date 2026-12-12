package app.dazzit.player

import uniffi.dazzit_core.ToneMode
import android.app.Activity
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioAttributes
import uniffi.dazzit_core.LocalSession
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

    private lateinit var statusLine: TextView
    private lateinit var log: TextView
    private val player = Player()
    private val equalizer by lazy { Equalizer(this, player) { append(it) } }
    private var directOutput = false
    private var active: LocalSession? = null
    private lateinit var probe: AudioProbe
    private lateinit var usbProbe: UsbProbe

    private val observer = object : PlaybackObserver {
        // Rust calls these from its own thread, so hop to the UI thread.
        override fun onStateChanged(state: PlaybackState) = append("Rust says state: ${describe(state)}")
        override fun onTrackEnded() = append("Rust says: track ended")
        override fun onOutputStatusChanged(status: OutputStatus) = runOnUiThread {
            statusLine.text = if (active != null && directOutput) "Direct TP65 · $status" else if (active != null) "Android mixer · $status" else "Output · $status"
            append("Rust says label: $status")
        }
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
            addView(button("Stop music") { active?.stop() })
            addView(button("Parametric EQ") { equalizer.show() })
            addView(button("Import EQ · AutoEq / APO text") {
                if (active != null) append("Stop playback before opening a preset.")
                else startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/*"
                }, 73)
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

        player.setObserver(observer)
        append(helloFromRust())
    }

    @Deprecated("Framework document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 73 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            Thread {
                runCatching {
                    val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                        val buf = CharArray(65537)
                        var n = 0
                        while (n < buf.size) {
                            val got = it.read(buf, n, buf.size-n)
                            if (got < 0) break
                            n += got
                        }
                        require(n < buf.size) { "Preset exceeds 64K characters" }
                        String(buf, 0, n)
                    } ?: error("Cannot read preset")
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) runCatching { equalizer.imported(text) }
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
        directOutput = direct
        val session = LocalSession()
        val manager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { if (it < 0 && active === session) session.stop() }
            .build()
        active = session
        if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            active = null
            UsbProbe.busy.set(false)
            session.close()
            return append("Audio focus unavailable.")
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        append(if (direct) "Opening TP65 directly · no mixer fallback" else "Opening local audio through Android…")
        Thread {
            try {
                val docs = mutableListOf<android.os.ParcelFileDescriptor>()
                try {
                    for (uri in uris) {
                        docs.add(contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open document"))
                    }
                    val files = docs.map { it.fd }
                    append("Queue · ${files.size} tracks in queue order")
                    if (direct) usbProbe.directFile { usbFd, raw ->
                        append(player.playDirect(files, usbFd, raw, session))
                    } else append(player.playLocal(files, session))
                } finally {
                    docs.forEach { runCatching { it.close() } }
                }
            } catch (e: Exception) {
                append("Playback failed: ${e.message}")
            } finally {
                runOnUiThread {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    active = null
                    UsbProbe.busy.set(false)
                    manager.abandonAudioFocusRequest(focus)
                    session.close()
                }
            }
        }.start()
    }

    override fun onStop() {
        active?.stop()
        super.onStop()
    }

    override fun onDestroy() {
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

    private fun append(line: String) = runOnUiThread { log.append(line + "\n\n") }
}
