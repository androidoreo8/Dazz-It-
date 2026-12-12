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
    var points = emptyList<Float>()
    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height - 22*d
        c.drawColor(Color.rgb(16, 27, 38))
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = d
        fun y(db: Float) = h * (12f-db.coerceIn(-24f, 12f))/36f
        for (tick in listOf(12f, 6f, 0f, -6f, -12f, -18f, -24f)) {
            pen.color = if (tick == 0f) 0xff8ba4bc.toInt() else 0xff283c4d.toInt()
            c.drawLine(0f, y(tick), w, y(tick), pen)
        }
        pen.color = 0xffb3cddd.toInt()
        pen.style = Paint.Style.FILL
        pen.textSize = 11*d
        listOf("20 Hz","200","2k","20k").forEachIndexed { i, s ->
            c.drawText(s, (w*i/3).coerceIn(0f, (w-pen.measureText(s)).coerceAtLeast(0f)), h+15*d, pen)
        }
        if (points.size < 2) return
        val curve = Path()
        points.forEachIndexed { i, v ->
            if (i == 0) curve.moveTo(0f, y(v)) else curve.lineTo(w*i/points.lastIndex, y(v))
        }
        pen.color = 0xff55e6c3.toInt()
        pen.strokeWidth = 2*d
        pen.style = Paint.Style.STROKE
        c.drawPath(curve, pen)
    }
}

class Equalizer(private val ctx: Activity, private val player: Player, private val report: (String) -> Unit) {
    private companion object {
        fun flat() = PeqPreset("Custom", 0f, listOf(80, 250, 1000, 4000, 12000).map {
        PeqBand(true, FilterKind.PEAKING, it.toFloat(), 0f, 1f)
    })
    private var preset = flat()
    private var enabled = false
    }
    fun imported(text: String) {
        val parsed = parsePeqText("Imported", text)
        show(parsed)
    }
    fun show(initial: PeqPreset = preset) {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16*resources.displayMetrics.density).roundToInt()
            setPadding(p, 0, p, p)
        }
        var edit = initial
        var selected = 0
        var loading = true
        val chart = Response(ctx)
        box.addView(chart, -1, (138*ctx.resources.displayMetrics.density).roundToInt())
        fun label() = TextView(ctx).also { box.addView(it) }
        val preview = label()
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
        val gain = slider(240) { update(edit.bands[selected].copy(gainDb = (it-120)/10f)) }
        val qText = label()
        val q = slider(198) { update(edit.bands[selected].copy(q = (it+2)/10f)) }
        val preText = label()
        val pre = slider(240) { edit = edit.copy(preampDb = (it-240)/10f); draw() }
        draw = {
            val b = edit.bands[selected]
            val curve = eqPreview(edit)
            chart.points = curve.drop(1)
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
            gain.progress = (120+10*b.gainDb).roundToInt()
            q.progress = (10*b.q-2).roundToInt()
            pre.progress = (240+10*edit.preampDb).roundToInt()
            loading = false
            draw()
        }
        fun listener(change: (Int) -> Unit) = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(p: AdapterView<*>?) {}
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = change(pos)
        }
        band.onItemSelectedListener = listener { select(it) }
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
        AlertDialog.Builder(ctx).setTitle(if (enabled) "Equalizer · active" else "Equalizer · bypass")
            .setView(ScrollView(ctx).apply { addView(box) })
            .setPositiveButton("Apply") { _, _ ->
                preset = edit
                player.setEq(edit)
                enabled = true
                report("EQ applied · ${edit.name} · ${edit.bands.size} bands")
            }.setNegativeButton("Cancel", null)
            .setNeutralButton("Bypass") { _, _ -> player.setEq(null); enabled = false; report("EQ bypassed") }
            .show()
    }
}
