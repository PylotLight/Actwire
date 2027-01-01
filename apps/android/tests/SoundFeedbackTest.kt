package com.pylotlight.actwire

fun main() {
    check(CueCatalog.ids.size == 35 && CueCatalog.ids.distinct().size == 35)
    for (e in CueEvent.entries) {
        for (p in CueCatalog.packs.keys.filter { it != CueCatalog.OFF }) {
            check(CueCatalog.resolve(p,e,CueCatalog.PACK_DEFAULT) in CueCatalog.ids)
            check(CueCatalog.resolve(p,e,CueCatalog.OFF)==null)
            check(CueCatalog.resolve(p,e,"glass_tap")=="glass_tap")
        }
        check(CueCatalog.resolve(CueCatalog.OFF,e,"glass_tap")==null)
    }
    check(CuePolicy.outcome("Android accepted the click request.")==CueEvent.ACKNOWLEDGE)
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
    val gate=SpeechBufferGate()
    check(gate.beginDecision(2) && gate.mode==SpeechBufferGate.Mode.DECIDING)
    gate.discard(12)
    check(gate.resume()==14 && gate.accepting())
    println("Sound pack, per-event off/override, truthful outcome, duration and PCM discard policy tests passed")
}
