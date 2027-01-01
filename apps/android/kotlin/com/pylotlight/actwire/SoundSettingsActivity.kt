package com.pylotlight.actwire

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/** Sound preferences and explicit previews; no recording or microphone access. */
class SoundSettingsActivity : Activity() {
    private var previousScroll:android.widget.ScrollView?=null
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        CueAudio.prepare(this)
    }
    override fun onResume() {
        super.onResume()
        render()
    }
    private fun render() {
        val oldY=previousScroll?.scrollY ?: 0
        val library=CueCatalog.library(this)
        val (scroll,body)=RubyUi.page(this)
        previousScroll=scroll
        val back=RubyUi.button(this,"‹ Settings",cue=CueEvent.CANCEL)
        RubyUi.add(body,back); back.setOnClickListener { finish() }
        RubyUi.add(body,RubyUi.heading(this,"Sound feedback",28),16)
        RubyUi.add(body,RubyUi.text(this,"Short local Blood Sound cues across ${library.packs.size - 1} swappable profiles and ${library.clips.size} clips.",14,RubyUi.secondary),8)
        val settings=RubyUi.card(this)
        val pack=RubyUi.button(this,"Sound pack · ${library.packs[CuePreferences.pack(this)]}")
        RubyUi.add(settings,pack)
        pack.setOnClickListener {
            val keys=library.packs.keys.toList()
            AlertDialog.Builder(this).setTitle("Sound pack (${keys.size - 1} profiles)").setSingleChoiceItems(library.packs.values.toTypedArray(),
                keys.indexOf(CuePreferences.pack(this))) { d,which ->
                CuePreferences.setPack(this,keys[which]); CueAudio.stopPlayback(); CueAudio.prepare(this)
                if (keys[which] != CueCatalog.OFF) {
                    CuePreferences.resolved(this, CueEvent.ACKNOWLEDGE)?.let { clipId ->
                        CueAudio.preview(this, clipId) {}
                    }
                }
                d.dismiss(); render()
            }.setNegativeButton("Cancel") { _,_ -> CueAudio.play(this, CueEvent.CANCEL) }.show()
        }
        val silentRow = RubyUi.row(this)
        silentRow.addView(RubyUi.text(this, "Play cues in Vibrate / Silent", 15, RubyUi.ink, true), RubyUi.weighted())
        val silentSwitch = android.widget.Switch(this).apply {
            contentDescription = "Play cues in Vibrate or Silent mode"
            isChecked = CuePreferences.playInSilent(this@SoundSettingsActivity)
            minHeight = RubyUi.dp(this@SoundSettingsActivity, 48)
        }
        silentRow.addView(silentSwitch)
        RubyUi.add(settings, silentRow, 8)
        silentSwitch.setOnCheckedChangeListener { _, checked ->
            CuePreferences.setPlayInSilent(this, checked)
            CueAudio.resetEngine(this)
            CueAudio.play(this, CueEvent.UI_TAP)
        }
        val whileListeningRow = RubyUi.row(this)
        whileListeningRow.addView(RubyUi.text(this, "Guarded listening cues", 15, RubyUi.ink, true), RubyUi.weighted())
        val whileListeningSwitch = android.widget.Switch(this).apply {
            contentDescription = "Guarded listening cues"
            isChecked = CuePreferences.playWhileListening(this@SoundSettingsActivity)
            minHeight = RubyUi.dp(this@SoundSettingsActivity, 48)
        }
        whileListeningRow.addView(whileListeningSwitch)
        RubyUi.add(settings, whileListeningRow, 4)
        whileListeningSwitch.setOnCheckedChangeListener { _, checked ->
            CuePreferences.setPlayWhileListening(this, checked)
            CueAudio.play(this, CueEvent.UI_TAP)
        }
        val volume=RubyUi.text(this,"Cue volume · ${CuePreferences.volume(this)}%",16,RubyUi.ink,true)
        RubyUi.add(settings,volume,12)
        val slider=SeekBar(this).apply { max=100; progress=CuePreferences.volume(this@SoundSettingsActivity); contentDescription="Cue volume" }
        RubyUi.add(settings,slider,4)
        slider.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(s:SeekBar,p:Int,user:Boolean){ if(user) { CuePreferences.setVolume(this@SoundSettingsActivity,p); volume.text="Cue volume · $p%" } }
            override fun onStartTrackingTouch(s:SeekBar)=Unit
            override fun onStopTrackingTouch(s:SeekBar){ CueAudio.play(this@SoundSettingsActivity, CueEvent.UI_TAP) }
        })
        val audition=RubyUi.button(this,"Browse ${library.clips.size} sounds ›",cue=CueEvent.MENU_OPEN)
        RubyUi.add(settings,audition,8)
        audition.setOnClickListener { SoundPickerActivity.open(this) }
        if(library.clips.isEmpty()) RubyUi.add(settings,RubyUi.text(this,"Sound library unavailable.",13,RubyUi.warning),8)
        RubyUi.add(settings,RubyUi.text(this,"Guarded cues play before the mic or in discarded-input decision windows. Turn off for quiet/fast capture comparison. Auditioning is disabled while recording. Cues use your selected Android sound route.",12,RubyUi.muted),8)
        RubyUi.add(body,settings,16)
        RubyUi.section(body,"Per-event overrides",24)
        for (e in CueEvent.entries) {
            val card=RubyUi.card(this)
            RubyUi.add(card,RubyUi.text(this,e.title,16,RubyUi.ink,true))
            val override=CuePreferences.override(this,e)
            val resolved=CuePreferences.resolved(this,e)
            val name=when(override){CueCatalog.PACK_DEFAULT -> "Pack default"; CueCatalog.OFF -> "Off"; else -> CueCatalog.title(this,override)}
            val select=RubyUi.button(this,"$name ›",cue=CueEvent.MENU_OPEN)
            RubyUi.add(card,select,8)
            select.setOnClickListener { SoundPickerActivity.open(this,e) }
            val preview=android.widget.Button(this).apply {
                text="Preview " + (resolved?.let { CueCatalog.title(this@SoundSettingsActivity,it) } ?: "cue")
                RubyUi.styleButton(this)
            }
            RubyUi.add(card,preview,4)
            preview.isEnabled=resolved!=null
            preview.setOnClickListener { resolved?.let { id ->
                val title=CueCatalog.title(this@SoundSettingsActivity,id)
                CueAudio.preview(this,id) { result ->
                    if (!isFinishing && result != CuePreviewStatus.PLAYED && result != CuePreviewStatus.CANCELLED)
                        Toast.makeText(this,CuePolicy.previewMessage(result,title),Toast.LENGTH_SHORT).show()
                }
            } }
            RubyUi.add(body,card,8)
        }
        val reset=RubyUi.button(this,"Reset event overrides",cue=CueEvent.ACKNOWLEDGE)
        RubyUi.add(body,reset,16)
        reset.setOnClickListener { CuePreferences.resetOverrides(this); CueAudio.prepare(this); render() }
        setContentView(scroll)
        scroll.post { scroll.scrollTo(0,oldY) }
    }
    override fun onStop() { CueAudio.stopPreview(); super.onStop() }
}
