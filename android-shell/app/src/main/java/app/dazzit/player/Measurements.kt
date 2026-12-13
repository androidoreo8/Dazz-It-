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

    private val extras = host.getSharedPreferences("reviewer_sources", Activity.MODE_PRIVATE)
    private val cache = java.io.File(host.cacheDir, "squig-catalogs")

    private fun custom(raw:String): Database {
        val value=raw.trim().removePrefix("https://").substringBefore('?').substringBefore('#').trimEnd('/')
        val domain=value.substringBefore('/').lowercase().let { if ('.' in it) it else "$it.squig.link" }
        require(domain.matches(Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?[.]squig[.]link"))) {
            "Use a reviewer name or reviewer.squig.link URL"
        }
        val folder=value.substringAfter('/',"").removeSuffix("phone_book.json").trimEnd('/').let {
            if (it=="data") "" else it.removeSuffix("/data")
        }
        require(folder.isEmpty() || folder.matches(Regex("[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)*"))) { "Invalid catalog folder" }
        val base=if(folder.isEmpty()) domain else "$domain/$folder"
        return Database(base, "https://$base/data/")
    }

    private fun addSource(changed:()->Unit) {
        val input=EditText(host).apply { hint="reviewer.squig.link or reviewer"; setSingleLine() }
        AlertDialog.Builder(host).setTitle("Add unlisted reviewer").setView(input)
            .setMessage("Paste a Squiglink URL, including its folder if needed. Verified sources join global search on this device.")
            .setNegativeButton("Cancel",null).setPositiveButton("Check") { _,_ ->
                val raw=input.text.toString()
                load({
                    val db=custom(raw)
                    val entries=models(db)
                    check(entries.isNotEmpty()) { "No compatible models found" }
                    db to entries
                }) { (db,entries) ->
                    extras.edit().putBoolean(db.name,true).apply()
                    catalogs[db]=entries
                    find(changed)
                }
            }.show()
    }

    private fun sources():List<Database> {
        val pinned=listOf(Database("Dart · IEMs","https://dart.squig.link/data/"))+
            extras.all.keys.mapNotNull { runCatching { custom(it) }.getOrNull() }
        return (pinned+catalogs.keys).distinctBy { it.path }
    }

    // Only cache public catalog metadata. Curves are fetched on explicit selection.
    private fun book(db:Database):JSONArray {
        val key=android.util.Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256")
            .digest(db.path.toByteArray()),android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE)
        val file=java.io.File(cache,key)
        fun cached()=runCatching {
            java.util.zip.GZIPInputStream(file.inputStream()).bufferedReader().use { JSONArray(it.readText()) }
        }.getOrNull()
        if(file.isFile && System.currentTimeMillis()-file.lastModified() in 0L..86400000L) cached()?.let {return it}
        val text=get(db.path+"phone_book.json")
        val data=JSONArray(text)
        runCatching {
            cache.mkdirs()
            val tmp=java.io.File.createTempFile("cat",".tmp",cache)
            try {
                java.util.zip.GZIPOutputStream(tmp.outputStream()).bufferedWriter().use { it.write(text) }
                tmp.renameTo(file)
            } finally { tmp.delete() }
        }
        return data
    }

    private fun global(changed:()->Unit) {
        val query=EditText(host).apply { hint="Brand or model · KZ Sheen"; setSingleLine() }
        val status=TextView(host).apply {
            text="First search downloads public catalogs, including Dart. Wi-Fi recommended. Results appear as each source finishes."
            setTextColor(0xffd7e8f5.toInt())
        }
        val submit=Button(host).apply {text="Search all reviewers"}
        val panel=LinearLayout(host).apply {orientation=LinearLayout.VERTICAL;setPadding(32,10,32,10)}
        val rows=ArrayAdapter<String>(host,android.R.layout.simple_list_item_1,mutableListOf<String>())
        val list=ListView(host).apply {adapter=rows}
        panel.addView(query);panel.addView(submit);panel.addView(status)
        panel.addView(list,LinearLayout.LayoutParams(-1,0,1f))
        val dialog=AlertDialog.Builder(host).setTitle("Global measurements").setView(panel)
            .setNegativeButton("Close",null).create()
        val hits=mutableListOf<Model>()
        var workers: java.util.concurrent.ExecutorService?=null
        dialog.setOnDismissListener { workers?.shutdownNow() }
        list.setOnItemClickListener { _,_,pos,_ ->
            val hit=hits[pos]
            dialog.dismiss()
            select(hit,changed)
        }
        submit.setOnClickListener {
            val terms=query.text.toString().trim().lowercase().split(Regex("\\s+")).filter {it.isNotEmpty()}
            if(terms.sumOf {it.length}<2) {status.text="Enter at least two characters";return@setOnClickListener}
            workers?.shutdownNow()
            val pool=java.util.concurrent.Executors.newFixedThreadPool(4)
            workers=pool
            hits.clear();rows.clear()
            status.text="Looking up reviewers…"
            val known=sources()
            val loaded=catalogs.values.flatten().groupBy { it.db.path }
            val manager=host.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            manager.hideSoftInputFromWindow(query.windowToken,0)
            var checked=0
            var failed=0
            pool.execute {
                val index=runCatching {directory()}
                val all=(known+index.getOrDefault(emptyList())).distinctBy {it.path}
                host.runOnUiThread {
                    if(!dialog.isShowing || pool!==workers || host.isDestroyed) {pool.shutdownNow();return@runOnUiThread}
                    for (db in all) pool.execute {
                        val result=runCatching {
                            (loaded[db.path] ?: models(db)).filter { item ->
                                val label="${item.name} ${item.file} ${item.db.name}".lowercase()
                                terms.all { label.contains(it) }
                            }
                        }
                        host.runOnUiThread update@{
                            if(!dialog.isShowing || pool!==workers || host.isDestroyed) return@update
                            checked++
                            if(result.isFailure) failed++
                            val entries=result.getOrDefault(emptyList())
                            hits.addAll(entries)
                            if(entries.isNotEmpty()) rows.addAll(entries.map { "${it.name} · ${it.file}\n${it.db.name}" })
                            status.text="${hits.size} matches · $checked/${all.size} checked · $failed unavailable"+
                                (if(index.isFailure) " · directory offline" else "")+
                                (if(checked==all.size && hits.isEmpty()) " · Try fewer words or add a reviewer URL." else "")
                        }
                    }
                    pool.shutdown()
                }
            }
        }
        dialog.show()
        dialog.window?.setLayout(-1,(host.resources.displayMetrics.heightPixels*0.86).toInt())
    }

    fun browse(changed:()->Unit) {
        val options = listOf("Global search · all reviewers", "Add reviewer URL", "Load reviewer · Squiglink", "Search loaded catalogs (${catalogs.size})", "Clear measurement", "Release catalogs")
        AlertDialog.Builder(host).setTitle("Measurement source")
            .setItems(options.toTypedArray()) { _, i ->
                when(i) {
                    0 -> global(changed)
                    1 -> addSource(changed)
                    2 -> load({ (sources()+directory()).distinctBy { it.path } }) { sites ->
                        choose("Reviewer", sites, { it.name }) { db ->
                            load({ models(db) }) { entries ->
                                catalogs[db] = entries
                                find(changed)
                            }
                        }
                    }
                    3 -> find(changed)
                    4 -> { current = null; changed() }
                    5 -> {
                        catalogs.clear()
                        Thread { cache.listFiles()?.filter {it.isFile}?.forEach {it.delete()} }.start()
                    }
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
                "labFolder" -> "https://squig.link/lab/$user"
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
        val brands = book(db)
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
        choose("Measurements",catalogs.values.flatten(), { "${it.name} · ${it.file}\n${it.db.name}" }) { item -> select(item,changed) }
    }

    private fun select(item:Model,changed:()->Unit) {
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
