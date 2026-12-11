package app.dazzit.player

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import uniffi.dazzit_core.OutputStatus
import uniffi.dazzit_core.PlaybackObserver
import uniffi.dazzit_core.PlaybackState
import uniffi.dazzit_core.Player
import uniffi.dazzit_core.helloFromRust

/**
 * P0 debug screen. It only proves two things:
 *   1. Kotlin can call Rust        (helloFromRust)
 *   2. Rust can call Kotlin back   (PlaybackObserver)
 * There is no audio yet. That is P1.
 */
class MainActivity : Activity() {

    private lateinit var log: TextView
    private val player = Player()

    private val observer = object : PlaybackObserver {
        // Rust calls these from its own thread, so hop to the UI thread.
        override fun onStateChanged(state: PlaybackState) = append("state -> $state")
        override fun onTrackEnded() = append("track ended")
        override fun onOutputStatusChanged(status: OutputStatus) = append("status -> $status")
        override fun onStreamStats(bufferMs: UInt, underruns: UInt) =
            append("stats buffer=${bufferMs}ms underruns=$underruns")
        override fun onError(message: String) = append("ERROR: $message")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        log = TextView(this).apply { textSize = 16f }
        val button = Button(this).apply {
            text = "Ping Rust"
            setOnClickListener { player.emitTestEvents() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(button)
            addView(log)
        })

        player.setObserver(observer)
        append(helloFromRust())
    }

    private fun append(line: String) = runOnUiThread { log.append(line + "\n") }
}
