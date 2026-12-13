package app.dazzit.player

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.widget.*
import org.json.JSONObject
import uniffi.dazzit_core.inspectMusic

internal class MusicLibrary(
    private val host: MainActivity,
    private val queue: SavedQueue,
    private val report: (String) -> Unit,
    private val play: (List<Uri>, Boolean) -> Unit,
    private val select: (List<Uri>,Int) -> Unit
) {
    companion object {
        fun contains(host: Activity, uri: Uri) =
            host.getSharedPreferences("library", Activity.MODE_PRIVATE).contains(uri.toString())
    }

    private val prefs = host.getSharedPreferences("library", Activity.MODE_PRIVATE)
    private val resolver = host.contentResolver
    data class Song(val uri: Uri, val title: String, val detail: String, val file: String) {
        override fun toString() = if (detail.isBlank()) title else "$title\n$detail"
    }

    private fun ui(block: () -> Unit) = host.runOnUiThread {
        if (!host.isFinishing && !host.isDestroyed) block()
    }

    // Serialized with queue edits so removing either reference preserves the other's grant.
    fun index(input: List<Uri>, inherited:Boolean=false) {
        report("Reading metadata for ${input.size} files…")
        SavedQueue.io.execute {
            var count = 0
            val edit = prefs.edit()
            fun identity(uri:Uri):String {
                if(uri.authority=="media") return uri.toString()
                val media=if(android.os.Build.VERSION.SDK_INT>=29) runCatching {
                    android.provider.MediaStore.getMediaUri(host,uri)
                }.getOrNull() else null
                return media?.toString() ?: runCatching {
                    uri.authority+":"+android.provider.DocumentsContract.getDocumentId(uri)
                }.getOrDefault(uri.toString())
            }
            val known=mutableMapOf<String,String>()
            for((key,value) in prefs.all) {
                val id=JSONObject(value as String).optString("identity").ifEmpty {identity(Uri.parse(key))}
                known[id]=key
            }
            for (uri in input.distinct()) {
                val id=identity(uri)
                if(known[id]!=null && known[id]!=uri.toString()) continue
                try {
                    if(!inherited) resolver.takePersistableUriPermission(uri, SavedQueue.READ)
                } catch (_: SecurityException) {
                    continue
                }
                val file = runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull() ?: uri.lastPathSegment ?: "Audio"
                val tags = runCatching {
                    resolver.openFileDescriptor(uri, "r")?.use { inspectMusic(it.fd) }
                }.getOrNull()
                if(inherited && tags==null) continue
                val details = if (tags == null) "Metadata unavailable" else buildList {
                    if (tags.artist.isNotBlank()) add(tags.artist)
                    if (tags.album.isNotBlank()) add(tags.album)
                    if (tags.sampleRate > 0u) add("${tags.sampleRate} Hz")
                    if (tags.bits.toInt() > 0) add("${tags.bits} bit")
                    val s = tags.seconds.toLong()
                    if (s > 0) add("%d:%02d".format(s / 60, s % 60))
                }.joinToString(" · ")
                val title = tags?.title?.takeIf { it.isNotBlank() } ?: file
                val key=uri.toString()
                val row=JSONObject(prefs.getString(key,"{}") ?: "{}")
                val tech=details.split(" · ").takeLastWhile { it.endsWith(" Hz") || it.endsWith(" bit") || ':' in it }.joinToString(" · ")
                row.put("identity",id).put("tech",tech).put("file",file)
                if(!row.optBoolean("edited")) row.put("title",title).put("artist",tags?.artist.orEmpty())
                    .put("album",tags?.album.orEmpty()).put("detail",details)
                edit.putString(key,row.toString())
                known[id]=key
                count++
            }
            val ok = edit.commit()
            ui {
                val msg=if(ok) "Indexed $count of ${input.size} · ${prefs.all.size} in library" else "Library save failed."
                Toast.makeText(host,msg,Toast.LENGTH_LONG).show()
                report(msg)
            }
        }
    }

    fun observe(listener:android.content.SharedPreferences.OnSharedPreferenceChangeListener) = prefs.registerOnSharedPreferenceChangeListener(listener)
    fun forget(listener:android.content.SharedPreferences.OnSharedPreferenceChangeListener) = prefs.unregisterOnSharedPreferenceChangeListener(listener)
    fun loadSongs(done:(List<Song>)->Unit) {
        SavedQueue.io.execute {
            val songs = prefs.all.mapNotNull { (key, value) ->
                runCatching {
                    val row = JSONObject(value as String)
                    Song(Uri.parse(key), row.getString("title"), row.getString("detail"), row.getString("file"))
                }.getOrNull()
            }.sortedBy { it.title.lowercase() }
            ui { done(songs) }
        }
    }

    fun show(query:String="") {
        loadSongs { songs ->
            run {
                if (songs.isEmpty()) report("Use Index music files to start your library.")
                else browse(songs, query)
            }
        }
    }

    private fun browse(songs: List<Song>, query: String) {
        val search = EditText(host).apply {
            hint = "Title, artist, album or filename"
            setSingleLine()
            setText(query)
        }
        val rows = ArrayAdapter<Song>(host, android.R.layout.simple_list_item_1, mutableListOf<Song>())
        val list = ListView(host).apply { adapter = rows }
        val panel = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            addView(search)
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val dialog = AlertDialog.Builder(host).setTitle("Music library").setView(panel)
            .setNegativeButton("Close", null).create()
        fun refresh() {
            val key = search.text.toString().trim()
            rows.clear()
            rows.addAll(songs.filter { it.toString().contains(key, true) || it.file.contains(key, true) })
            dialog.setTitle("Music library · ${rows.count} tracks")
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        list.setOnItemClickListener { _, _, i, _ ->
            val song = rows.getItem(i) ?: return@setOnItemClickListener
            dialog.dismiss()
            playNow(song,List(rows.count){checkNotNull(rows.getItem(it))})
        }
        refresh()
        dialog.show()
        dialog.window?.setLayout(-1, (host.resources.displayMetrics.heightPixels * 0.8).toInt())
    }

    fun playNow(song: Song, order:List<Song>) {
        val index=order.indexOfFirst { it.uri==song.uri }
        if(index>=0) select(order.map {it.uri},index)
    }

    fun actions(song: Song, query: String?=null) {
        AlertDialog.Builder(host).setTitle(song.file)
            .setItems(arrayOf("Play · Android", "Play · TP65 at DAC gain", "Add to saved queue", "Edit tags & cover", "Lyrics", "Remove from library")) { _, i ->
                when (i) {
                    0, 1 -> play(listOf(song.uri), i == 1)
                    2 -> queue.add(listOf(song.uri))
                    3 -> host.editor.open(song.uri)
                    4 -> host.lyrics.menu(song.uri)
                    5 -> SavedQueue.io.execute {
                        if (prefs.edit().remove(song.uri.toString()).commit()) {
                            if (!queue.contains(song.uri)) runCatching {
                                resolver.releasePersistableUriPermission(song.uri, SavedQueue.READ)
                            }
                            if(query!=null) show(query) else ui { report("Removed from library") }
                        } else ui { report("Library update failed.") }
                    }
                }
            }.setNegativeButton("Back") { _, _ -> if(query!=null) show(query) }.show()
    }
}
