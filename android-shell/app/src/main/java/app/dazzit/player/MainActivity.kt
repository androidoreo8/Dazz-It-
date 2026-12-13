package app.dazzit.player

import uniffi.dazzit_core.ToneMode
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.widget.Toast
import uniffi.dazzit_core.AudioFormat
import uniffi.dazzit_core.LocalCodec
import uniffi.dazzit_core.TrackSource
import uniffi.dazzit_core.helloFromRust

class MainActivity : ComponentActivity() {

    private val statusLine = mutableStateOf("")
    private val log = mutableStateOf("")
    private val player = Playback.player
    internal val targetFiles=TargetFiles(this)
    private val equalizer by lazy { Equalizer(this, player) { append(it) } }
    private val active get() = Playback.active
    private lateinit var probe: AudioProbe
    private lateinit var usbProbe: UsbProbe

    private val renderPlayback: () -> Unit = {
        statusLine.value = Playback.status()
        log.value = Playback.history.toString()
    }

    private val library by lazy { MusicLibrary(this, saved, ::append, ::route) { tracks,index -> Playback.select(this,tracks,preferUsb && usbProbe.ready(),index) } }

    internal val imports by lazy {LibraryImport(this,library)}
    internal val lyrics by lazy {Lyrics(this)}
    internal val sources by lazy { Byos(this) }
    internal fun playSource(source:Byos.Source,index:Int) {
        Playback.select(this,source.catalog.tracks.indices.map {sources.item(source,it)},preferUsb && usbProbe.ready(),index)
    }
    internal val editor by lazy {TagEditor(this)}
    private var preferUsb = false

    private fun route(tracks: List<android.net.Uri>, direct: Boolean) {
        if (direct && !usbProbe.ready()) usbProbe.start(direct = { play(tracks, true) })
        else play(tracks, direct)
    }

