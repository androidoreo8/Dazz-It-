package app.dazzit.youtube

import android.app.Activity
import android.media.MediaPlayer
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** One button that shows whether YouTube sound arrives on this phone. */
class CheckActivity : Activity() {
    private var player: MediaPlayer? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val result = TextView(this).apply { textSize = 16f; setPadding(0, pad, 0, 0) }
        // Big Buck Bunny, a Creative Commons film.
        val id = EditText(this).apply { setText("aqz-KE-bpKQ"); setSingleLine(); contentDescription = "Video ID" }
        val check = Button(this).apply { text = "Test YouTube sound"; minHeight = pad * 2 }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(pad, pad * 2, pad, pad)
            addView(TextView(context).apply { text = getString(R.string.app_name); textSize = 22f })
            addView(id)
            addView(check)
            addView(result)
        })
        check.setOnClickListener {
            check.isEnabled = false
            result.text = "Testing…"
            val video = id.text.toString().trim()
            thread {
                val text = try { run(video) { runOnUiThread { result.text = it } } } catch (e: Exception) { "Failed: ${AddOn.reason(e)} ${e.message.orEmpty().take(60)}" }
                runOnUiThread { result.text = text; check.isEnabled = true }
            }
        }
    }

    private fun run(id: String, show: (String) -> Unit): String {
        val (songs, server) = AddOn.get(this)
        val began = System.nanoTime()
        fun ms() = (System.nanoTime() - began) / 1_000_000
        songs.drop(id)
        val song = songs.get(id)
        val lines = mutableListOf(
            "First sound data: ${ms()} ms",
            "${song.transport} · ${song.codecs} · ${song.bitrate / 1000} kbps · ${song.sampleRate} Hz · ${song.length / 1024} KB",
        )
        show(lines.joinToString("\n"))
        player?.release()
        player = MediaPlayer().apply { setDataSource(server.url(id)); prepare(); start() }
        lines += "Playing after ${ms()} ms, length ${player!!.duration / 1000} s"
        show(lines.joinToString("\n"))
        // Read all of it, so a stream that YouTube cuts off partway is noticed.
        val connection = URL(server.url(id)).openConnection() as HttpURLConnection
        var got = 0L
        try {
            val buffer = ByteArray(64 * 1024)
            connection.inputStream.use { while (true) { val n = it.read(buffer); if (n < 0) break; got += n } }
        } finally { connection.disconnect() }
        lines += if (got == song.length) "Whole song arrived after ${ms()} ms" else "Stopped at ${got * 100 / song.length}%"
        player!!.seekTo(player!!.duration / 2)
        Thread.sleep(4_000)
        lines += "After a jump to the middle: ${player!!.currentPosition / 1000} s, playing ${player!!.isPlaying}"
        return lines.joinToString("\n")
    }

    override fun onDestroy() {
        player?.release()
        super.onDestroy()
    }
}
