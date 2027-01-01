package com.pylotlight.actwire

fun main() {
    val hud = HudPresentation()
    val idle = hud.layout(0)
    check(idle == HudLayout(HudLayout.IDLE_WIDTH, Native.IDLE, ""))
    check(idle.dockWidth(380, hasPanel = false) == HudLayout.IDLE_WIDTH)
    check(idle.dockWidth(380, hasPanel = true) == HudLayout.PANEL_WIDTH)
    check(idle.dockWidth(300, hasPanel = true) == 300)
    check(hud.update(Native.LISTENING, "", 100).width == 160)
    check(hud.update(Native.PREVIEW, "", 110).width == 160)
    check(hud.update(Native.REQUESTING, "", 120).width == 184)
    check(hud.update(Native.PROCESSING, "", 130).width == 184)
    check(hud.update(Native.FAILED, "", 140).width == 184)
    val text = "Longish command text with Unicode " + "💎".repeat(40)
    val expanded = hud.update(Native.LISTENING, text, 200)
    check(expanded.width == 264 && expanded.brief == "…" + "💎".repeat(16))
    check(hud.expiry(300) == 2900L)
    // Audio-meter updates repeat the same transcript. These must not keep the
    // expanded window alive forever or lose the real listening state.
    check(hud.update(Native.LISTENING, text, 3100).width == 264)
    check(hud.expiry(3100) == 100L)
    check(hud.update(Native.LISTENING, text, 3200) == HudLayout(160, Native.LISTENING, ""))
    check(hud.update(Native.IDLE, text, 3300) == HudLayout(HudLayout.IDLE_WIDTH, Native.IDLE, ""))
    check(hud.update(Native.IDLE, "final", 3400).width == 264)
    check(hud.layout(6400).width == HudLayout.IDLE_WIDTH)
    check(hud.update(Native.LISTENING, "", 6500).brief.isEmpty())
    // Ephemeral listening status phrases clear when no longer listening.
    check(hud.update(Native.LISTENING, "Working · pause", 7000).brief == "Working · pause")
    check(hud.update(Native.IDLE, "Working · pause", 7100) == HudLayout(HudLayout.IDLE_WIDTH, Native.IDLE, ""))
    check(hud.update(Native.LISTENING, "Working done · wait for quiet", 7200).brief == "Wait for quiet")
    check(hud.update(Native.LISTENING, "Ready · speak now", 7300).brief == "Speak now")
    check(HudLayout.HEIGHT >= 48 && HudLayout.IDLE_WIDTH == HudLayout.HEIGHT)

    // Edge lighting and badge clamping checks.
    check(EdgeGlowMath.targetAlpha(Native.IDLE) == 0f)
    check(EdgeGlowMath.targetAlpha(Native.LISTENING) > EdgeGlowMath.targetAlpha(Native.FAILED))
    check(EdgeGlowMath.glowDepthDp(Native.IDLE, 80, 1f) == 0f)
    check(EdgeGlowMath.glowDepthDp(Native.LISTENING, 100, 0f) > EdgeGlowMath.glowDepthDp(Native.LISTENING, 0, 0f))
    check(EdgeGlowMath.rimAlpha(Native.LISTENING, 100, 1f) in 0f..1f)
    check(EdgeGlowMath.clampBadgeOrigin(-10f, -5f, 24f, 20f, 400f, 800f, 4f) == (4f to 4f))
    check(EdgeGlowMath.clampBadgeOrigin(395f, 795f, 24f, 20f, 400f, 800f, 4f) == (372f to 776f))
    check(ControlBounds(0, 0, 4, 4).isValid.not())
    check(ControlBounds(10, 20, 60, 70).isValid)
    println("HUD dock, ephemeral status, edge glow math, badge clamping, Unicode brief and expiry tests passed")
}
