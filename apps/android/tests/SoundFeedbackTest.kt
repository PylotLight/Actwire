package com.pylotlight.actwire

fun main() {
    val json=org.json.JSONObject()
        .put("schema",1).put("revision","a".repeat(40))
    val clips=org.json.JSONArray()
    fun clip(id:String,ms:Int,category:String?=null,label:String?=null,tags:List<String> = emptyList()):org.json.JSONObject {
        val data=org.json.JSONObject().put("id",id).put("file","$id.ogg")
            .put("duration_ms",ms).put("sha256","b".repeat(64))
        if(category!=null)data.put("category",category)
        if(label!=null)data.put("label",label)
        if(tags.isNotEmpty())data.put("tags",org.json.JSONArray(tags))
        return data
    }
    clips.put(clip("glass_tap",180))
    clips.put(clip("long_sweep",1500,"motion","Long sweep",listOf("whoosh")))
    clips.put(clip("short_alert",340,"alert","Soft alert",listOf("error")))
    json.put("clips",clips)
    val map=org.json.JSONObject()
    CueEvent.entries.forEach { e->map.put(e.id,"glass_tap") }
    json.put("packs",org.json.JSONObject().put("quiet",map).put("ruby",map).put("mechanical",map).put("off",org.json.JSONObject()))
    val legacy=CueManifest.parse(json.toString())!!
    check(legacy.byId["glass_tap"]?.category=="Other" && legacy.byId["glass_tap"]?.label=="Glass Tap")
    for (e in CueEvent.entries) {
        for (p in legacy.packs.keys.filter { it!=CueManifest.OFF }) {
            check(legacy.resolve(p,e,CueManifest.PACK_DEFAULT)=="glass_tap")
            check(legacy.resolve(p,e,CueManifest.OFF)==null)
            check(legacy.resolve(p,e,"short_alert")=="short_alert")
        }
        check(legacy.resolve(CueManifest.OFF,e,"glass_tap")==null)
    }
    // A larger catalog need not enumerate IDs in source.
    repeat(187) { i -> clips.put(clip("new_tap_$i",100+i,"tap","New button $i",listOf("keyboard"))) }
    json.put("future_field","ignored")
    val expanded=CueManifest.parse(json.toString())!!
    check(expanded.clips.size==190 && expanded.resolve("quiet",CueEvent.UI_TAP,"new_tap_186")=="new_tap_186")
    check(CuePickerPolicy.filter(expanded,"new button 18","tap",CueEvent.UI_TAP,true).size==9)
    check(CuePickerPolicy.filter(expanded,"keyboard","tap",null,false).size==187)
    check(CuePickerPolicy.filter(expanded,"soft alert","motion",null,false).isEmpty())
    check(!CuePickerPolicy.eligible(expanded.byId.getValue("long_sweep"),CueEvent.LISTEN_START))
    check(!CuePickerPolicy.eligible(expanded.byId.getValue("long_sweep"),CueEvent.ACKNOWLEDGE))
    check(CuePickerPolicy.eligible(expanded.byId.getValue("long_sweep"),null))
    check(CuePickerPolicy.recommended(expanded.byId.getValue("short_alert"),CueEvent.ERROR))
    check(CueCachePolicy.evict(listOf("protected","playing","old","new"),setOf("protected"),"playing")=="old")
    clips.put(clip("glass_tap",180))
    check(CueManifest.parse(json.toString())==null)
    // The actual shipped manifest is checked too when invoked from the repo.
    val actual=java.io.File(System.getProperty("actwire.sound.catalog") ?: "apps/android/assets/actwire-sounds/catalog.json")
    if(actual.isFile) {
        val lib=CueManifest.parse(actual.readText()) ?: error("Actual sound catalog rejected")
        check(lib.clips.size in 35..512)
        check(lib.packs.size >= 10)
        for (packKey in lib.packs.keys.filter { it != CueManifest.OFF }) {
            for (e in CueEvent.entries) {
                val clipId = lib.resolve(packKey, e, CueManifest.PACK_DEFAULT)
                check(clipId in lib.byId) { "Missing clip for $packKey.${e.id}" }
                val clip = lib.byId.getValue(clipId!!)
                check(CuePickerPolicy.eligible(clip, e)) { "Clip ${clip.id} (${clip.durationMs}ms) ineligible for $packKey.${e.id}" }
            }
        }
        println("Actual manifest: ${lib.clips.size} clips, ${lib.categories.size} categories, ${lib.packs.size - 1} active packs")
    }
    check(CuePolicy.outcome("Android accepted the click request.")==CueEvent.ACKNOWLEDGE)
    check(CuePolicy.outcome("Playback started.")==CueEvent.ACKNOWLEDGE)
    check(CuePolicy.outcome("Playback paused.")==CueEvent.ACKNOWLEDGE)
    check(CuePolicy.outcome("Starting navigation home.")==CueEvent.ACKNOWLEDGE)
    check(CuePolicy.outcome("Plan complete: 2/2 steps requested.")==CueEvent.ACKNOWLEDGE)
    check(CuePolicy.outcome("Plan cancelled (1/2).")==CueEvent.CANCEL)
    check(CuePolicy.outcome("Plan stopped (1/2): failed.")==CueEvent.ERROR)
    check(CuePolicy.outcome("Android rejected the click request.")==CueEvent.ERROR)
    check(CuePolicy.outcome("Cancelled. Nothing clicked.")==CueEvent.CANCEL)
    check(CuePolicy.outcome("No accessibility match · scanning screen with OCR")==null)
    check(CuePolicy.outcome("Step 1/3: opening…")==null)
    check(CuePolicy.outcome("Listening stopped.")==null) // actual stop cue is lifecycle-driven
    check(CuePolicy.outcome("No eligible text field. Nothing typed.")==CueEvent.ERROR)
    check(CuePolicy.outcome("Next track requested. Playback outcome not verified.")==CueEvent.ACKNOWLEDGE)
    check(CuePolicy.activationAllowed(180))
    check(!CuePolicy.activationAllowed(501))
    check(!CuePolicy.activationAllowed(0))
    check(CuePolicy.guardedDuration(180,false)==430L)
    check(CuePolicy.guardedDuration(180,true)==430L)
    check(CuePolicy.guardedDuration(1500,true)==0L)
    check(CuePolicy.guardedDuration(1500,false)==1750L)
    check(CuePolicy.guardedDuration(3001,false)==0L)
    val leases=CueReservations<String>()
    check(leases.allows("ui",false))
    leases.acquire("old")
    check(!leases.allows("ui",false) && leases.allows("old",true))
    leases.acquire("new")
    check(!leases.allows("new",true) && !leases.allows("old",true))
    leases.release("old")
    check(leases.allows("new",true) && !leases.allows("ui",false))
    leases.release("new")
    check(leases.allows("ui",false))
    val gate=SpeechBufferGate()
    check(gate.beginDecision(2) && gate.mode==SpeechBufferGate.Mode.DECIDING)
    gate.discard(12)
    check(gate.resume()==14 && gate.accepting())
    check(CuePolicy.previewBlock(false, 30, true) == null)
    check(CuePolicy.previewBlock(true, 30, true) == CuePreviewStatus.LISTENING)
    check(CuePolicy.previewBlock(false, 0, true) == CuePreviewStatus.VOLUME_ZERO)
    check(CuePolicy.previewBlock(false, 30, false) == CuePreviewStatus.MISSING_CLIP)
    check(CuePolicy.previewMessage(CuePreviewStatus.LISTENING, "").contains("stop listening"))
    check(CuePolicy.previewMessage(CuePreviewStatus.VOLUME_ZERO, "").contains("volume"))
    check(CuePolicy.previewMessage(CuePreviewStatus.PLAYED_MEDIA_MUTED, "Tap").contains("media volume is 0"))
    println("Sound pack, per-event off/override, truthful outcome, duration and PCM discard policy tests passed")
}
