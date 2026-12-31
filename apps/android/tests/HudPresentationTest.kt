package com.pylotlight.actwire

fun main() {
    val hud = HudPresentation()
    check(hud.layout(0) == HudLayout(56, Native.IDLE, ""))
    check(hud.update(Native.LISTENING, "", 100).width == 160)
    check(hud.update(Native.PREVIEW, "", 110).width == 160)
    check(hud.update(Native.REQUESTING, "", 120).width == 184)
    check(hud.update(Native.PROCESSING, "", 130).width == 184)
    check(hud.update(Native.FAILED, "", 140).width == 184)
    val text = "Longish command text with Unicode " + "💎".repeat(40)
    val expanded = hud.update(Native.LISTENING, text, 200)
    check(expanded.width == 224 && expanded.brief == "…" + "💎".repeat(32))
    check(hud.expiry(300) == 2900L)
    // Audio-meter updates repeat the same transcript. These must not keep the
    // expanded window alive forever or lose the real listening state.
    check(hud.update(Native.LISTENING, text, 3100).width == 224)
    check(hud.expiry(3100) == 100L)
    check(hud.update(Native.LISTENING, text, 3200) == HudLayout(160, Native.LISTENING, ""))
    check(hud.update(Native.IDLE, text, 3300) == HudLayout(56, Native.IDLE, ""))
    check(hud.update(Native.IDLE, "final", 3400).width == 224)
    check(hud.layout(6400).width == 56)
    check(hud.update(Native.LISTENING, "", 6500).brief.isEmpty())
    check(HudLayout.HEIGHT >= 48)
    println("HUD idle/active/error sizes, Unicode brief and expiry tests passed")
}
