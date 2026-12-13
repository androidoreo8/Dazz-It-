package app.dazzit.player

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract as Docs
import android.provider.MediaStore
import android.widget.Toast

internal class LibraryImport(private val host:MainActivity,private val library:MusicLibrary) {
    private val resolver=host.contentResolver
    private val roots=host.getSharedPreferences("music-folders",0)
    private val permission get()=if(android.os.Build.VERSION.SDK_INT>=33) "android.permission.READ_MEDIA_AUDIO" else "android.permission.READ_EXTERNAL_STORAGE"
    private fun note(message:String)=host.runOnUiThread {
        Toast.makeText(host.applicationContext,message,Toast.LENGTH_LONG).show()
    }
    fun addFolder() {
        host.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        },77)
    }
    fun savedFolders()=roots.all.keys.map(Uri::parse)
    fun rescanFolder(root:Uri) {
        require(roots.contains(root.toString()))
        scan(listOf(root))
    }

    fun menu() {
        AlertDialog.Builder(host).setTitle("Add music").setItems(arrayOf("Choose files","Add folder","Rescan folders","Scan device","Add files to queue")) { _,i ->
            when(i) {
                0,4 -> host.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type="audio/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true)
                },if(i==0)75 else 74)
                1 -> addFolder()
                2 -> {
                    val saved=savedFolders()
                    if(saved.isEmpty()) note("Add a folder first.") else scan(saved)
                }
                3 -> if(host.checkSelfPermission(permission)==0) device() else host.requestPermissions(arrayOf(permission),78)
            }
        }.show()
    }
    fun folder(root:Uri) {
        if(runCatching { resolver.takePersistableUriPermission(root,SavedQueue.READ) }.isFailure) {
            note("This provider did not grant lasting folder access.")
            return
        }
        roots.edit().putBoolean(root.toString(),true).apply()
        scan(listOf(root))
    }
    private fun supported(file:String)=file.substringAfterLast('.',"").lowercase() in setOf("flac","wav","wave","m4a","alac")
    private fun scan(roots:List<Uri>)=collect { found ->
        var failed=0
        for(root in roots) {
            val pending=ArrayDeque<String>()
            val seen=hashSetOf<String>()
            pending.add(Docs.getTreeDocumentId(root))
            while(pending.isNotEmpty()) {
                val id=pending.removeFirst()
                if(!seen.add(id)) continue
                runCatching {
                    val columns=arrayOf(Docs.Document.COLUMN_DOCUMENT_ID,Docs.Document.COLUMN_DISPLAY_NAME,Docs.Document.COLUMN_MIME_TYPE)
                    checkNotNull(resolver.query(Docs.buildChildDocumentsUriUsingTree(root,id),columns,null,null,null)).use { c ->
                        while(c.moveToNext()) {
                            val child=c.getString(0) ?: continue
                            if(c.getString(2)==Docs.Document.MIME_TYPE_DIR) pending.add(child)
                            else if(supported(c.getString(1).orEmpty())) found.add(Docs.buildDocumentUriUsingTree(root,child))
                        }
                    }
                }.onFailure {failed++}
            }
        }
        if(failed>0) note("Could not read $failed folders. Re-add them to restore access.")
    }
    fun device()=collect { found ->
        val base=MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        checkNotNull(resolver.query(base,arrayOf("_id","_display_name"),null,null,null)).use { c ->
            while(c.moveToNext()) if(supported(c.getString(1).orEmpty()))
                found.add(android.content.ContentUris.withAppendedId(base,c.getLong(0)))
        }
    }
    private fun collect(block:(MutableList<Uri>)->Unit) {
        note("Scanning music…")
        SavedQueue.io.execute {
            val found=mutableListOf<Uri>()
            runCatching { block(found) }.onFailure { note("Scan failed. Check audio access.") }
            if(found.isNotEmpty()) library.index(found,true) else note("No FLAC, WAV or M4A files found.")
        }
    }
}
