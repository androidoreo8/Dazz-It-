package app.dazzit.player

import android.app.Activity
import android.app.AlertDialog
import android.widget.*
import uniffi.dazzit_core.Player

/** Session controls. Processing and transition ramps live in Rust. */
internal object SoundEffects {
    private var mode=0
    private val tones=intArrayOf(0,40,35)
    private val grains=intArrayOf(0,10,20)

    fun show(host:Activity,player:Player,report:(String)->Unit) {
        val labels=listOf("Off","Tube","Vinyl")
        val panel=LinearLayout(host).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(48,20,48,30)
        }
        val options=RadioGroup(host).apply { orientation=RadioGroup.HORIZONTAL }
        panel.addView(options)
        labels.forEachIndexed { i,name ->
            options.addView(RadioButton(host).apply {id=android.view.View.generateViewId();text=name;isChecked=i==mode},
                RadioGroup.LayoutParams(0,-2,1f))
        }
        fun caption()=TextView(host).also {it.textSize=16f;panel.addView(it)}
        val tone=caption()
        val warmth=SeekBar(host).apply {max=100;contentDescription="Tone"}
        panel.addView(warmth)
        val grain=caption()
        val noise=SeekBar(host).apply {max=100;contentDescription="Grain"}
        panel.addView(noise)
        val note=caption()
        fun render() {
            val on=mode!=0
            warmth.isEnabled=on
            noise.isEnabled=on
            warmth.progress=tones[mode]
            noise.progress=grains[mode]
            tone.text=(if(mode==2) "Warmth" else "Drive")+" · ${tones[mode]}%"
            grain.text="Grain · ${grains[mode]}%"
            note.text=when(mode) {
                1->"Soft saturation and hiss"
                2->"Soft highs, surface noise and ticks"
                else->"Effects off"
            }
        }
        fun send() {
            player.setTexture(mode==2,tones[mode].toUByte(),grains[mode].toUByte())
            render()
        }
        val listener=object:SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(v:SeekBar,pos:Int,user:Boolean) {
                if(!user || mode==0) return
                if(v===warmth) tones[mode]=pos else grains[mode]=pos
                send()
            }
            override fun onStartTrackingTouch(v:SeekBar) {}
            override fun onStopTrackingTouch(v:SeekBar) {}
        }
        warmth.setOnSeekBarChangeListener(listener)
        noise.setOnSeekBarChangeListener(listener)
        options.setOnCheckedChangeListener { group,id ->
            val index=group.indexOfChild(group.findViewById<RadioButton>(id))
            if(index in labels.indices) { mode=index;send() }
        }
        render()
        AlertDialog.Builder(host).setTitle("Sound effects").setView(panel)
            .setPositiveButton("Done",null).setOnDismissListener {
                report("Sound effects · ${labels[mode]} · tone ${tones[mode]}% · grain ${grains[mode]}%")
            }.show()
    }
}