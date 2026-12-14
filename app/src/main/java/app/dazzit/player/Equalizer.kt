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
    private val preferences=activity.getSharedPreferences("peq_graph",Activity.MODE_PRIVATE)
    private val roles=listOf("Result","Selected band","Measurement","Target")
    private val swatches=listOf("#FFB347","#65E5CE","#BBCADA","#D2A1FF","#FF7899","#78B7FF","#D4ED68","#FFF1BD").map { Color.parseColor(it) }
    private var colors=roles.indices.map { preferences.getInt("curve$it",swatches[it]) }.toMutableList()

    fun customize() {
        val original=colors.toMutableList()
        val body=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL; setPadding(24,16,24,16);setBackgroundColor(0xff101b26.toInt()) }
        val buttons=mutableListOf<Button>()
        fun refresh() {
            buttons.forEachIndexed { i,b ->
                b.text="●  "+roles[i]
                b.setTextColor(colors[i])
            }
            invalidate()
        }
        roles.forEachIndexed { i,role ->
            val button=Button(context).apply {
                isAllCaps=false
                setBackgroundColor(0xff101b26.toInt())
                setOnClickListener {
                    val options=swatches.map { color ->
                        android.text.SpannableString("●   #%06X".format(color and 0xffffff)).apply {
                            setSpan(android.text.style.ForegroundColorSpan(color),0,1,0)
                        }
                    }
                    AlertDialog.Builder(context).setTitle(role).setItems(options.toTypedArray<CharSequence>()) { _,j ->
                        val taken=colors.indexOf(swatches[j])
                        if(taken>=0) colors[taken]=colors[i]
                        colors[i]=swatches[j]
                        refresh()
                    }.show()
                }
            }
            buttons.add(button)
            body.addView(button)
        }
        val actions=LinearLayout(context)
        fun action(title:String,run:()->Unit) {
            actions.addView(Button(context).apply { text=title;isAllCaps=false;setOnClickListener {run()} },
                LinearLayout.LayoutParams(0,-2,1f))
        }
        action("Shuffle") {
            var next=swatches.shuffled().take(4)
            while(next==colors) next=swatches.shuffled().take(4)
            colors=next.toMutableList()
            refresh()
        }
        action("Reset") {colors=swatches.take(4).toMutableList();refresh()}
        body.addView(actions)
        refresh()
        var saved=false
        AlertDialog.Builder(context).setTitle("Graph colors")
            .setView(ScrollView(context).apply { addView(body) })
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Save") { _,_ ->
                val editor=preferences.edit()
                colors.forEachIndexed { i,v->editor.putInt("curve$i",v) }
                editor.apply()
                saved=true
            }.setOnDismissListener { if(!saved) {colors=original;invalidate()} }.show()
    }

    var points = emptyList<Float>()
    var band = emptyList<Float>()
    var markers = emptyList<PeqBand>()
    var selected = 0
    var endDrag: ()->Unit = {}
    var selectBand: (Int)->Unit = {}
    var move: (Float,Float)->Unit = { _,_ -> }
    private val left = 33*d
    private val topY = 12*d
    private val span get() = (width-left-15*d).coerceAtLeast(1f)
    private val plot get() = (height-65*d).coerceAtLeast(1f)
    private fun x(hz:Float) = left+span*(ln(hz/20f)/ln(1000f)).coerceIn(0f,1f)
    // Display transform only. Neither the preset nor the samples are modified.
    private var align=preferences.getBoolean("align",true)
    private var anchor=preferences.getInt("anchorHz",1000)
    private var level=preferences.getInt("referenceDb",0)
    private var division=preferences.getInt("stepDb",6)
    private var axisStart=Float.NaN
    private var startStep=6
    private var center=0f
    private var effectiveHz=1000
    private val steps=listOf(1,2,3,4,5,6,8,10,12,15,20)
    private fun saveScale() {
        preferences.edit().putBoolean("align",align).putInt("anchorHz",anchor)
            .putInt("referenceDb",level).putInt("stepDb",division).apply()
        invalidate()
    }
    fun scaleOptions() {
        val box=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL;setPadding(32,12,32,12)}
        val toggle=CheckBox(context).apply { text="Align curves"; isChecked=align }
        box.addView(toggle)
        fun input(label:String,value:Int):EditText {
            box.addView(TextView(context).apply {text=label})
            return EditText(context).also {
                it.inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
                it.setText(value.toString());it.setSelectAllOnFocus(true)
                box.addView(it)
            }
        }
        val hz=input("Frequency · Hz",anchor)
        val db=input("Reference · dB",level)
        fun sync() { hz.isEnabled=toggle.isChecked;db.isEnabled=toggle.isChecked }
        toggle.setOnCheckedChangeListener { _,_->sync() }
        sync()
        box.addView(TextView(context).apply { text="Y-axis · dB per division" })
        val scalePicker=Spinner(context).apply {
            adapter=ArrayAdapter(context,android.R.layout.simple_spinner_dropdown_item,steps.map { "$it dB   (±${it*4} dB)" })
            setSelection(steps.indexOf(division))
        }
        box.addView(scalePicker)
        box.addView(TextView(context).apply { text="Display only. Turn off alignment to see the preamp cut." })
        val dialog=AlertDialog.Builder(context).setTitle("Graph scale")
            .setView(ScrollView(context).apply {addView(box)})
            .setNegativeButton("Cancel",null)
            .setNeutralButton("Reset") { _,_->align=true;anchor=1000;level=0;division=6;saveScale() }
            .setPositiveButton("Save",null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val f=if(toggle.isChecked) hz.text.toString().toIntOrNull()?:0 else anchor
            val v=if(toggle.isChecked) db.text.toString().toIntOrNull()?:999 else level
            when {
                f !in 20..20000 -> hz.error="20–20000 Hz"
                v !in -100..100 -> db.error="−100 to 100 dB"
                else -> {
                    align=toggle.isChecked;anchor=f;level=v;division=steps[scalePicker.selectedItemPosition]
                    saveScale();dialog.dismiss()
                }
            }
        }
    }
    private fun at(data:List<Float>,hz:Int):Float {
        if(data.size<2) return Float.NaN
        val pos=(ln(hz/20.0)/ln(1000.0)*data.lastIndex).coerceIn(0.0,data.lastIndex.toDouble())
        val i=pos.toInt()
        if(i==data.lastIndex || pos==i.toDouble()) return data[i]
        return data[i]+(data[i+1]-data[i])*(pos-i).toFloat()
    }
    private fun y(db:Float)=topY+plot*(0.5f-(db-center)/(8f*division))
    private fun gainAt(pixel:Float)=(0.5f-(pixel-topY)/plot)*8f*division
    private fun text(c:Canvas,s:String,x:Float,y:Float,color:Int) {
        pen.style = Paint.Style.FILL
        pen.textSize = 11*d
        pen.color = color
        c.drawText(s,x,y,pen)
    }
    override fun onDraw(c: Canvas) {
        c.drawColor(0xff101b26.toInt())
        val gray=0xffafc3d5.toInt()
        val resultColor=colors[0]
        val bandColor=colors[1]
        val reference=Measurements.current
        val comparing=align && reference!=null
        center=if(comparing) level.toFloat() else 0f
        for (tick in -4..4) {
            val db=center.toInt()+tick*division
            pen.color=if(tick==0) 0xff7896af.toInt() else 0xff273d50.toInt()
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
            pen.pathEffect=when(color) {
                colors[1]->android.graphics.DashPathEffect(floatArrayOf(4*d,3*d),0f)
                colors[3]->android.graphics.DashPathEffect(floatArrayOf(10*d,4*d),0f)
                else->null
            }
            c.save()
            c.clipRect(left,topY,left+span,topY+plot)
            c.drawPath(path,pen)
            c.restore()
            pen.pathEffect=null
        }
        val result=if(reference==null) points else points.mapIndexed { i,v -> v+reference.db[i] }
        val target=AutoEq.target?.db ?: List(121){0f}
        effectiveHz=anchor
        if(comparing && listOf(reference!!.db,result,target).any { !at(it,anchor).isFinite() }) effectiveHz=1000
        fun position(data:List<Float>):List<Float> {
            if(!comparing) return data
            val offset=center-at(data,effectiveHz)
            return data.map { it+offset }
        }
        if(comparing) {
            pen.color=0xff678197.toInt()
            pen.strokeWidth=d
            val xx=x(effectiveHz.toFloat())
            c.drawLine(xx,topY,xx,topY+plot,pen)
        }
        if(reference!=null) {
            trace(position(reference.db),colors[2],1.5f)
            trace(position(target),colors[3],1.5f)
        }
        trace(band.map {it+center},bandColor,1.4f)
        trace(position(result),resultColor,2.7f)
        pen.style=Paint.Style.FILL
        c.save()
        c.clipRect(left-7*d,topY-6*d,left+span+7*d,topY+plot+6*d)
        markers.forEachIndexed { i,b ->
            if(i!=selected) {
                pen.color=if(b.enabled) gray else 0xff49637a.toInt()
                c.drawCircle(x(b.freqHz),y(center+b.gainDb),3*d,pen)
            }
        }
        markers.getOrNull(selected)?.let {
            pen.color=bandColor
            c.drawCircle(x(it.freqHz),y(center+it.gainDb),6*d,pen)
        }
        c.restore()
        text(c, if(reference==null) "EQ + preamp" else "Result",5*d,height-21*d,resultColor)
        text(c,"Band",92*d,height-21*d,bandColor)
        if(reference!=null) text(c,"Measured",140*d,height-21*d,colors[2])
        if(reference!=null) text(c,"Target",206*d,height-21*d,colors[3])
        val credit=reference?.source ?: "Dazz-It · EQ only"
        pen.textSize=11*d
        val mode=if(comparing) "$effectiveHz Hz · $level dB" else "Preamp included"
        val caption="$mode     $credit"
        val creditWidth=pen.measureText(caption)
        c.save()
        if(creditWidth>width-10*d) c.scale((width-10*d)/creditWidth,1f)
        text(c,caption, (width-creditWidth-6*d).coerceAtLeast(0f),height-5*d,gray)
        c.restore()
    }
    override fun onTouchEvent(e: android.view.MotionEvent):Boolean {
        if(e.actionMasked==android.view.MotionEvent.ACTION_DOWN && e.x<left && e.y<=topY+plot) {
            axisStart=e.y
            startStep=steps.indexOf(division)
            parent.requestDisallowInterceptTouchEvent(true)
            return true
        }
        if(axisStart.isFinite()) {
            when(e.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE -> {
                    val delta=((e.y-axisStart)/(18*d)).roundToInt()
                    division=steps[(startStep+delta).coerceIn(0,steps.lastIndex)]
                    invalidate()
                }
                android.view.MotionEvent.ACTION_UP,android.view.MotionEvent.ACTION_CANCEL -> {
                    if(e.actionMasked==android.view.MotionEvent.ACTION_CANCEL) division=steps[startStep]
                    axisStart=Float.NaN
                    parent.requestDisallowInterceptTouchEvent(false)
                    saveScale()
                }
            }
            return true
        }
        when(e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                if(e.y>topY+plot+8*d) return false
                parent.requestDisallowInterceptTouchEvent(true)
                fun dist(b:PeqBand) = kotlin.math.hypot(e.x-x(b.freqHz),e.y-y(center+b.gainDb))
                val i=markers.indices.minByOrNull { dist(markers[it]) }
                if(i!=null && dist(markers[i])<22*d) selectBand(i)
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val hz=20f*1000f.pow(((e.x-left)/span).coerceIn(0f,1f))
                val gain=(gainAt(e.y).coerceIn(-40f,40f)*10).roundToInt()/10f
                move(hz,gain)
            }
            else -> { parent.requestDisallowInterceptTouchEvent(false); endDrag() }
        }
        return true
    }
}

