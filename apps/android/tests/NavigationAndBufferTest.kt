package com.pylotlight.actwire

fun main() {
    val pkg = "com.discord.phoenix"
    val label = "MattVidPro AI Reborn"
    val role = NavigationPolicy.classify(pkg, label, "android.widget.Button", "com.discord.phoenix:id/channel_row",
        listOf("com.discord.phoenix:id/channel_list androidx.recyclerview.widget.RecyclerView"), false, false, false, false)
    check(role == NavigationKind.CHAT_ROW)
    val target = Control(1, listOf(0, 1), label, "com.discord.phoenix:id/channel_row", "android.widget.Button", role)
    val snap = Snapshot(10, pkg, 2, "Discord Phoenix", listOf(target))
    check(NavigationPolicy.canDirect(snap, target))
    check(NavigationPolicy.strongMatch("MattVidPro", label))
    check(!NavigationPolicy.strongMatch("VidPro", label))
    check(!NavigationPolicy.canDirect(snap.copy(controls = listOf(target, target.copy(id = 2))), target))
    for (action in listOf("Send", "Post", "Join", "Share", "Delete", "Confirm", "Pay", "Call", "Mute")) {
        check(NavigationPolicy.classify(pkg, action, "android.widget.Button", "channel_row",
            listOf("channel_list"), false, false, false, false) == NavigationKind.NONE)
    }
    check(NavigationPolicy.classify(pkg, label, "android.widget.Button", "", emptyList(), false, false, false, false) == NavigationKind.ORDINARY)
    check(NavigationPolicy.classify(pkg, label, "android.widget.Button", "", listOf("androidx.recyclerview.widget.RecyclerView"), false, true, true, false) == NavigationKind.CHAT_ROW)
    check(NavigationPolicy.classify(pkg, label, "android.widget.Button", "channel_row", listOf("message_body"), false, true, true, false) == NavigationKind.NONE)
    check(NavigationPolicy.classify("com.android.settings", "Wi-Fi", "android.app.ActionBar\$Tab", "", emptyList(), false, false, false, false) == NavigationKind.NONE)
    check(NavigationPolicy.classify("com.example.music", "Library", "android.app.ActionBar\$Tab", "", emptyList(), false, false, false, false) == NavigationKind.TAB)
    check(ControlLabels.combine(listOf("Album", "Artist")) == "Album · Artist")
    check(ControlLabels.combine(listOf("Album", "Artist", "Artist")) == "Album · Artist")
    check(ControlLabels.combine(emptyList()) == "")
    check(ControlLabels.combine(listOf("a", "b", "c", "d")) == "")
    // Identically labeled cards remain distinct IDs; never choose by tree order.
    check(EverydayPolicy.best("Album", listOf("Album · A", "Album · B")) { it }.size == 2)
    val gesture = RubyGesture()
    gesture.down(); check(gesture.up(true)); check(!gesture.up(true))
    gesture.down(); check(gesture.hold()); check(!gesture.up(true)); check(!gesture.hold())
    gesture.down(); gesture.cancel(); check(!gesture.hold()); check(!gesture.up(true))
    val buffer = SpeechBufferGate()
    check(buffer.beginDecision(43)); check(!buffer.accepting()); buffer.discard(12)
    check(buffer.resume() == 55); check(buffer.accepting())
    check(buffer.overflow(64)); check(!buffer.beginDecision(64)); check(buffer.resume() == 65)
    check(buffer.beginDecision(0)); buffer.stop(); check(buffer.resume() == null); check(!buffer.accepting())
    val expired = DecisionTicket(); check(expired.expire()); check(!expired.claim())
    val claimed = DecisionTicket(); check(claimed.claim()); check(!claimed.expire()); check(!claimed.claim())
    val quiet = QuietRearm()
    quiet.requireSilence()
    repeat(10) { check(!quiet.frame(900)) }
    repeat(11) { check(!quiet.frame(0)) }
    check(quiet.waiting); check(!quiet.frame(0)); check(!quiet.waiting); check(quiet.frame(900))
    println("Direct navigation, derived card labels, long hold and 43-frame decision/backpressure recovery regressions passed")
}
