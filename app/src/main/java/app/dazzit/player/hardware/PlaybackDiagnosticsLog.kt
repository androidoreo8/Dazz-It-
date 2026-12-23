package app.dazzit.player.hardware

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight local diagnostic log capturing uncaught crashes and background
 * playback interruptions (audio focus loss, becoming-noisy, FGS denials).
 * Lives strictly on-device inside filesDir.
 */
object PlaybackDiagnosticsLog {
    private const val FILE_NAME = "last_playback_diagnostics.txt"
    private const val MAX_LINES = 80
    private val lock = Any()

    @Volatile
    private var appFilesDir: File? = null

    fun init(context: Context) {
        appFilesDir = context.applicationContext.filesDir
    }

    fun record(event: String, detail: String = "") {
        val dir = appFilesDir ?: return
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val line = if (detail.isBlank()) "[$timestamp] $event" else "[$timestamp] $event: $detail"
        synchronized(lock) {
            runCatching {
                val file = File(dir, FILE_NAME)
                val existing = if (file.exists()) file.readLines() else emptyList()
                val updated = (existing + line).takeLast(MAX_LINES)
                file.writeText(updated.joinToString("\n"))
            }
        }
    }

    fun readAll(context: Context): String {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return "No playback interruptions or crashes recorded yet."
        return runCatching { file.readText() }.getOrDefault("Unable to read diagnostic log.")
    }

    fun clear(context: Context) {
        synchronized(lock) {
            runCatching {
                File(context.applicationContext.filesDir, FILE_NAME).delete()
            }
        }
    }
}