internal class Equalizer(
    private val ctx: MainActivity,
    original: app.dazzit.player.core.PeqPreset,
    enabled: Boolean,
    private val select: (app.dazzit.player.core.PeqPreset) -> Unit,
    private val toggle: (Boolean) -> Unit
) {
    private companion object {
        fun flat() = PeqPreset("Custom", 0f, listOf(80, 250, 1000, 4000, 12000).map {
            PeqBand(true, FilterKind.PEAKING, it.toFloat(), 0f, 1f)
        })
        private var last: app.dazzit.player.core.PeqPreset? = null
        private var preset = flat()
        val active=androidx.compose.runtime.mutableStateOf(false)
        var graphicMode=false
        val graphicBanks=mutableMapOf<Int,List<Float>>()
        var graphicPreset=graphicEq(List(10){0f})
        private var savedRight: PeqPreset? = null
    }
    val isOn get()=active.value

    init {
        active.value = enabled
        if (original != last) {
            graphicMode = false
            fun side(id: String): PeqPreset {
                val bands = original.bands.filter { it.side == "ALL" || it.side == id }
                return PeqPreset(original.name, original.preampDb, bands.map {
                    PeqBand(it.enabled, FilterKind.valueOf(it.kind.name), it.freqHz, it.gainDb, it.q)
                }.ifEmpty { flat().bands })
            }
            preset = side("L")
            savedRight = if (original.bands.any { it.side != "ALL" }) side("R") else null
        }
    }
    private fun report(message: String) = Toast.makeText(ctx,message,Toast.LENGTH_SHORT).show()
    fun switchEq(on:Boolean) {
        if (on) {
            val l = if (graphicMode) graphicPreset else preset
            val r = if (graphicMode) null else savedRight
            fun bands(p: PeqPreset, side: String) = p.bands.map {
                app.dazzit.player.core.PeqBand(it.enabled, app.dazzit.player.core.FilterKind.valueOf(it.kind.name),
                    it.freqHz, it.gainDb, it.q, side)
            }
            val model = app.dazzit.player.core.PeqPreset(l.name,
                minOf(eqPreview(l).first(), r?.let { eqPreview(it).first() } ?: 0f),
                if (r == null) bands(l,"ALL") else bands(l,"L") + bands(r,"R"))
            last = model
            select(model)
        }
        toggle(on)
        active.value=on
        report(if(!on) "EQ bypassed" else if(graphicMode) "Graphic EQ on" else "Parametric EQ on")
    }

    private fun liveSwitch()=Switch(ctx).apply {
        text="EQ  "
        contentDescription="Toggle applied EQ"
        isChecked=isOn
        setOnCheckedChangeListener { _,on->switchEq(on) }
    }

    fun open() { if(graphicMode) graphic() else show() }

    private fun graphic() {
        var edit=graphicPreset
        val drafts=graphicBanks.toMutableMap()
        var selected=0
        val chart=Response(ctx)
        val panel=LinearLayout(ctx).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(0xff101b26.toInt())
        }
        val tools=LinearLayout(ctx)
        panel.addView(tools)
        fun tool(title:String)=Button(ctx).also {
            it.setTextColor(Color.WHITE)
            it.backgroundTintList=android.content.res.ColorStateList.valueOf(0xff24354a.toInt())
            it.isAllCaps=false;it.text=title;it.textSize=13f;it.setPadding(4,0,4,0)
            tools.addView(it,LinearLayout.LayoutParams(0,-2,1f))
        }
        val mode=tool("Parametric")
        val count=tool("")
        tool("Scale").setOnClickListener { chart.scaleOptions() }
        tool("Colors").setOnClickListener { chart.customize() }
        tools.addView(liveSwitch())
        panel.addView(chart,-1,(ctx.resources.displayMetrics.heightPixels*0.27).toInt())
        val label=TextView(ctx).apply {setTextColor(Color.WHITE);gravity=android.view.Gravity.CENTER}
        panel.addView(label)
        val rows=LinearLayout(ctx).apply {orientation=LinearLayout.VERTICAL}
        val scroll=ScrollView(ctx).apply {addView(rows)}
        panel.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val sliders=mutableListOf<SeekBar>()
        val values=mutableListOf<TextView>()
        fun redraw() {
            val curve=eqPreview(edit)
            val band=eqPreview(edit.copy(bands=listOf(edit.bands[selected])))
            chart.points=curve.drop(1)
            chart.band=band.drop(1).map { it-band.first() }
            chart.markers=edit.bands
            chart.selected=selected
            chart.invalidate()
            count.text="${edit.bands.size} bands"
            label.text="Preamp %.1f dB · ±12 dB".format(curve.first())
            values.forEachIndexed { i,v ->
                v.text="%+.1f dB".format(edit.bands[i].gainDb)
                v.setTextColor(if(i==selected) 0xff69d6df.toInt() else Color.WHITE)
            }
        }
        fun adjust(i:Int,pos:Int) {
            selected=i
            edit=edit.copy(bands=edit.bands.mapIndexed { n,b-> if(n==i)b.copy(gainDb=(pos-120)/10f) else b })
            redraw()
        }
        fun render() {
            sliders.clear();values.clear();rows.removeAllViews()
            edit.bands.forEachIndexed { i,b ->
                val row=LinearLayout(ctx).apply {gravity=android.view.Gravity.CENTER_VERTICAL;setPadding(24,4,24,4)}
                fun cell(v:View,w:Float) {row.addView(v,LinearLayout.LayoutParams(0,-2,w))}
                cell(TextView(ctx).apply {text="${b.freqHz.roundToInt()} Hz";setTextColor(Color.WHITE)},1.2f)
                val slider=SeekBar(ctx).apply {
                    max=240
                    progress=(120+10*b.gainDb).roundToInt()
                    contentDescription="Band ${i+1} · ${b.freqHz.roundToInt()} Hz"
                    minimumHeight=(48*resources.displayMetrics.density).toInt()
                    setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                        override fun onStartTrackingTouch(v:SeekBar) {}
                        override fun onStopTrackingTouch(v:SeekBar) {}
                        override fun onProgressChanged(v:SeekBar,pos:Int,user:Boolean) {if(user) adjust(i,pos)}
                    })
                }
                sliders.add(slider);cell(slider,3.5f)
                val value=TextView(ctx).apply {setOnClickListener { slider.progress=120;adjust(i,120) }}
                values.add(value);cell(value,1.1f)
                rows.addView(row)
            }
            redraw()
        }
        count.setOnClickListener {
            val picker=NumberPicker(ctx).apply {minValue=1;maxValue=eqBandLimit().toInt();value=edit.bands.size}
            AlertDialog.Builder(ctx).setTitle("Graphic bands").setView(picker)
                .setNegativeButton("Cancel",null).setPositiveButton("Set") { _,_->
                    picker.clearFocus()
                    drafts[edit.bands.size]=edit.bands.map {it.gainDb}
                    edit=graphicEq(drafts[picker.value] ?: List(picker.value){0f})
                    selected=0;render()
                }.show()
        }
        chart.selectBand={i->selected=i;redraw();scroll.smoothScrollTo(0,rows.getChildAt(i).top)}
        chart.move={ _,db->
            val pos=(120+10*db.coerceIn(-12f,12f)).roundToInt()
            sliders[selected].progress=pos;adjust(selected,pos)
        }
        render()
        val dialog=StudioScreen(ctx,"Graphic EQ",panel,"Apply","Reset",{
            edit=graphicEq(List(edit.bands.size){0f});render()
        }) { screen ->
                graphicPreset=edit
                drafts[edit.bands.size]=edit.bands.map {it.gainDb}
                graphicBanks.putAll(drafts)
                graphicMode=true
                switchEq(true)
                screen.dismiss()
        }
        dialog.show()
        mode.setOnClickListener { dialog.dismiss();show() }
    }

    fun imported(text: String,name:String="Imported") {
        val parsed = parsePeqText(name, text)
        show(parsed,null)
    }
    fun show(initial: PeqPreset = preset, other: PeqPreset? = savedRight) {
        var edit=initial
        var alternate=other
        var right=false
        var selected=0
        val chart=Response(ctx)
        val measures=Measurements(ctx)
        val density=ctx.resources.displayMetrics.density
        val panel=LinearLayout(ctx).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(0xff101b26.toInt())
        }
        val box=LinearLayout(ctx).apply { orientation=LinearLayout.VERTICAL }
        val scroll=ScrollView(ctx).apply { addView(box) }
        panel.addView(chart,-1,minOf((224*density).toInt(),ctx.resources.displayMetrics.heightPixels/3))
        panel.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        fun row(parent:LinearLayout=box)=LinearLayout(ctx).also { parent.addView(it) }
        fun LinearLayout.cell(v:View,w:Float=1f) {
            addView(v,LinearLayout.LayoutParams(0,-2,w))
        }
        fun LinearLayout.key(title:String,w:Float=1f,action:()->Unit)=Button(ctx).also {
            it.setTextColor(Color.WHITE)
            it.backgroundTintList=android.content.res.ColorStateList.valueOf(0xff24354a.toInt())
            it.isAllCaps=false
            it.textSize=13f
            it.text=title
            it.setPadding(4,0,4,0)
            it.setOnClickListener { action() }
            cell(it,w)
        }
        fun caption(s:String)=TextView(ctx).apply {
            text=s; textSize=13f; gravity=android.view.Gravity.CENTER
            setTextColor(0xffc5dce8.toInt())
            setPadding(4,8,4,8)
        }
        val info=caption("")
        val table=LinearLayout(ctx).apply { orientation=LinearLayout.VERTICAL }
        lateinit var dialog:StudioScreen
        lateinit var rebuild:()->Unit
        lateinit var draw:()->Unit
        fun preview(l:PeqPreset,r:PeqPreset?,source:Measurements.Curve) {
            Measurements.current=source
            edit=l; alternate=r; selected=0; right=false
            rebuild()
            scroll.scrollTo(0,0)
        }
        val top=LinearLayout(ctx).apply {gravity=android.view.Gravity.CENTER_VERTICAL}
        top.cell(caption("Parametric EQ"),1.5f)
        top.key("Graphic EQ") {dialog.dismiss();graphic()}
        top.addView(liveSwitch())
        panel.addView(top,0)
        val modelRow=row()
        val model=modelRow.key("Select model",2.5f) { measures.global { draw() } }
        modelRow.key("Scale") { chart.scaleOptions() }
        modelRow.key("Colors") { chart.customize() }
        modelRow.key("Sources") { measures.browse { draw() } }
        val targetRow=row()
        val target=targetRow.key("Target",2.4f) { ctx.targetFiles.show { draw() } }
        lateinit var auto:Button
        auto=targetRow.key("Auto EQ",1.25f) {
            val source=Measurements.current
            if(source==null) { measures.global { draw() }; return@key }
            val goal=AutoEq.target
            auto.isEnabled=false
            auto.text="Fitting…"
            val before=edit
            Thread {
                val fit=runCatching {
                    fitEqualizer(source.db,goal?.db ?: List(121){0f},
                        FitOptions(false,false,10u,20f,8000f,0.5f,4f,8f,5f,1f))
                }
                ctx.runOnUiThread {
                    if(!dialog.isShowing) return@runOnUiThread
                    auto.isEnabled=true
                    auto.text="Auto EQ"
                    if(source!==Measurements.current || goal!==AutoEq.target || before!==edit) return@runOnUiThread
                    fit.onSuccess {
                        preview(it.preset,null,source)
                        info.append(" · %.2f → %.2f dB RMS".format(it.beforeDb,it.afterDb))
                    }.onFailure { info.text=it.message }
                }
            }.start()
        }
        targetRow.key("⚙",0.6f) {
            if(Measurements.current==null) measures.global { draw() }
            else AutoEq(ctx).show(::preview)
        }.contentDescription="Advanced AutoEQ and stereo"
        box.addView(info)
        val tools=row()
        val channel=tools.key("Linked") {
            val next=alternate?:edit
            alternate=edit; edit=next; right=!right
            Measurements.current=(if(right) AutoEq.right else AutoEq.left)?:Measurements.current
            selected=0; rebuild()
        }
        channel.setOnLongClickListener { alternate=null;right=false;draw();true }
        tools.key("+") {
            if(edit.bands.size<eqBandLimit().toInt()) {
                selected=edit.bands.size
                edit=edit.copy(bands=edit.bands+PeqBand(true,FilterKind.PEAKING,1000f,0f,1f))
                rebuild()
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
        }
        tools.key("−") {
            if(edit.bands.size>1) {
                edit=edit.copy(bands=edit.bands.filterIndexed { i,_-> i!=selected })
                selected=selected.coerceAtMost(edit.bands.lastIndex)
                rebuild()
            }
        }
        tools.key("Sort") {
            val b=edit.bands[selected]
            edit=edit.copy(bands=edit.bands.sortedBy { it.freqHz })
            selected=edit.bands.indexOf(b)
            rebuild()
        }
        tools.key("Reset") {
            edit=edit.copy(preampDb=0f,bands=edit.bands.map { it.copy(kind=FilterKind.PEAKING,gainDb=0f) })
            rebuild()
        }
        info.setOnClickListener {
            val picker=NumberPicker(ctx).apply {
                minValue=1;maxValue=eqBandLimit().toInt();value=edit.bands.size;wrapSelectorWheel=false
            }
            AlertDialog.Builder(ctx).setTitle("Bands · reducing drops the last bands")
                .setView(picker).setPositiveButton("Set") { _,_ ->
                    picker.clearFocus()
                    val count=picker.value
                    edit=edit.copy(bands=List(count) { i -> edit.bands.getOrNull(i) ?:
                        PeqBand(true,FilterKind.PEAKING,20f*1000f.pow(i.toFloat()/count),0f,1f) })
                    selected=selected.coerceAtMost(count-1)
                    rebuild()
                }.setNegativeButton("Cancel",null).show()
        }
        val header=row()
        header.cell(caption("Type"),1.35f)
        for(name in listOf("Hz","Gain dB","Q")) header.cell(caption(name))
        box.addView(table)
        fun change(i:Int,b:PeqBand) {
            selected=i
            edit=edit.copy(bands=edit.bands.mapIndexed { n,old->if(n==i)b else old })
            draw()
        }
        draw={
            val curve=eqPreview(edit)
            val guard=minOf(curve.first(),alternate?.let { eqPreview(it).first() } ?: 0f)
            val b=edit.bands[selected]
            val single=eqPreview(edit.copy(preampDb=0f,bands=listOf(b)))
            chart.points=curve.drop(1).map { it-curve.first()+guard }
            chart.band=single.drop(1).map { it-single.first() }
            chart.markers=edit.bands
            chart.selected=selected
            chart.invalidate()
            model.text=Measurements.current?.model?:"Select model"
            target.text="Target · "+(AutoEq.target?.model?:"Flat")
            channel.text=if(alternate==null) "Linked" else if(right) "R → L" else "L → R"
            info.text="Preamp %.1f dB · %d bands".format(guard,edit.bands.size)+
                (if(AutoEq.target?.model=="Dazz Da Target!") "\nAIME Target 2026 · Created by Always In My Ears" else "")
            for(i in 0 until table.childCount) table.getChildAt(i).setBackgroundColor(
                if(i==selected) 0xff214350.toInt() else Color.TRANSPARENT)
        }
        val codes=listOf("PK","LS","HS","LP","HP","NO","BP")
        val kinds=FilterKind.values()
        fun number(v:Float)=v.toString().removeSuffix(".0")
        fun field(v:Float,range:ClosedFloatingPointRange<Float>,applyValue:(Float)->Unit)=EditText(ctx).apply {
            inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            textSize=14f
            setTextColor(Color.WHITE)
            setSelectAllOnFocus(true)
            setSingleLine()
            gravity=android.view.Gravity.CENTER
            setText(number(v))
            var last=v
            addTextChangedListener(object:android.text.TextWatcher {
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {}
                override fun afterTextChanged(s:android.text.Editable?) {
                    val n=s.toString().replace(',','.').toFloatOrNull()
                    if(n!=null && n in range) {
                        setTextColor(Color.WHITE)
                        if(n!=last) {last=n;applyValue(n)}
                    } else setTextColor(0xffff9d8a.toInt())
                }
            })
            setOnFocusChangeListener { _,focus->if(!focus) setText(number(last)) }
        }
        rebuild={
            table.removeAllViews()
            edit.bands.forEachIndexed { i,b ->
                val line=row(table)
                val type=LinearLayout(ctx)
                line.cell(type,1.35f)
                type.addView(CheckBox(ctx).apply {
                    isChecked=b.enabled
                    contentDescription="Band ${i+1}"
                    setOnCheckedChangeListener { _,on->change(i,edit.bands[i].copy(enabled=on)) }
                })
                type.key(codes[b.kind.ordinal]) {
                    AlertDialog.Builder(ctx).setTitle("Band ${i+1}").setItems(kinds.map { it.name.replace('_',' ') }.toTypedArray()) { _,n ->
                        change(i,edit.bands[i].copy(kind=kinds[n]));rebuild()
                    }.show()
                }
                line.cell(field(b.freqHz,10f..40000f) { change(i,edit.bands[i].copy(freqHz=it)) })
                line.cell(field(b.gainDb,-40f..40f) { change(i,edit.bands[i].copy(gainDb=it)) })
                line.cell(field(b.q,0.05f..100f) { change(i,edit.bands[i].copy(q=it)) })
            }
            draw()
        }
        chart.selectBand={ selected=it;draw();scroll.smoothScrollTo(0,table.top+table.getChildAt(it).top) }
        chart.move={ hz,db->change(selected,edit.bands[selected].copy(freqHz=hz,gainDb=db)) }
        chart.endDrag={rebuild()}
        val footer=row()
        footer.cell(caption("Preamp dB"))
        // Recreate preamp field when switching channels or fitting a new preset.
        val renderRows=rebuild
        rebuild={
            renderRows()
            if(footer.childCount>1) footer.removeViewAt(1)
            footer.cell(field(edit.preampDb,-40f..40f) {edit=edit.copy(preampDb=it);draw()})
        }
        rebuild()
        dialog=StudioScreen(ctx,"PEQ",panel,"Apply","Bypass",{
            switchEq(false)
            dialog.dismiss()
        }) { screen ->
                preset=if(right) alternate?:edit else edit
                savedRight=if(right) edit else alternate
                graphicMode=false
                switchEq(true)
                report("EQ applied · ${edit.name} · ${edit.bands.size} bands")
                screen.dismiss()
        }
        dialog.show()
    }
}
