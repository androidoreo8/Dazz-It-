package app.dazzit.player

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.*
import java.io.File
import java.net.URL
import org.json.JSONObject
import uniffi.dazzit_core.TagEdit
import uniffi.dazzit_core.tagCopy

internal class TagEditor(private val host:MainActivity) {
    companion object {
        private val web=java.util.concurrent.Executors.newSingleThreadExecutor()
        fun art(ctx:Context,uri:Uri)=File(ctx.filesDir,"cover-"+java.util.UUID.nameUUIDFromBytes(uri.toString().toByteArray()))
    }
    private val prefs=host.getSharedPreferences("library",0)
    private val resolver=host.contentResolver
    private var picture:((ByteArray)->Unit)?=null
    private var export:((Uri)->Unit)?=null

    private fun note(msg:String)=host.runOnUiThread {
        Toast.makeText(host.applicationContext,msg,Toast.LENGTH_LONG).show()
    }
    private fun task(block:()->Unit) {
        SavedQueue.io.execute {runCatching(block).onFailure {note(it.message ?: "Could not edit track")}}
    }
    private fun limited(stream:java.io.InputStream):ByteArray=stream.use {
        val out=java.io.ByteArrayOutputStream()
        val buf=ByteArray(16384)
        while(true) {
            val n=it.read(buf)
            if(n<0) break
            require(out.size()+n<=8*1024*1024) {"Image or response exceeds 8 MB"}
            out.write(buf,0,n)
        }
        out.toByteArray()
    }
    fun result(code:Int,uri:Uri?) {
        if(code==79) {
            val apply=picture
            if(uri!=null && apply!=null) task { apply(limited(checkNotNull(resolver.openInputStream(uri)))) }
        } else {
            val save=export
            export=null
            if(uri!=null && save!=null) save(uri)
        }
    }
    private fun get(url:String):ByteArray {
        val c=URL(url).openConnection() as javax.net.ssl.HttpsURLConnection
        c.connectTimeout=10000
        c.readTimeout=15000
        c.setRequestProperty("User-Agent","Dazz-It/0.1 (https://github.com/androidoreo8/Dazz-It-)")
        return try { limited(c.inputStream) } finally { c.disconnect() }
    }
    fun open(uri:Uri) {
        val row=JSONObject(prefs.getString(uri.toString(),"{}") ?: "{}")
        val file=row.optString("file","Audio")
        val box=LinearLayout(host).apply {orientation=LinearLayout.VERTICAL;setPadding(32,8,32,8)}
        fun field(label:String,value:String)=EditText(host).apply {
            hint=label;setText(value);isSingleLine=true;box.addView(this)
        }
        val title=field("Title",row.optString("title",file).let {if(it==file) it.substringBeforeLast('.') else it})
        val artist=field("Artist",row.optString("artist"))
        val album=field("Album",row.optString("album"))
        val preview=ImageView(host).apply {adjustViewBounds=true;maxHeight=(host.resources.displayMetrics.density*170).toInt()}
        box.addView(preview)
        var image:ByteArray?=null
        val dialog=AlertDialog.Builder(host).setTitle("Tags & cover").setView(ScrollView(host).apply {addView(box)})
            .setNegativeButton("Cancel",null).setPositiveButton("Save in app",null).setNeutralButton("Export copy",null).create()
        val display:(ByteArray)->Unit={ bytes ->
            val opts=BitmapFactory.Options().apply {inJustDecodeBounds=true}
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
            require(opts.outMimeType in listOf("image/jpeg","image/png") && opts.outWidth>0 && opts.outHeight>0) {"Choose a JPEG or PNG"}
            opts.inJustDecodeBounds=false
            while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>600) opts.inSampleSize*=2
            val bmp=checkNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts))
            host.runOnUiThread {if(dialog.isShowing) {image=bytes;preview.setImageBitmap(bmp)}}
        }
        picture=display
        dialog.setOnDismissListener {picture=null}
        fun button(label:String,action:()->Unit)=Button(host).apply {
            text=label;setOnClickListener {action()};box.addView(this)
        }
        button("Choose cover") {
            host.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type="image/*";addCategory(Intent.CATEGORY_OPENABLE)
            },79)
        }
        var artUrl=""
        val cover=button("Load cover") {
            val url=artUrl
            if(url.isNotEmpty()) web.execute {
                runCatching { display(get(url)) }.onFailure {note("No cover available for this release")}
            }
        }
        cover.isEnabled=false
        button("Search all catalogs") {
            Catalogs.search(host,title.text.toString().trim(),artist.text.toString().trim(),false) {source,hit->
                title.setText(hit.title);artist.setText(hit.artist);album.setText(hit.album)
                artUrl=hit.art
                cover.isEnabled=artUrl.isNotBlank()
                cover.text=when {
                    !cover.isEnabled -> "No artwork link"
                    source=="MusicBrainz" -> "Load cover · Cover Art Archive"
                    else -> "Load cover · $source"
                }
            }
        }
        fun edit()=TagEdit(title.text.toString().trim(),artist.text.toString().trim(),album.text.toString().trim(),image)
        dialog.show()
        val local=art(host,uri)
        if(local.exists()) task {display(local.readBytes())}
        else task {
            val reader=android.media.MediaMetadataRetriever()
            val embedded=try {
                reader.setDataSource(host,uri)
                reader.embeddedPicture
            } catch(_:Exception) {null} finally {reader.release()}
            if(embedded!=null && embedded.size<=8*1024*1024) {
                val options=BitmapFactory.Options().apply { inSampleSize=8 }
                val bmp=BitmapFactory.decodeByteArray(embedded,0,embedded.size,options)
                host.runOnUiThread {if(dialog.isShowing && image==null && bmp!=null) preview.setImageBitmap(bmp)}
            }
        }
        dialog.getButton(-1).setOnClickListener {
            val tags=edit()
            if(tags.title.isBlank()) {title.error="Enter a title";return@setOnClickListener}
            task {
                val fresh=JSONObject(checkNotNull(prefs.getString(uri.toString(),null)))
                val tech=fresh.optString("tech",fresh.optString("detail").split(" · ").filter {
                    it.endsWith(" Hz") || it.endsWith(" bit") || ':' in it
                }.joinToString(" · "))
                fresh.put("title",tags.title).put("artist",tags.artist).put("album",tags.album).put("edited",true)
                    .put("detail",listOf(tags.artist,tags.album,tech).filter {it.isNotBlank()}.joinToString(" · "))
                tags.cover?.let { data ->
                    val tmp=File.createTempFile("art",".tmp",host.filesDir)
                    try {tmp.writeBytes(data);check(tmp.renameTo(local))} finally {tmp.delete()}
                }
                check(prefs.edit().putString(uri.toString(),fresh.toString()).commit())
                host.runOnUiThread {coverRevision.longValue++;dialog.dismiss();note("Library updated")}
            }
        }
        dialog.getButton(-3).setOnClickListener {
            val tags=edit()
            export={dest->task {
                require(dest!=uri) {"Choose a new file"}
                val tmp=File.createTempFile("export","."+file.substringAfterLast('.',"flac").take(8),host.cacheDir)
                try {
                    checkNotNull(resolver.openInputStream(uri)).use {src->tmp.outputStream().use {src.copyTo(it)}}
                    tagCopy(tmp.absolutePath,tags)
                    checkNotNull(resolver.openOutputStream(dest,"wt")).use {out->tmp.inputStream().use {it.copyTo(out)}}
                    note("Exported tagged copy")
                } finally {tmp.delete()}
            }}
            host.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type=resolver.getType(uri) ?: "application/octet-stream"
                putExtra(Intent.EXTRA_TITLE,"Edited - $file")
            },80)
        }
    }
}
