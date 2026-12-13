package app.dazzit.player

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.*
import uniffi.dazzit_core.*

internal class AutoEq(private val host: Activity) {
    companion object {
        var left: Measurements.Curve? = null
        var right: Measurements.Curve? = null
        var target: Measurements.Curve? = null
    }
    fun show(done:(PeqPreset, PeqPreset?, Measurements.Curve)->Unit) {
        val source = Measurements.current
        if (source == null) {
            Toast.makeText(host,"Select a reviewer measurement or import a curve first",Toast.LENGTH_LONG).show()
            return
        }
        val box=LinearLayout(host).apply { orientation=LinearLayout.VERTICAL; setPadding(36,12,36,20) }
        fun note(s:String) = TextView(host).apply { text=s; setTextColor(0xffdbebff.toInt()); box.addView(this) }
        fun check(s:String, on:Boolean=false) = CheckBox(host).apply { text=s; isChecked=on; box.addView(this) }
        fun field(label:String, initial:String):EditText {
            val row=LinearLayout(host)
            row.addView(TextView(host).apply { text=label; setTextColor(0xffdbebff.toInt()) },LinearLayout.LayoutParams(0,-2,1f))
            val value=EditText(host).apply {
                inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(initial); setSelectAllOnFocus(true); setEms(6)
            }
            row.addView(value);box.addView(row)
            return value
        }
        fun credit(c:Measurements.Curve?)=c?.let { it.model+" · "+it.source }
        note("Current · "+credit(source))
        val pinned=note("")
        fun refresh() {
            pinned.text="L · ${credit(left)?:"Current"}\nR · ${credit(right)?:"Not set"}\nTarget · ${credit(target)?:"Flat at 1 kHz"}"
        }
        refresh()
        box.addView(Button(host).apply {
            text="Local targets · import or load .txt"
            setOnClickListener { (host as MainActivity).targetFiles.show { refresh() } }
        })
        val row=LinearLayout(host)
        listOf("Set L","Set R","Target","Clear").forEachIndexed { i,name ->
            row.addView(Button(host).apply {
                text=name; isAllCaps=false
                setOnClickListener {
                    when(i) {
                        0->AutoEq.left=source
                        1->AutoEq.right=source
                        2->target=source
                        else->{AutoEq.left=null; AutoEq.right=null; target=null}
                    }
                    refresh()
                }
            }, LinearLayout.LayoutParams(0,-2,1f))
        }
        box.addView(row)
        note("Pin each curve, then return to the reviewer picker for the next. Linked mode fits L or current to both ears. Only measured points in range are fitted.")
        val split=check("Independent left and right")
        val advanced=check("Advanced · refine the fit")
        val shelves=check("Allow low and high shelves in Advanced",true)
        val bands=field("Maximum bands · 1–64","10")
        val low=field("From Hz · ≥20","20")
        val high=field("To Hz · ≤20000","8000")
        val q1=field("Minimum Q · ≥0.05","0.5")
        val q2=field("Maximum Q · ≤100","4")
        val cut=field("Maximum cut · 0–40 dB","8")
        val boost=field("Maximum boost · 0–40 dB","5")
        val strength=field("Correction · 1–100%","100")
        val status=note("48 kHz design · limits per band · review before Apply")
        val dialog=AlertDialog.Builder(host).setTitle("AutoEQ")
            .setView(ScrollView(host).apply {addView(box)})
            .setNegativeButton("Back",null).setPositiveButton("Fit",null).show()
        fun EditText.number()=text.toString().replace(',','.').toFloatOrNull() ?: Float.NaN
        val fit=dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        fit.setOnClickListener {
            val l=left?:source
            val r=if(split.isChecked) right else null
            if(split.isChecked && (AutoEq.left==null || r==null || l==r)) {
                status.text="Pin two distinct L and R measurements first"
                return@setOnClickListener
            }
            val goal=target?.db ?: List(121){0f}
            val opt=FitOptions(advanced.isChecked,shelves.isChecked,bands.text.toString().toUIntOrNull()?:0u,
                low.number(),high.number(),q1.number(),q2.number(),cut.number(),boost.number(),strength.number()/100f)
            fit.isEnabled=false
            status.text="Fitting…"
            Thread {
                val result=runCatching { fitEqualizer(l.db,goal,opt) to r?.let { fitEqualizer(it.db,goal,opt) } }
                host.runOnUiThread {
                    if(host.isDestroyed || !dialog.isShowing) return@runOnUiThread
                    fit.isEnabled=true
                    result.onFailure {status.text=it.message ?: "Check ranges and target"}
                        .onSuccess { (a,b) ->
                            fun summary(v:FitResult)="%.2f → %.2f dB RMS · %d bands".format(v.beforeDb,v.afterDb,v.preset.bands.size)
                            AlertDialog.Builder(host).setTitle("Fit error before preamp")
                                .setMessage(if(b==null) summary(a) else "L · "+summary(a)+"\nR · "+summary(b))
                                .setNegativeButton("Adjust",null)
                                .setPositiveButton("Preview") { _,_ -> dialog.dismiss();done(a.preset,b?.preset,l) }.show()
                        }
                }
            }.start()
        }
    }
}