    private val saved by lazy { SavedQueue(this, ::append) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        probe = AudioProbe(getSystemService(Context.AUDIO_SERVICE) as AudioManager)
        usbProbe = UsbProbe(this) { append(it) }

        val actions=linkedMapOf<String,()->Unit>()
        fun button(label:String, action:()->Unit) { actions[label]=action }
        button("Music library · search and play") { library.show() }
            button("Add folder") { imports.addFolder() }
            button("Index music files") { imports.menu() }
            button("Saved queue · edit or play") { saved.show(::route) }
            button("Add music to queue") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "audio/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }, 74)
            }
            button("Android mixer · choose tracks") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "audio/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }, 71)
            }
            button("Direct TP65 · choose tracks · current DAC gain") {
                usbProbe.start(direct = {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "audio/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }, 72)
                })
            }
            button("Pause / resume") { Playback.pause(!Playback.paused) }
            button("Stop music") { Playback.stop() }
            button("Sound effects") { SoundEffects.show(this,player,::append) }
            button("Parametric EQ") { equalizer.open() }
            button("Import EQ · APO / Poweramp-style PEQ .txt") {
                if (active != null) append("Stop playback before opening a preset.")
                else startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/*"
                }, 73)
            }
            button("Local targets") { targetFiles.show { } }
            button("Import measurement · REW text / CSV") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }, 76)
            }
            button("Credits & licenses") {
                val notices = assets.open("audio-notices.txt").bufferedReader().use { it.readText() }
                android.app.AlertDialog.Builder(this@MainActivity).setTitle("Credits & licenses")
                    .setMessage("Measurement directory · Squiglink (squig.link)\nMeasurements credited to the selected reviewer on the graph.\n\n"+notices)
                    .setPositiveButton("Close",null).show()
            }
            button("Copy report") { copyReport() }
            button("Ping Rust") { if (active == null) player.emitTestEvents() }
            button("Scan outputs") { append(probe.scan()) }
            button("Bit-perfect: highest rate") { tryBp(null) }
            button("Bit-perfect: 44.1 kHz") { tryBp(44100) }
            button("Bit-perfect: 96 kHz") { tryBp(96000) }
            button("USB: read DAC descriptors (safe)") { usbProbe.start(false) }
            button("USB: take over DAC, read rates (pauses its audio)") { usbProbe.start(true) }
            button("Pair · 96/24 · locate end click") { usbProbe.start(false, 96000, 24, mode = ToneMode.PAIRED) }
            button("Pair · 44.1/16 · locate end click") { usbProbe.start(false, 44100, 16, mode = ToneMode.PAIRED) }
            button("Long · 96/24 · 32 ms · 10 s") { usbProbe.start(false, 96000, 24, mode = ToneMode.DEEP_QUEUE, seconds = 10) }
            button("Long · 96/24 · 12 ms · 10 s") { usbProbe.start(false, 96000, 24, seconds = 10) }
            button("Long · 44.1/16 · 12 ms · 10 s") { usbProbe.start(false, 44100, 16, seconds = 10) }
            button("A · 96/24 · 12 ms") { usbProbe.start(false, 96000, 24) }
            button("B · 96/24 · 32 ms") { usbProbe.start(false, 96000, 24, mode = ToneMode.DEEP_QUEUE) }
            button("C · 96/24 · 12 ms · feedback OFF") { usbProbe.start(false, 96000, 24, false) }
            button("D · 44.1/16 · 12 ms") { usbProbe.start(false, 44100, 16) }
            button("44.1/16 · 32 ms") { usbProbe.start(false, 44100, 16, mode = ToneMode.DEEP_QUEUE) }
            button("Gain control · quieter source") { usbProbe.start(false, 96000, 24, mode = ToneMode.QUIET_SOURCE) }
            button("Gain control · rewrite current") { usbProbe.start(false, 96000, 24, mode = ToneMode.REWRITE_CURRENT) }
            button("Clear bit-perfect request") { append(probe.clear()) }
        if (savedInstanceState == null) usbProbe.requestAtLaunch()
        preferUsb = savedInstanceState?.getBoolean("usb") == true
        setContent {
            StitchShell(library,lyrics,preferUsb,{ enabled -> preferUsb=enabled; if(enabled) usbProbe.requestAtLaunch() },statusLine.value,log.value,actions,Playback.tuning,equalizer.isOn,equalizer::switchEq) {
                if(active!=null) append("Stop before changing tuning.")
                else { Playback.tuning=!Playback.tuning; renderPlayback() }
            }
        }

        Playback.listener = renderPlayback
        renderPlayback()
        append(helloFromRust())
    }

    @Deprecated("Framework document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if(requestCode==77 && resultCode==RESULT_OK) {data?.data?.let(imports::folder);return}
        if(requestCode==81) { lyrics.result(if(resultCode==RESULT_OK) data?.data else null);return }
        if(requestCode==79 || requestCode==80) {
            editor.result(requestCode,if(resultCode==RESULT_OK) data?.data else null)
            return
        }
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
                    val displayName=(runCatching {
                        contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)
                            ?.use { if(it.moveToFirst()) it.getString(0) else null }
                    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Imported").eqDisplayName()
                    val curve = if (requestCode == 76) uniffi.dazzit_core.measurementCurve(text) else null
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) runCatching {
                            if (curve != null) {
                                Measurements.current = Measurements.Curve("Local file",displayName,curve)
                                equalizer.show()
                            } else equalizer.imported(text,displayName)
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
        if (requestCode == 74) saved.add(uris) else route(uris, requestCode == 72)
    }

    private fun play(uris: List<android.net.Uri>, direct: Boolean) {
        if (uris.size !in 1..32) return append("Select 1–32 tracks.")
        Playback.select(this, uris, direct)
    }

    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==78) {
            if(grantResults.firstOrNull()==0) imports.device()
            else Toast.makeText(this,"Audio permission denied. Choose files or a folder instead.",Toast.LENGTH_LONG).show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("usb", preferUsb)
        super.onSaveInstanceState(outState)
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
        cm.setPrimaryClip(ClipData.newPlainText("Dazzit report", log.value))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    private fun append(line: String) = Playback.append(line)
}
