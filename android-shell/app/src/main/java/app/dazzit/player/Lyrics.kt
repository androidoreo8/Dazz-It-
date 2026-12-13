package app.dazzit.player

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.widget.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.dazzit_core.inspectMusic
import uniffi.dazzit_core.parseLrc

internal class Lyrics(private val host:MainActivity) {
    private val prefs=host.getSharedPreferences("lyrics",0)
    private val library=host.getSharedPreferences("library",0)
    var revision by mutableIntStateOf(0)
        private set
    private fun key(uri:Uri)=java.util.UUID.nameUUIDFromBytes(uri.toString().toByteArray()).toString()
    private fun file(uri:Uri)=java.io.File(host.filesDir,"lyrics-"+key(uri))
    fun offset(uri:Uri)=prefs.getInt(key(uri),0)
    fun setOffset(uri:Uri,ms:Int) {prefs.edit().putInt(key(uri),ms.coerceIn(-30000,30000)).apply()}
    fun read(uri:Uri):Pair<String,String> {
        val path=file(uri)
        if(path.exists()) {
            val item=JSONObject(path.readText())
            return item.getString("source") to item.getString("text")
        }
        val text=host.contentResolver.openFileDescriptor(uri,"r")?.use {inspectMusic(it.fd)?.lyrics}.orEmpty()
        return "Embedded" to text
    }
    private fun note(text:String)=host.runOnUiThread {Toast.makeText(host,text,Toast.LENGTH_LONG).show()}
    private fun save(uri:Uri,source:String,load:()->String) {
        SavedQueue.io.execute {
            runCatching {
                val text=load().trim()
                require(text.isNotBlank() && text.length<=524288)
                val tmp=java.io.File.createTempFile("lyrics",".tmp",host.filesDir)
                try {
                    tmp.writeText(JSONObject().put("source",source).put("text",text).toString())
                    check(tmp.renameTo(file(uri)))
                } finally {tmp.delete()}
                host.runOnUiThread {setOffset(uri,0);revision++;note("Lyrics saved · $source")}
            }.onFailure {note("Could not save lyrics. Use UTF-8 LRC or TXT under 512 KB.")}
        }
    }
    fun result(doc:Uri?) {
        val track=prefs.getString("pending",null) ?: return
        prefs.edit().remove("pending").apply()
        if(doc!=null) save(Uri.parse(track),"Local file") {
            host.contentResolver.openInputStream(doc)!!.bufferedReader().use {
                val sb=StringBuilder()
                val chars=CharArray(4096)
                while(true) {
                    val n=it.read(chars)
                    if(n<0) break
                    sb.append(chars,0,n)
                    require(sb.length<=524288)
                }
                sb.toString()
            }
        }
    }
    fun menu(uri:Uri) {
        val row=JSONObject(library.getString(uri.toString(),"{}") ?: "{}")
        val panel=LinearLayout(host).apply {orientation=LinearLayout.VERTICAL;setPadding(36,8,36,8)}
        fun field(label:String,value:String)=EditText(host).apply {hint=label;setText(value);isSingleLine=true;panel.addView(this)}
        val name=row.optString("title",uri.lastPathSegment?.substringAfterLast('/').orEmpty())
        val title=field("Title",name.replace(Regex("(?i)\\.(flac|wav|m4a|alac)$"),""))
        val artist=field("Artist",row.optString("artist"))
        panel.addView(TextView(host).apply {text="Search sends title and artist to LRCLIB, Karalyr and lyrics.ovh. Add an artist to search all three."})
        AlertDialog.Builder(host).setTitle("Lyrics").setView(panel).setNegativeButton("Cancel",null)
            .setNeutralButton("Import file") {_,_->
                prefs.edit().putString("pending",uri.toString()).apply()
                host.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE);type="*/*"
                },81)
            }.setPositiveButton("Search") {_,_->
                Catalogs.search(host,title.text.toString().trim(),artist.text.toString().trim(),true,
                    if(Playback.uri==uri) (Playback.duration/1000).toInt() else 0) {source,hit->
                    val preview=TextView(host).apply {text=hit.lyrics.take(1800);setPadding(36,12,36,12)}
                    AlertDialog.Builder(host).setTitle(source).setView(ScrollView(host).apply {addView(preview)})
                        .setNegativeButton("Cancel",null).setPositiveButton("Save offline") {_,_->save(uri,source){hit.lyrics}}.show()
                }
            }.show()
    }
}

@Composable
internal fun LyricPanel(lyrics:Lyrics,uri:Uri,modifier:Modifier) {
    val version=lyrics.revision
    var shift by remember(uri,version) {mutableIntStateOf(lyrics.offset(uri))}
    val result by produceState<Triple<String,String,List<uniffi.dazzit_core.LyricLine>>?>(null,uri,version) {
        value=null
        value=withContext(Dispatchers.IO) {
            runCatching {
                val (source,text)=lyrics.read(uri)
                Triple(source,text,parseLrc(text))
            }.getOrElse {Triple("","",emptyList())}
        }
    }
    Column(modifier) {
        val (source,text,lines)=result ?: return@Column
        val synced=lines.isNotEmpty()
        if(synced) {
            val state=rememberLazyListState()
            val ms=Playback.elapsed
            val now=(if(Playback.tuning) ms*54/55 else ms)-shift
            val index=lines.indexOfLast {it.ms.toLong()<=now}
            LaunchedEffect(index,uri,version) {state.animateScrollToItem((index-2).coerceAtLeast(0))}
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=state) {
                items(lines.size) { i ->
                    val line=lines[i]
                    Text(line.text,Modifier.fillMaxWidth().clickable {
                        val target=(line.ms.toLong()+shift).coerceAtLeast(0)
                        Playback.seek(if(Playback.tuning) target*55/54 else target)
                    }.padding(vertical=8.dp),textAlign=TextAlign.Center,
                        style=MaterialTheme.typography.titleLarge,
                        color=if(i==index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else Text(text.ifBlank {"No lyrics yet"},Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),textAlign=TextAlign.Center)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick={lyrics.menu(uri)}) {Text(if(text.isEmpty()) "Find or import lyrics" else source)}
            if(synced) {
                fun move(ms:Int){shift=ms.coerceIn(-30000,30000);lyrics.setOffset(uri,shift)}
                TextButton(onClick={move(shift-100)}) {Text("−100")}
                TextButton(onClick={move(0)}) {Text("$shift ms")}
                TextButton(onClick={move(shift+100)}) {Text("+100")}
            }
        }
    }
}
