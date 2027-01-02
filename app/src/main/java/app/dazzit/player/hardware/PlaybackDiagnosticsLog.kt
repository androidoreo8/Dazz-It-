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
    private val worker by lazy {
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "Playback diagnostics").apply { isDaemon = true }
        }
    }
    fun report(event: String, detail: String) {
        app.dazzit.player.data.flight.playback(event)
        worker.execute { persist(event, detail) }
    }

    fun watchForeground(): java.util.concurrent.ScheduledFuture<*> {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val pending = java.util.concurrent.atomic.AtomicBoolean()
        var warned = false
        return worker.scheduleWithFixedDelay({
            if (pending.compareAndSet(false, true)) {
                warned = false
                main.post { pending.set(false) }
            } else if (!warned) {
                warned = true
                record("Possible UI freeze", "Main thread did not respond for 5 seconds")
            }
        }, 0, 5, java.util.concurrent.TimeUnit.SECONDS)
    }

    fun init(context: Context) {
        appFilesDir = context.applicationContext.filesDir
    }

    fun record(event: String, detail: String = "") {
        app.dazzit.player.data.flight.playback(event)
        persist(event, detail)
    }

    private fun persist(event: String, detail: String) {
        val dir = appFilesDir ?: return
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val line = if (detail.isBlank()) "[$timestamp] $event" else "[$timestamp] $event: $detail"
        synchronized(lock) {
            runCatching {
                val file = File(dir, FILE_NAME)
                val existing = if (file.exists()) file.readLines() else emptyList()
                val updated = (existing + app.dazzit.player.stream.server.ServerLinks.redact(line)).takeLast(MAX_LINES)
                file.writeText(updated.joinToString("\n"))
            }
        }
    }

    fun readAll(context: Context): String {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return "No playback interruptions or crashes recorded yet."
        return runCatching { file.readText() }.getOrDefault("Unable to read diagnostic log.")
    }

    private val crashUrlRegex = Regex("""[a-zA-Z][a-zA-Z0-9+.-]*://[^\s"'<>]+""")
    private val crashEmailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val crashWindowsPathRegex = Regex("""[A-Za-z]:\\[^\s"'<>]+""")
    private val crashUnixPathRegex = Regex("""(?<![A-Za-z0-9])/(?:[A-Za-z0-9._@+%-]+/)+[A-Za-z0-9._@+%-]*""")
    private val crashJwtRegex = Regex("""eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{4,}""")
    private val crashBearerRegex = Regex("""\bBearer\s+\S+""", RegexOption.IGNORE_CASE)
    private val crashMixedTokenRegex = Regex("""(?<![.\w])[A-Za-z0-9+/_-]{20,}={0,2}(?![.\w])""")
    private val stackFrameLineRegex = Regex("""^\s*at\s+[A-Za-z0-9_.$<>-]+\([^)]*\)\s*$""")
    private val causedMoreLineRegex = Regex("""^\s*\.\.\.\s+\d+\s+more\s*$""")
    private val exceptionHeaderRegex = Regex("""^(\s*(?:Caused by:\s+|Suppressed:\s+)?[A-Za-z0-9_.$]+):\s*(.*)$""")

    private fun redactMessageSegment(raw: String): String {
        var s = raw
        s = crashUrlRegex.replace(s, "[redacted-url]")
        s = crashEmailRegex.replace(s, "[redacted-email]")
        s = crashBearerRegex.replace(s, "Bearer [redacted-token]")
        s = crashJwtRegex.replace(s, "[redacted-token]")
        s = crashWindowsPathRegex.replace(s, "[redacted-path]")
        s = crashUnixPathRegex.replace(s, "[redacted-path]")
        s = crashMixedTokenRegex.replace(s) { match ->
            val value = match.value
            val hasNonLetter = value.any { it in '0'..'9' || it == '+' || it == '/' || it == '_' || it == '-' || it == '=' }
            if (value.length >= 32 || hasNonLetter) "[redacted-token]" else value
        }
        return s
    }

    internal fun redactCrashText(text: String): String =
        text.lineSequence().joinToString("\n") { line ->
            if (stackFrameLineRegex.matches(line) || causedMoreLineRegex.matches(line)) {
                line
            } else {
                val header = exceptionHeaderRegex.matchEntire(line)
                if (header != null) {
                    val prefix = header.groupValues[1]
                    val message = header.groupValues[2]
                    if (message.isEmpty()) "$prefix:" else "$prefix: ${redactMessageSegment(message)}"
                } else {
                    redactMessageSegment(line)
                }
            }
        }

    fun clear(context: Context) {
        synchronized(lock) {
            runCatching {
                File(context.applicationContext.filesDir, FILE_NAME).delete()
            }
        }
    }
}
