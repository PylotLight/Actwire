package com.pylotlight.actwire

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/** Sound preferences and explicit previews; no recording or microphone access. */
class SoundSettingsActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        CueAudio.prepare(this)
        render()
    }
    private fun render() {
        val (scroll,body)=RubyUi.page(this)
        val back=RubyUi.button(this,"‹ Settings")
        RubyUi.add(body,back); back.setOnClickListener { finish() }
        RubyUi.add(body,RubyUi.heading(this,"Sound feedback",28),16)
        RubyUi.add(body,RubyUi.text(this,"Short local Blood Sound cues. Silent mode, Do Not Disturb and the chosen volume are respected.",14,RubyUi.secondary),8)
        val settings=RubyUi.card(this)
        val pack=RubyUi.button(this,"Sound pack · ${CueCatalog.packs[CuePreferences.pack(this)]}")
        RubyUi.add(settings,pack)
        pack.setOnClickListener {
            val keys=CueCatalog.packs.keys.toList()
            AlertDialog.Builder(this).setTitle("Sound pack").setSingleChoiceItems(CueCatalog.packs.values.toTypedArray(),
                keys.indexOf(CuePreferences.pack(this))) { d,which ->
                CuePreferences.setPack(this,keys[which]); CueAudio.stopPlayback(); CueAudio.prepare(this); d.dismiss(); render()
            }.setNegativeButton("Cancel",null).show()
        }
        val volume=RubyUi.text(this,"Cue volume · ${CuePreferences.volume(this)}%",16,RubyUi.ink,true)
        RubyUi.add(settings,volume,12)
        val slider=SeekBar(this).apply { max=100; progress=CuePreferences.volume(this@SoundSettingsActivity); contentDescription="Cue volume" }
        RubyUi.add(settings,slider,4)
        slider.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(s:SeekBar,p:Int,user:Boolean){ if(user) { CuePreferences.setVolume(this@SoundSettingsActivity,p); volume.text="Cue volume · $p%" } }
            override fun onStartTrackingTouch(s:SeekBar)=Unit
            override fun onStopTrackingTouch(s:SeekBar)=Unit
        })
        val audition=RubyUi.button(this,"Browse and preview all 35 sounds")
        RubyUi.add(settings,audition,8)
        audition.setOnClickListener {
            AlertDialog.Builder(this).setTitle("Preview a local sound")
                .setItems(CueCatalog.ids.map(CueCatalog::title).toTypedArray()) { _,i ->
                    CueAudio.preview(this,CueCatalog.ids[i]) { played ->
                        if(!played && !isFinishing) Toast.makeText(this,"Preview unavailable. Stop listening and check silent mode/volume.",Toast.LENGTH_SHORT).show()
                    }
                }.setNegativeButton("Cancel",null).show()
        }
        RubyUi.add(settings,RubyUi.text(this,"Stop listening to preview any cue. Long activation sounds are skipped before recording. During voice decisions, only short cues can play while incoming audio is discarded.",12,RubyUi.muted),8)
        RubyUi.add(body,settings,16)
        RubyUi.section(body,"Per-event overrides",24)
        for (e in CueEvent.entries) {
            val card=RubyUi.card(this)
            RubyUi.add(card,RubyUi.text(this,e.title,16,RubyUi.ink,true))
            val override=CuePreferences.override(this,e)
            val resolved=CuePreferences.resolved(this,e)
            val name=when(override){CueCatalog.PACK_DEFAULT -> "Pack default"; CueCatalog.OFF -> "Off"; else -> CueCatalog.title(override)}
            val select=RubyUi.button(this,"$name ›")
            RubyUi.add(card,select,8)
            select.setOnClickListener {
                val choices=listOf(CueCatalog.PACK_DEFAULT,CueCatalog.OFF)+CueCatalog.ids
                val titles=choices.map { when(it){ CueCatalog.PACK_DEFAULT->"Pack default"; CueCatalog.OFF->"Off"; else->CueCatalog.title(it) } }.toTypedArray()
                AlertDialog.Builder(this).setTitle(e.title).setSingleChoiceItems(titles,choices.indexOf(override)) { dialog,index ->
                    CuePreferences.setOverride(this,e,choices[index]); CueAudio.prepare(this); dialog.dismiss(); render()
                }.setNegativeButton("Cancel",null).show()
            }
            val preview=RubyUi.button(this,"Preview " + (resolved?.let(CueCatalog::title) ?: "cue"))
            RubyUi.add(card,preview,4)
            preview.isEnabled=resolved!=null
            preview.setOnClickListener { resolved?.let { id ->
                CueAudio.preview(this,id) { played -> if (!played && !isFinishing) Toast.makeText(this,"Preview unavailable. Stop listening and check silent mode/volume.",Toast.LENGTH_SHORT).show() }
            } }
            RubyUi.add(body,card,8)
        }
        val reset=RubyUi.button(this,"Reset event overrides")
        RubyUi.add(body,reset,16)
        reset.setOnClickListener { CuePreferences.resetOverrides(this); CueAudio.prepare(this); render() }
        setContentView(scroll)
    }
    override fun onStop() { CueAudio.stopPlayback(); super.onStop() }
}
