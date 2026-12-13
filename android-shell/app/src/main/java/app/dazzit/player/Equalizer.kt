package app.dazzit.player

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.*
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import uniffi.dazzit_core.*

private class Response(activity: Activity) : View(activity) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    var points = emptyList<Float>()
    var band = emptyList<Float>()
    var markers = emptyList<PeqBand>()
    var selected = 0
    var selectBand: (Int)->Unit = {}
    var move: (Float,Float)->Unit = { _,_ -> }
    private val left = 33*d
    private val topY = 12*d
    private val span get() = (width-left-15*d).coerceAtLeast(1f)
    private val plot get() = (height-65*d).coerceAtLeast(1f)
    private fun x(hz:Float) = left+span*(ln(hz/20f)/ln(1000f)).coerceIn(0f,1f)
    private fun y(db:Float) = topY+plot*(18f-db.coerceIn(-24f,18f))/42f
    private fun text(c:Canvas,s:String,x:Float,y:Float,color:Int) {
        pen.style = Paint.Style.FILL
        pen.textSize = 11*d
        pen.color = color
        c.drawText(s,x,y,pen)
    }
    override fun onDraw(c: Canvas) {
        c.drawColor(0xff101b26.toInt())
        val gray=0xffafc3d5.toInt()
        val green=0xff55e6c3.toInt()
        val gold=0xffffbd64.toInt()
        for (db in -24..18 step 6) {
            pen.color=if(db==0) 0xff7896af.toInt() else 0xff273d50.toInt()
            pen.strokeWidth=d
            c.drawLine(left,y(db.toFloat()),left+span,y(db.toFloat()),pen)
            text(c,db.toString(),4*d,y(db.toFloat())+4*d,gray)
        }
        for (hz in listOf(20,50,100,200,500,1000,2000,5000,10000,20000)) {
            val xx=x(hz.toFloat())
            pen.color=0xff273d50.toInt()
            c.drawLine(xx,topY,xx,topY+plot,pen)
            if (span/d>400 || hz in listOf(20,100,500,2000,10000)) {
                text(c,if(hz>=1000) "${hz/1000}k" else "$hz",xx-9*d,topY+plot+15*d,gray)
            }
        }
        fun trace(data:List<Float>,color:Int,weight:Float) {
            if (data.size<2) return
            val path=Path()
            var begin=true
            data.forEachIndexed { i,v ->
                val xx=left+span*i/data.lastIndex
                if(!v.isFinite()) begin=true
                else if(begin) { path.moveTo(xx,y(v)); begin=false }
                else path.lineTo(xx,y(v))
            }
            pen.style=Paint.Style.STROKE
            pen.color=color
            pen.strokeWidth=weight*d
            c.drawPath(path,pen)
        }
        val reference=Measurements.current
        if(reference!=null) trace(reference.db,gray,1.5f)
        if(reference!=null) AutoEq.target?.let { trace(it.db,0xffce91ff.toInt(),1.5f) }
        trace(band,gold,1.4f)
        trace(if(reference==null) points else points.mapIndexed { i,v -> v+reference.db[i] },green,2.1f)
        pen.style=Paint.Style.FILL
        markers.forEachIndexed { i,b ->
            if(i!=selected) {
                pen.color=if(b.enabled) gray else 0xff49637a.toInt()
                c.drawCircle(x(b.freqHz),y(b.gainDb),3*d,pen)
            }
        }
        markers.getOrNull(selected)?.let {
            pen.color=gold
            c.drawCircle(x(it.freqHz),y(it.gainDb),6*d,pen)
        }
        text(c, if(reference==null) "EQ + preamp" else "Predicted",5*d,height-21*d,green)
        text(c,"Band",92*d,height-21*d,gold)
        if(reference!=null) text(c,"Measured",140*d,height-21*d,gray)
        if(reference!=null && AutoEq.target!=null) text(c,"Target",206*d,height-21*d,0xffce91ff.toInt())
        val credit=reference?.source ?: "Dazz-It · EQ only"
        pen.textSize=11*d
        val creditWidth=pen.measureText(credit)
        c.save()
        if(creditWidth>width-10*d) c.scale((width-10*d)/creditWidth,1f)
        text(c,credit, (width-creditWidth-6*d).coerceAtLeast(0f),height-5*d,gray)
        c.restore()
    }
    override fun onTouchEvent(e: android.view.MotionEvent):Boolean {
        when(e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                if(e.y>topY+plot+8*d) return false
                parent.requestDisallowInterceptTouchEvent(true)
                fun dist(b:PeqBand) = kotlin.math.hypot(e.x-x(b.freqHz),e.y-y(b.gainDb))
                val i=markers.indices.minByOrNull { dist(markers[it]) }
                if(i!=null && dist(markers[i])<22*d) selectBand(i)
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val hz=20f*1000f.pow(((e.x-left)/span).coerceIn(0f,1f))
                val gain=((18f-42f*(e.y-topY)/plot).coerceIn(-12f,12f)*10).roundToInt()/10f
                move(hz,gain)
            }
            else -> parent.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
}

