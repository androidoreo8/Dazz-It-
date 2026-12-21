package app.dazzit.player.ui

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

internal object ReleaseCheck {
    private const val REPO = "androidoreo8/Dazz-It-"
    private val stable = Regex("v?([0-9]{1,9})[.]([0-9]{1,9})[.]([0-9]{1,9})")
    private fun version(tag: String) = stable.matchEntire(tag)?.groupValues?.drop(1)?.map { it.toInt() }
    fun state(installed: String, tag: String): AppUpdateState {
        val idle = AppUpdateState(checksEnabled = true)
        val current = version(installed) ?: return idle
        val candidate = version(tag) ?: return idle
        val i = current.indices.firstOrNull { current[it] != candidate[it] } ?: return idle
        if (candidate[i] <= current[i]) return idle
        return idle.copy(updateAvailable = true, latestVersion = tag,
            downloadUrl = "https://github.com/$REPO/releases/tag/$tag")
    }
    fun parse(json: String): String {
        val release = JSONObject(json)
        if (release.getBoolean("draft") || release.getBoolean("prerelease")) return ""
        val tag = release.getString("tag_name")
        if (version(tag) == null) return ""
        val files = release.getJSONArray("assets")
        return tag.takeIf {
            (0 until files.length()).any { i ->
                val asset = files.getJSONObject(i)
                asset.optString("state") == "uploaded" && asset.optLong("size") > 0 &&
                    asset.optString("name").endsWith(".apk", ignoreCase = true)
            }
        }.orEmpty()
    }
    fun due(now: Long, previous: Long) = previous <= 0 || now < previous || now - previous >= 86400000L
    fun fetch(): String {
        val conn = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "Dazz-It-Android")
            if (conn.responseCode == 404) return ""
            check(conn.responseCode == 200)
            val bytes = java.io.ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val chunk = ByteArray(8192)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    check(bytes.size() + n <= 524288)
                    bytes.write(chunk, 0, n)
                }
            }
            return parse(bytes.toString("UTF-8"))
        } finally { conn.disconnect() }
    }
}
