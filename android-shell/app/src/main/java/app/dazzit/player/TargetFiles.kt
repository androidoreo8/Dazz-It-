package app.dazzit.player

import android.app.AlertDialog
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import uniffi.dazzit_core.measurementCurve
import java.util.UUID

internal fun String.eqDisplayName():String {
    val trimmed=trim()
    return (if(trimmed.endsWith(".txt",ignoreCase=true)) trimmed.dropLast(4).trimEnd() else trimmed)
        .ifEmpty { "Imported" }
}

/** Android's document picker grants one read. Saving copies only the target text. */
internal class TargetFiles(private val host: MainActivity) {
    private val names by lazy { host.getSharedPreferences("target_names",0) }
    private var changed: (() -> Unit)?=null
    private fun notifyUser(message:String) = Toast.makeText(host,message,Toast.LENGTH_LONG).show()
    private fun use(name:String, db:List<Float>) {
        AutoEq.target=Measurements.Curve("Local target",name,db)
        changed?.invoke()
        notifyUser("Target · $name")
    }
    private fun file(id:String)=java.io.File(host.filesDir,"target-$id.txt")
    private fun worker(task:()->Unit) {
        Thread {
            runCatching(task).onFailure { error ->
                ui { notifyUser(error.message ?: "Cannot read frequency and dB columns") }
            }
        }.start()
    }
    private fun ui(task:()->Unit) = host.runOnUiThread {
        if(!host.isFinishing && !host.isDestroyed) task()
    }
    private val picker=host.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) worker {
            val resolver=host.contentResolver
            val name=(runCatching {
                resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                    if(it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: "Target.txt").eqDisplayName()
            val text=resolver.openInputStream(uri)?.bufferedReader()?.use { input ->
                val out=StringBuilder()
                val block=CharArray(8192)
                while(true) {
                    val n=input.read(block)
                    if(n<0) break
                    require(out.length+n<=2_000_000) { "Target exceeds 2 million characters" }
                    out.append(block,0,n)
                }
                out.toString()
            } ?: error("Cannot open target")
            val db=measurementCurve(text)
            ui {
                AlertDialog.Builder(host).setTitle(name)
                    .setMessage("Use for this session or save a private copy in Dazz-It? The curve is normalized at 1 kHz.")
                    .setNeutralButton("Cancel",null)
                    .setNegativeButton("Use once") { _,_ -> use(name,db) }
                    .setPositiveButton("Save & use") { _,_ ->
                        worker {
                            val id=UUID.randomUUID().toString()
                            file(id).writeText(text)
                            check(names.edit().putString(id,name).commit()) { "Failed to save target" }
                            ui { use(name,db) }
                        }
                    }.show()
            }
        }
    }

    fun show(refresh:()->Unit) {
        changed=refresh
        val list=names.all.entries.sortedBy { it.value.toString().lowercase() }
        val labels=listOf("Dazz Da Target! · AIME","Flat","Import target .txt")+list.map { it.value.toString().eqDisplayName() }
        AlertDialog.Builder(host).setTitle("Choose target")
            .setItems(labels.toTypedArray()) { _,i ->
                when(i) {
                    0 -> worker {
                        val db=host.assets.open("aime-2026.txt").bufferedReader().use { measurementCurve(it.readText()) }
                        ui {
                            AutoEq.target=Measurements.Curve("AIME Target 2026 · Created by Always In My Ears","Dazz Da Target!",db)
                            refresh()
                        }
                    }
                    2 -> picker.launch(arrayOf("text/*","application/octet-stream"))
                    1 -> { AutoEq.target=null;refresh() }
                    else -> {
                        val item=list[i-3]
                        val name=item.value.toString().eqDisplayName()
                        AlertDialog.Builder(host).setTitle(name)
                            .setPositiveButton("Use") { _,_ ->
                                worker {
                                    val db=measurementCurve(file(item.key).readText())
                                    ui { use(name,db) }
                                }
                            }.setNeutralButton("Remove copy") { _,_ ->
                                AlertDialog.Builder(host).setMessage("Remove saved copy of $name?")
                                    .setNegativeButton("Cancel",null)
                                    .setPositiveButton("Remove") { _,_ ->
                                        if(file(item.key).delete()) names.edit().remove(item.key).apply()
                                        else notifyUser("Could not remove local copy")
                                    }.show()
                            }.setNegativeButton("Cancel",null).show()
                    }
                }
            }.show()
    }
}