class Equalizer(private val ctx: Activity, private val player: Player, private val report: (String) -> Unit) {
    private companion object {
        fun flat() = PeqPreset("Custom", 0f, listOf(80, 250, 1000, 4000, 12000).map {
            PeqBand(true, FilterKind.PEAKING, it.toFloat(), 0f, 1f)
        })
        private var preset = flat()
        private var enabled = false
        private var savedRight: PeqPreset? = null
    }
    fun imported(text: String) {
        val parsed = parsePeqText("Imported", text)
        show(parsed,null)
    }
    fun show(initial: PeqPreset = preset, other: PeqPreset? = savedRight) {
        var alternate = other
        var editingRight = false
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16*resources.displayMetrics.density).roundToInt()
            setPadding(p, 0, p, p)
        }
        var edit = initial
        var selected = 0
        var loading = true
        val chart = Response(ctx)
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(chart, -1, (237*resources.displayMetrics.density).roundToInt().coerceAtMost(resources.displayMetrics.heightPixels*2/5))
            addView(ScrollView(ctx).apply { addView(box) }, LinearLayout.LayoutParams(-1,0,1f))
        }
        fun label() = TextView(ctx).also {
            it.setTextColor(0xffd7e8f5.toInt())
            it.setBackgroundColor(0xff101b26.toInt())
            it.textSize = 15f
            it.setPadding(14, 8, 14, 8)
            box.addView(it)
        }
        val preview = label()
        val reference = label()
        val measures = Measurements(ctx)
        box.addView(Button(ctx).apply {
            text = "Reviewer & model · Squiglink"
            setOnClickListener { measures.browse { chart.invalidate(); reference.text = Measurements.current?.let { "${it.model} · measured relative to 1 kHz" } ?: "EQ only" } }
        })
        fun menu(items: List<String>) = Spinner(ctx).also {
            it.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, items)
            box.addView(it)
        }
        val band = menu(edit.bands.indices.map { "Band ${it+1}" })
        val kinds = FilterKind.values()
        val type = menu(kinds.map { it.name.replace('_',' ') })
        val on = CheckBox(ctx).apply { text = "Band enabled" }
        box.addView(on)
        lateinit var draw: () -> Unit
        fun update(next: PeqBand) {
            if (loading) return
            edit = edit.copy(bands = edit.bands.mapIndexed { i, b -> if (i == selected) next else b })
            draw()
        }
        fun slider(maximum: Int, change: (Int) -> Unit) = SeekBar(ctx).also {
            it.max = maximum
            it.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(v: SeekBar, pos: Int, user: Boolean) { if (user) change(pos) }
                override fun onStartTrackingTouch(v: SeekBar) {}
                override fun onStopTrackingTouch(v: SeekBar) {}
            })
            box.addView(it)
        }
        val freqText = label()
        val freq = slider(1000) { update(edit.bands[selected].copy(freqHz = 20f*1000f.pow(it/1000f))) }
        val gainText = label()
        val gain = slider(800) { update(edit.bands[selected].copy(gainDb = (it-400)/10f)) }
        val qText = label()
        val q = slider(2000) { update(edit.bands[selected].copy(q = (0.05f*2000f.pow(it/2000f)).coerceIn(0.05f,100f))) }
        val preText = label()
        val pre = slider(240) { edit = edit.copy(preampDb = (it-240)/10f); draw() }
        draw = {
            val b = edit.bands[selected]
            val curve = eqPreview(edit)
            chart.points = curve.drop(1)
            val single = eqPreview(edit.copy(preampDb=0f,bands=listOf(b)))
            chart.band = single.drop(1).map { it-single.first() }
            chart.markers = edit.bands
            chart.selected = selected
            reference.text = Measurements.current?.let { "${it.model} · measured relative to 1 kHz" } ?: "Tap a band and drag to edit Hz and dB"
            chart.invalidate()
            preview.text = "48 kHz preview · guarded preamp %.1f dB".format(curve.first())
            freqText.text = "Frequency %.0f Hz".format(b.freqHz)
            gainText.text = "Gain %+.1f dB".format(b.gainDb)
            qText.text = "Q %.2f".format(b.q)
            preText.text = "Preamp %.1f dB".format(edit.preampDb)
        }
        fun select(index: Int) {
            loading = true
            selected = index
            val b = edit.bands[index]
            type.setSelection(kinds.indexOf(b.kind))
            on.isChecked = b.enabled
            freq.progress = (1000*ln(b.freqHz/20f)/ln(1000f)).roundToInt()
            gain.progress = (400+10*b.gainDb).roundToInt()
            q.progress = (2000*ln(b.q/0.05f)/ln(2000f)).roundToInt()
            pre.progress = (240+10*edit.preampDb).roundToInt()
            loading = false
            draw()
        }
        fun listener(change: (Int) -> Unit) = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(p: AdapterView<*>?) {}
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = change(pos)
        }
        val limit = eqBandLimit().toInt()
        val count = Button(ctx)
        fun resize(size: Int) {
            val next = edit.bands.take(size).toMutableList()
            while (next.size < size) {
                val hz = 20f*1000f.pow(next.size.toFloat()/(size-1))
                next.add(PeqBand(true, FilterKind.PEAKING, hz, 0f, 1f))
            }
            edit = edit.copy(bands=next)
            band.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, next.indices.map { "Band ${it+1}" })
            band.setSelection(size-1)
            select(size-1)
            count.text = "$size bands · change count"
        }
        count.text = "${edit.bands.size} bands · change count"
        count.setOnClickListener {
            val picker = NumberPicker(ctx).apply { minValue=1; maxValue=limit; value=edit.bands.size; wrapSelectorWheel=false }
            AlertDialog.Builder(ctx).setTitle("Bands · reducing drops the last bands")
                .setView(picker).setPositiveButton("Set") { _,_ -> picker.clearFocus(); resize(picker.value) }
                .setNegativeButton("Cancel",null).show()
        }
        box.addView(count,box.indexOfChild(band))
        chart.selectBand = { band.setSelection(it); select(it) }
        chart.move = { hz,db ->
            val b = edit.bands[selected]
            update(b.copy(freqHz=hz,gainDb=db))
            freq.progress=(1000*ln(hz/20f)/ln(1000f)).roundToInt()
            gain.progress=(400+10*db).roundToInt()
        }
        band.onItemSelectedListener = listener { if (it in edit.bands.indices) select(it) }
        type.onItemSelectedListener = listener { update(edit.bands[selected].copy(kind = kinds[it])) }
        on.setOnCheckedChangeListener { _, checked -> update(edit.bands[selected].copy(enabled = checked)) }
        select(0)
        box.addView(Button(ctx).apply {
            text = "Reset to flat"
            setOnClickListener {
                edit = edit.copy(preampDb = 0f, bands = edit.bands.map { it.copy(kind = FilterKind.PEAKING, gainDb = 0f) })
                select(selected)
            }
        })
        lateinit var dialog: AlertDialog
        val channel=Button(ctx)
        fun channelText() {
            channel.text=if(alternate==null) "Linked · split channels" else if(editingRight) "Editing R · switch to L" else "Editing L · switch to R"
        }
        channelText()
        channel.setOnClickListener {
            val next=alternate ?: edit
            alternate=edit
            editingRight=!editingRight
            edit=next
            Measurements.current=(if(editingRight) AutoEq.right else AutoEq.left) ?: Measurements.current
            resize(edit.bands.size)
            channelText()
        }
        channel.setOnLongClickListener { alternate=null;editingRight=false;channelText();true }
        box.addView(channel,box.indexOfChild(count))
        box.addView(Button(ctx).apply {
            text="AutoEQ · fit to target"
            setOnClickListener {
                AutoEq(ctx).show { l,r,source ->
                    Measurements.current=source
                    dialog.dismiss()
                    this@Equalizer.show(l,r)
                }
            }
        },box.indexOfChild(channel))
        dialog=AlertDialog.Builder(ctx).setTitle(if (enabled) "Equalizer · active" else "Equalizer · bypass")
            .setView(panel)
            .setPositiveButton("Apply") { _, _ ->
                preset = if(editingRight) alternate ?: edit else edit
                savedRight = if(editingRight) edit else alternate
                val right=savedRight
                if(right==null) player.setEq(preset) else player.setStereoEq(preset,right)
                enabled = true
                report("EQ applied · ${edit.name} · ${edit.bands.size} bands")
            }.setNegativeButton("Cancel", null)
            .setNeutralButton("Bypass") { _, _ -> player.setEq(null); enabled = false; report("EQ bypassed") }
            .show()
        dialog.window?.setLayout(-1,(ctx.resources.displayMetrics.heightPixels*0.9).toInt())
    }
}
