package app.dazzit.player

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.widget.*
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

internal object Catalogs {
    data class Hit(val title:String,val artist:String,val album:String="",val art:String="",val lyrics:String="",val seconds:Int=0)
    private val pool=java.util.concurrent.Executors.newFixedThreadPool(5)
    private val brain=java.util.concurrent.Executors.newSingleThreadExecutor()
    private fun fetch(url:String):String {
        val c=URL(url).openConnection() as javax.net.ssl.HttpsURLConnection
        c.connectTimeout=6500
        c.readTimeout=9000
        c.setRequestProperty("User-Agent","Dazz-It/0.1 (https://github.com/androidoreo8/Dazz-It-)")
        return try {
            val status=c.responseCode
            if(status==404) throw NoSuchElementException()
            if(status!=200) throw java.io.IOException("HTTP $status")
            c.inputStream.use { input->
                val data=java.io.ByteArrayOutputStream()
                val buffer=ByteArray(16384)
                while(true) {
                    val n=input.read(buffer)
                    if(n<0) break
                    check(data.size()+n<=5*1024*1024)
                    data.write(buffer,0,n)
                }
                data.toString("UTF-8")
            }
        } finally {c.disconnect()}
    }
    private fun JSONArray.rows()=(0 until minOf(length(),30)).mapNotNull {optJSONObject(it)}
    private fun JSONObject.field(k:String)=if(isNull(k)) "" else optString(k)
    private fun lrc(row:JSONObject)=Hit(row.field("trackName"),row.field("artistName"),row.field("albumName"),
        lyrics=row.field("syncedLyrics").ifBlank {row.field("plainLyrics")},seconds=row.optInt("duration"))
    private fun brainz(t:String,a:String):List<Hit> {
        fun clean(s:String)=s.replace(Regex("[^\\p{L}\\p{N} ]")," ").trim()
        val q="recording:\""+clean(t)+"\""+if(a.isBlank()) "" else " AND artist:\""+clean(a)+"\""
        return JSONObject(fetch("https://musicbrainz.org/ws/2/recording/?fmt=json&limit=8&query="+Uri.encode(q)))
            .getJSONArray("recordings").rows().flatMap { r ->
                val who=r.optJSONArray("artist-credit")?.optJSONObject(0)?.field("name").orEmpty()
                r.optJSONArray("releases")?.rows().orEmpty().take(4).map {
                    Hit(r.field("title"),who,it.field("title"),"https://coverartarchive.org/release/"+it.field("id")+"/front-500")
                }.ifEmpty {listOf(Hit(r.field("title"),who))}
            }
    }
    fun search(host:Activity,t:String,a:String,words:Boolean,duration:Int=0,select:(String,Hit)->Unit) {
        if(t.isBlank()) {Toast.makeText(host,"Enter a title",Toast.LENGTH_SHORT).show();return}
        val query=Uri.encode("$t $a".trim())
        val jobs=linkedMapOf<String,()->List<Hit>>()
        if(words) {
            jobs["LRCLIB"]={JSONArray(fetch("https://lrclib.net/api/search?q=$query")).rows().map(::lrc)}
            if(a.isNotBlank()) {
                jobs["Karalyr"]={listOf(lrc(JSONObject(fetch("https://karalyr.com/api/get?artist_name="+Uri.encode(a)+"&track_name="+Uri.encode(t)))))}
                jobs["lyrics.ovh"]={listOf(Hit(t,a,lyrics=JSONObject(fetch("https://api.lyrics.ovh/v1/"+Uri.encode(a)+"/"+Uri.encode(t))).field("lyrics")))}
            }
        } else {
            jobs["MusicBrainz"]={brainz(t,a)}
            jobs["Deezer"]={JSONObject(fetch("https://api.deezer.com/search?q=$query&limit=10")).getJSONArray("data").rows().map {
                val art=it.getJSONObject("album")
                val url=art.field("cover_big").takeIf { u->Uri.parse(u).host?.endsWith(".dzcdn.net")==true && u.startsWith("https://") }.orEmpty()
                Hit(it.field("title"),it.getJSONObject("artist").field("name"),art.field("title"),url)
            }}
            jobs["iTunes"]={JSONObject(fetch("https://itunes.apple.com/search?entity=song&limit=10&term=$query")).getJSONArray("results").rows().map {
                Hit(it.field("trackName"),it.field("artistName"),it.field("collectionName"))
            }}
        }
        val panel=LinearLayout(host).apply {orientation=LinearLayout.VERTICAL;setPadding(32,16,32,16)}
        val status=TextView(host)
        panel.addView(status)
        val progress=jobs.keys.associateWith {"…"}.toMutableMap()
        fun update(){status.text=progress.entries.joinToString("  ·  "){"${it.key} ${it.value}"}}
        update()
        val dialog=AlertDialog.Builder(host).setTitle(if(words)"Choose lyrics" else "Choose release")
            .setView(ScrollView(host).apply {addView(panel)}).setNegativeButton("Back",null).show()
        for((name,job) in jobs) {
            (if(name=="MusicBrainz") brain else pool).execute {
                val result=runCatching {job().filter { !words || (it.lyrics.isNotBlank() && it.lyrics.length<=524288) }
                    .distinct().sortedBy { if(duration>0) kotlin.math.abs(it.seconds-duration) else 0 }}
                host.runOnUiThread {
                    if(!dialog.isShowing || host.isDestroyed) return@runOnUiThread
                    val hits=result.getOrNull().orEmpty()
                    progress[name]=when(val e=result.exceptionOrNull()){
                        null -> hits.size.toString()
                        is NoSuchElementException -> "0"
                        is java.net.SocketTimeoutException -> "timeout"
                        else -> e.message?.takeIf {it.startsWith("HTTP ")} ?: "unavailable"
                    }
                    update()
                    for(hit in hits) panel.addView(Button(host).apply {
                        isAllCaps=false
                        val kind=if(!words) "" else if(Regex("\\[\\d+:\\d+").containsMatchIn(hit.lyrics)) " · Synced" else " · Plain"
                        val length=if(hit.seconds>0) " · %d:%02d".format(hit.seconds/60,hit.seconds%60) else ""
                        text="${hit.title} · ${hit.artist}\n${hit.album} · $name$kind$length"
                        setOnClickListener {dialog.dismiss();select(name,hit)}
                    })
                }
                if(name=="MusicBrainz") Thread.sleep(1100)
            }
        }
    }
}
