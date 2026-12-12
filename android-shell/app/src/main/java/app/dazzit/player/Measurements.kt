package app.dazzit.player

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.widget.*
import org.json.JSONArray
import uniffi.dazzit_core.measurementCurve
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** On-demand public catalogs. No scripts, account, disk mirror or audio upload. */
internal class Measurements(private val host: Activity) {
    data class Curve(val source: String, val model: String, val db: List<Float>)
    private data class Database(val name:String, val path:String)
    private data class Model(val db:Database, val name:String, val file:String)
    companion object {
        private val catalogs = linkedMapOf<Database,List<Model>>()
        var current: Curve? = null
    }

    private fun get(path: String): String {
        val conn = URL(path).openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8000
            conn.readTimeout = 12000
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            return conn.inputStream.bufferedReader().use { input ->
                val buf = CharArray(8192)
                val text = StringBuilder()
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    require(text.length+n <= 4_000_000) { "Catalog too large" }
                    text.append(buf,0,n)
                }
                text.toString().removePrefix("\uFEFF")
            }
        } finally { conn.disconnect() }
    }

    private fun <T> load(work: () -> T, done: (T) -> Unit) {
        val dialog = AlertDialog.Builder(host).setMessage("Loading from Squiglink…")
            .setNegativeButton("Cancel",null).show()
        Thread {
            val result = runCatching(work)
            host.runOnUiThread {
                if (!host.isDestroyed && !host.isFinishing && dialog.isShowing) {
                    dialog.dismiss()
                    result.onSuccess(done).onFailure {
                        Toast.makeText(host, it.message ?: "Unavailable", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    private fun <T> choose(title:String, items:List<T>, label:(T)->String, done:(T)->Unit) {
        val search = EditText(host).apply { hint = "Search"; setSingleLine() }
        val rows = ArrayAdapter<String>(host, android.R.layout.simple_list_item_1, mutableListOf<String>())
        val list = ListView(host).apply { adapter = rows }
        val panel = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            addView(search)
            addView(list,LinearLayout.LayoutParams(-1,0,1f))
        }
        val dialog = AlertDialog.Builder(host).setTitle(title).setView(panel)
            .setNegativeButton("Cancel",null).create()
        var results = items
        fun refresh() {
            val terms = search.text.toString().trim().split(" ")
            results = items.filter { item -> val s = label(item); terms.all { s.contains(it,true) } }
            rows.clear()
            rows.addAll(results.map(label))
            dialog.setTitle("$title · ${results.size}")
        }
        search.addTextChangedListener(object: android.text.TextWatcher {
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {}
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun afterTextChanged(s:android.text.Editable?) = refresh()
        })
        list.setOnItemClickListener { _,_,pos,_ -> dialog.dismiss(); done(results[pos]) }
        refresh()
        dialog.show()
        dialog.window?.setLayout(-1,(host.resources.displayMetrics.heightPixels*0.8).toInt())
    }

    fun browse(changed:()->Unit) {
        val options = listOf("Load reviewer · Squiglink", "Search loaded catalogs (${catalogs.size})", "Clear measurement", "Release catalogs")
        AlertDialog.Builder(host).setTitle("Measurement source")
            .setItems(options.toTypedArray()) { _, i ->
                when(i) {
                    0 -> load(::directory) { sites ->
                        choose("Reviewer", sites, { it.name }) { db ->
                            load({ models(db) }) { entries ->
                                catalogs[db] = entries
                                find(changed)
                            }
                        }
                    }
                    1 -> find(changed)
                    2 -> { current = null; changed() }
                    3 -> catalogs.clear()
                }
            }.show()
    }

    private fun directory(): List<Database> = buildList {
        val directory = JSONArray(get("https://squig.link/squigsites.json"))
        for (i in 0 until directory.length()) {
            val site = directory.getJSONObject(i)
            val user = site.optString("username")
            if (!user.matches(Regex("[a-zA-Z0-9-]+"))) continue
            val origin = when(site.optString("urlType")) {
                "root" -> "https://squig.link"
                "subdomain" -> "https://$user.squig.link"
                else -> continue
            }
            val dbs = site.optJSONArray("dbs") ?: continue
            for (j in 0 until dbs.length()) {
                val db = dbs.getJSONObject(j)
                val folder = db.optString("folder")
                if (folder.matches(Regex("/([a-zA-Z0-9_-]+/)*"))) {
                    add(Database("${site.optString("name",user)} · ${db.optString("type")}", "$origin${folder}data/"))
                }
            }
        }
    }

    private fun models(db: Database): List<Model> = buildList {
        val brands = JSONArray(get(db.path + "phone_book.json"))
        for (i in 0 until brands.length()) {
            val brand = brands.optJSONObject(i) ?: continue
            val phones = brand.optJSONArray("phones") ?: continue
            for (j in 0 until phones.length()) {
                val item = phones.optJSONObject(j) ?: continue
                val model = "${brand.optString("name")} ${item.optString("name")}"
                val files = item.optJSONArray("file") ?: JSONArray().put(item.optString("file"))
                for (k in 0 until files.length()) {
                    val file = files.optString(k)
                    if (file.isNotBlank() && '/' !in file) add(Model(db,model,file))
                }
            }
        }
    }

    private fun find(changed:()->Unit) {
        if (catalogs.isEmpty()) {
            Toast.makeText(host,"Load a reviewer first",Toast.LENGTH_SHORT).show()
            return
        }
        choose("Measurements",catalogs.values.flatten(), { "${it.name} · ${it.file}\n${it.db.name}" }) { item ->
            val channels = arrayOf("L","R","L1","R1","Single file")
            AlertDialog.Builder(host).setTitle(item.file).setItems(channels) { _, i ->
                val suffix = if (i == channels.lastIndex) "" else " " + channels[i]
                load({ measurementCurve(get(item.db.path+Uri.encode(item.file+suffix+".txt"))) }) { db ->
                    current = Curve(item.db.name+" · Squiglink",item.file+suffix,db)
                    changed()
                }
            }.show()
        }
    }
}
