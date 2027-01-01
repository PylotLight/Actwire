package com.pylotlight.actwire

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView

/** Search/materialize metadata only. Native list rows are reused; samples are
 * loaded on explicit audition, never just because a search result is visible. */
class SoundPickerActivity : Activity() {
    companion object {
        private const val EVENT="cue_event"
        internal fun open(activity:Activity,event:CueEvent?=null) {
            activity.startActivity(Intent(activity,SoundPickerActivity::class.java).apply {
                event?.let { putExtra(EVENT,it.id) }
            })
        }
    }
    private lateinit var library:CueLibrary
    private var event:CueEvent?=null
    private lateinit var search:EditText
    private lateinit var categories:Spinner
    private lateinit var summary:TextView
    private lateinit var status:TextView
    private lateinit var suggested:Switch
    private lateinit var adapter:CueRows
    private var active=false
    private var previewTicket=0

    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        CueAudio.prepare(this)
        library=CueCatalog.library(this)
        event=CueEvent.entries.firstOrNull { it.id==intent.getStringExtra(EVENT) }
        window.statusBarColor=RubyUi.bg
        window.navigationBarColor=RubyUi.bg
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if(Build.VERSION.SDK_INT>=30) window.setDecorFitsSystemWindows(false)
        else window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(RubyUi.bg)
        }
        root.setOnApplyWindowInsetsListener { v,i ->
            val pad=RubyUi.dp(this,16)
            if(Build.VERSION.SDK_INT>=30) {
                val a=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(a.left+pad,a.top+pad,a.right+pad,a.bottom+pad)
            } else v.setPadding(i.systemWindowInsetLeft+pad,i.systemWindowInsetTop+pad,
                i.systemWindowInsetRight+pad,i.systemWindowInsetBottom+pad)
            i
        }
        val back=RubyUi.button(this,"‹ Sound settings",cue=CueEvent.CANCEL)
        RubyUi.add(root,back)
        back.setOnClickListener { finish() }
        RubyUi.add(root,RubyUi.heading(this,event?.title ?: "Sound library",24),12)
        RubyUi.add(root,RubyUi.text(this,if(event==null)
            "Browse and audition locally generated sound effects." else
            "Choose a sound for this event. Preview does not change your selection.",13,RubyUi.secondary),4)
        event?.let { e ->
            val actions=RubyUi.row(this)
            val default=RubyUi.button(this,"Pack default")
            val off=RubyUi.button(this,"Off")
            actions.addView(default,RubyUi.weighted())
            actions.addView(off,RubyUi.weighted().apply{marginStart=RubyUi.dp(this@SoundPickerActivity,8)})
            default.setOnClickListener{ choose(e,CueManifest.PACK_DEFAULT) }
            off.setOnClickListener{ choose(e,CueManifest.OFF) }
            RubyUi.add(root,actions,8)
        }
        search=EditText(this).apply {
            hint="Search names, tags, sounds"
            setTextColor(RubyUi.ink)
            setHintTextColor(RubyUi.muted)
            setSingleLine(true)
            setPadding(RubyUi.dp(this@SoundPickerActivity,12),RubyUi.dp(this@SoundPickerActivity,8),
                RubyUi.dp(this@SoundPickerActivity,12),RubyUi.dp(this@SoundPickerActivity,8))
            background=RubyUi.shape(this@SoundPickerActivity,RubyUi.surface)
            contentDescription="Search sound library"
            inputType=android.text.InputType.TYPE_CLASS_TEXT
        }
        search.setText(state?.getString("query").orEmpty())
        RubyUi.add(root,search,12)
        val categoryNames=listOf("All categories")+library.categories.map{ CueManifest.title(it) }
        categories=Spinner(this).apply {
            contentDescription="Filter sound category"
            background=RubyUi.shape(this@SoundPickerActivity,RubyUi.surface)
            adapter=object:ArrayAdapter<String>(this@SoundPickerActivity,android.R.layout.simple_spinner_item,categoryNames) {
                override fun getView(position:Int,convertView:View?,parent:ViewGroup):View =
                    RubyUi.text(this@SoundPickerActivity,getItem(position).orEmpty()+" ▾",14,RubyUi.ink,true).apply {
                        setPadding(RubyUi.dp(this@SoundPickerActivity,12),RubyUi.dp(this@SoundPickerActivity,8),
                            RubyUi.dp(this@SoundPickerActivity,12),RubyUi.dp(this@SoundPickerActivity,8))
                    }
                override fun getDropDownView(position:Int,convertView:View?,parent:ViewGroup):View =
                    RubyUi.text(this@SoundPickerActivity,getItem(position).orEmpty(),14,RubyUi.ink).apply {
                        setBackgroundColor(RubyUi.surface)
                        setPadding(RubyUi.dp(this@SoundPickerActivity,16),RubyUi.dp(this@SoundPickerActivity,12),
                            RubyUi.dp(this@SoundPickerActivity,16),RubyUi.dp(this@SoundPickerActivity,12))
                    }
            }
            setSelection((state?.getInt("category") ?: 0).coerceIn(0,categoryNames.lastIndex))
        }
        RubyUi.add(root,categories,8)
        suggested=Switch(this).apply {
            text="Recommended for this event"
            setTextColor(RubyUi.ink)
            contentDescription="Show only event-appropriate recommendations"
            minHeight=RubyUi.dp(this@SoundPickerActivity,48)
            isChecked=state?.getBoolean("recommended") ?: (event!=null)
            visibility=if(event==null) View.GONE else View.VISIBLE
        }
        RubyUi.add(root,suggested,4)
        summary=RubyUi.text(this,"",12,RubyUi.secondary,true)
        status=RubyUi.text(this,"Tap Preview to audition sounds.",12,RubyUi.muted)
        RubyUi.add(root,summary,4)
        RubyUi.add(root,status,4)
        adapter=CueRows()
        val list=ListView(this).apply {
            this.adapter=this@SoundPickerActivity.adapter
            divider=android.graphics.drawable.ColorDrawable(RubyUi.bg)
            dividerHeight=RubyUi.dp(this@SoundPickerActivity,4)
            isVerticalScrollBarEnabled=true
            isSoundEffectsEnabled=false
            itemsCanFocus=true
        }
        root.addView(list,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,0,1f).apply {
            topMargin=RubyUi.dp(this@SoundPickerActivity,8)
        })
        setContentView(root)
        search.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int)=Unit
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){ refresh() }
            override fun afterTextChanged(s:Editable?)=Unit
        })
        categories.onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
            private var ready=false
            override fun onItemSelected(p:AdapterView<*>?,v:View?,index:Int,id:Long){
                if(ready) CueAudio.play(this@SoundPickerActivity,CueEvent.UI_TAP)
                ready=true
                refresh()
            }
            override fun onNothingSelected(p:AdapterView<*>?){ refresh() }
        }
        suggested.setOnCheckedChangeListener { _,_-> CueAudio.play(this,CueEvent.UI_TAP); refresh() }
        refresh()
    }

    private fun refresh() {
        if(!::adapter.isInitialized)return
        val category=library.categories.getOrNull(categories.selectedItemPosition-1)
        adapter.rows=CuePickerPolicy.filter(library,search.text.toString(),category,event,suggested.isChecked)
        adapter.notifyDataSetChanged()
        val compatible=adapter.rows.count { CuePickerPolicy.eligible(it,event) }
        summary.text=if(event==null) "${adapter.rows.size} of ${library.clips.size} sounds"
            else "${adapter.rows.size} results · $compatible selectable"
        if(adapter.rows.isEmpty()) status.text="No matches. Clear search or turn off Recommended."
        else {
            val block=CueAudio.previewBlock(this)
            status.text=if(block==null) "Preview any sound; cues use Android media volume."
                else CuePolicy.previewMessage(block,"")
        }
    }
    private fun choose(e:CueEvent,id:String) {
        val clip=library.byId[id]
        if(id!=CueManifest.OFF && id!=CueManifest.PACK_DEFAULT &&
            (clip==null || !CuePickerPolicy.eligible(clip,e)))return
        CuePreferences.setOverride(this,e,id)
        CueAudio.stopPreview()
        CueAudio.prepare(this)
        CueAudio.play(this, if (id == CueManifest.OFF) CueEvent.CANCEL else CueEvent.ACKNOWLEDGE)
        finish()
    }
    private fun audition(clip:CueClip) {
        val ticket=++previewTicket
        status.text="Loading ${clip.label}…"
        CueAudio.preview(this,clip.id) { result ->
            if(active && ticket==previewTicket && !isFinishing)
                status.text=CuePolicy.previewMessage(result,clip.label)
        }
    }
    override fun onStart(){ super.onStart(); active=true }
    override fun onStop(){ active=false; previewTicket++; CueAudio.stopPreview(); super.onStop() }
    override fun onSaveInstanceState(out:Bundle) {
        out.putString("query",search.text.toString());out.putInt("category",categories.selectedItemPosition)
        out.putBoolean("recommended",suggested.isChecked); super.onSaveInstanceState(out)
    }

    private inner class CueRows:BaseAdapter() {
        var rows:List<CueClip> = emptyList()
        override fun getCount()=rows.size
        override fun getItem(position:Int)=rows[position]
        override fun getItemId(position:Int)=rows[position].id.hashCode().toLong()
        override fun getView(position:Int,convertView:View?,parent:ViewGroup):View {
            val view=convertView as? LinearLayout ?: RubyUi.card(this@SoundPickerActivity).apply {
                setPadding(RubyUi.dp(context,12),RubyUi.dp(context,8),RubyUi.dp(context,12),RubyUi.dp(context,8))
                val label=RubyUi.text(context,"",16,RubyUi.ink,true)
                val detail=RubyUi.text(context,"",12,RubyUi.muted)
                val buttons=RubyUi.row(context)
                // Preview controls are deliberately plain styled buttons, not
                // RubyUi's cue-emitting click subclass: audition one clip only.
                val preview=Button(context).apply { text="Preview"; RubyUi.styleButton(this) }
                val use=Button(context).apply { text="Use"; RubyUi.styleButton(this,true) }
                buttons.addView(preview,RubyUi.weighted()); buttons.addView(use,RubyUi.weighted().apply{marginStart=RubyUi.dp(context,8)})
                RubyUi.add(this,label);RubyUi.add(this,detail,4);RubyUi.add(this,buttons,8)
                tag=RowHolder(label,detail,preview,use)
            }
            val row=view.tag as RowHolder
            val sound=getItem(position)
            val allowed=CuePickerPolicy.eligible(sound,event)
            row.label.text=sound.label
            row.detail.text=CueManifest.title(sound.category)+" · ${sound.durationMs} ms"+if(!allowed)" · preview only" else ""
            row.preview.contentDescription="Preview ${sound.label}"
            row.preview.setOnClickListener{ audition(sound) }
            row.use.visibility=if(event==null) View.GONE else View.VISIBLE
            row.use.isEnabled=allowed
            row.use.text=if(event?.let{ CuePreferences.override(this@SoundPickerActivity,it)==sound.id }==true) "Selected" else "Use"
            row.use.contentDescription="Use ${sound.label}"
            row.use.setOnClickListener{ event?.let{ choose(it,sound.id) } }
            return view
        }
    }
    private data class RowHolder(val label:TextView,val detail:TextView,val preview:Button,val use:Button)
}
