package app.dazzit.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** The document provider owns the files. Only queue membership and display names live here. */
internal class SavedQueue(private val host: Activity, private val report: (String) -> Unit) {
    companion object {
        val io = Executors.newSingleThreadExecutor()
        const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION
    }

    private val prefs = host.getSharedPreferences("queue", Activity.MODE_PRIVATE)
    private val resolver = host.contentResolver
    private data class Entry(val uri: Uri, val name: String)

    fun contains(uri: Uri) = read().any { it.uri == uri }

    private fun read(): MutableList<Entry> {
        val json = JSONArray(prefs.getString("tracks", "[]") ?: "[]")
        return MutableList(json.length()) {
            val row = json.getJSONObject(it)
            Entry(Uri.parse(row.getString("uri")), row.getString("name"))
        }
    }

    private fun save(rows: List<Entry>): Boolean {
        val json = JSONArray()
        rows.forEach { json.put(JSONObject().put("uri", it.uri.toString()).put("name", it.name)) }
        return prefs.edit().putString("tracks", json.toString()).commit()
    }

    private fun ui(action: () -> Unit) = host.runOnUiThread {
        if (!host.isFinishing && !host.isDestroyed) action()
    }

    private fun notice(text:String) {
        report(text)
        android.widget.Toast.makeText(host,text,android.widget.Toast.LENGTH_LONG).show()
    }

    fun add(uris: List<Uri>) {
        io.execute {
            val rows = read()
            val before = rows.size
            for (uri in uris.distinct()) {
                if (rows.size >= 32) break
                if (rows.any { it.uri == uri }) continue
                try {
                    if(!MusicLibrary.contains(host,uri)) resolver.takePersistableUriPermission(uri, READ)
                } catch (_: SecurityException) {
                    continue
                }
                val name = runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull() ?: uri.lastPathSegment ?: "Audio"
                rows.add(Entry(uri, name))
            }
            if (!save(rows)) return@execute ui { report("Queue save failed.") }
            ui { notice("Added ${rows.size-before} of ${uris.size} · ${rows.size}/32 saved. Duplicates, overflow and temporary access skipped.") }
        }
    }

    fun show(play: (List<Uri>, Boolean) -> Unit) {
        io.execute {
            val rows = read()
            ui {
                if (rows.isEmpty()) {
                    notice("Queue empty · use Add music to queue.")
                } else {
                    AlertDialog.Builder(host).setTitle("Queue · tap a track to edit")
                        .setItems(rows.mapIndexed { i, r -> "${i+1}   ${r.name}" }.toTypedArray()) { _, i ->
                            edit(rows[i], i, rows.size, play)
                        }
                        .setNegativeButton("Close", null)
                        .setNeutralButton("Android") { _, _ -> play(rows.map { it.uri }, false) }
                        .setPositiveButton("TP65 · DAC gain") { _, _ -> play(rows.map { it.uri }, true) }
                        .show()
                }
            }
        }
    }

    private fun edit(entry: Entry, index: Int, size: Int, play: (List<Uri>, Boolean) -> Unit) {
        val choices = buildList {
            if (index > 0) add("Move up")
            if (index + 1 < size) add("Move down")
            add("Remove from queue")
        }
        AlertDialog.Builder(host).setTitle(entry.name)
            .setNegativeButton("Back") { _, _ -> show(play) }
            .setItems(choices.toTypedArray()) { _, choice ->
                io.execute {
                    val rows = read()
                    if (rows.getOrNull(index) == entry) {
                        rows.removeAt(index)
                        when (choices[choice]) {
                            "Move up" -> rows.add(index - 1, entry)
                            "Move down" -> rows.add(index + 1, entry)
                        }
                        if (!save(rows)) return@execute ui { report("Queue save failed.") }
                        if (entry !in rows && !MusicLibrary.contains(host, entry.uri)) runCatching {
                            resolver.releasePersistableUriPermission(entry.uri, READ)
                        }
                    }
                    show(play)
                }
            }.show()
    }
}
