package com.pylotlight.actwire

fun main() {
    for (pkg in listOf("org.telegram.messenger", "com.discord", "com.google.android.apps.maps",
        "com.spotify.music", "com.google.android.apps.nexuslauncher", "com.android.chrome"))
        check(!EverydayPolicy.blockedPackage(pkg))
    for (pkg in listOf("android", "com.android.settings", "com.android.systemui",
        "com.google.android.permissioncontroller", "com.paypal.android", "com.commbank", "com.google.android.apps.walletnfcrel"))
        check(EverydayPolicy.blockedPackage(pkg))
    val chat = "org.telegram.messenger"
    check(EverydayPolicy.controlRole(chat, "android.widget.ImageView", ""))
    check(EverydayPolicy.controlRole(chat, "android.widget.Button", "send"))
    check(!EverydayPolicy.controlRole(chat, "android.view.View", "message_body"))
    check(!EverydayPolicy.controlRole(chat, "android.widget.Button", "message_text"))
    check(!EverydayPolicy.controlRole("com.discord", "android.view.View", "chat_preview"))
    check(EverydayPolicy.customComposer(chat, "message_input"))
    check(!EverydayPolicy.customComposer(chat, "message_input password"))
    check(!EverydayPolicy.sensitiveField("Type a message"))
    check(EverydayPolicy.sensitiveField("One-time verification code"))
    check(EverydayPolicy.sensitiveField("password"))
    val labels = listOf("Search", "Chats", "Send", "Next", "Delete", "Pay", "Allow")
    check(labels.filterNot(EverydayPolicy::blockedTarget) == listOf("Search", "Chats", "Send", "Next"))
    check(EverydayPolicy.exactLaunch("telegram", listOf("Telegram" to "a", "Telegram X" to "b")) == listOf("a"))
    check(EverydayPolicy.exactLaunch("Telegram", listOf("Telegram" to "a", "Telegram" to "b")) == listOf("a", "b"))
    check(EverydayPolicy.exactLaunch("telegram", listOf("Telegram X" to "b")).isEmpty())
    check(EverydayPolicy.pageCount(47) == 5)
    check(EverydayPolicy.pageRange(47, 0) == (0 until 10))
    check(EverydayPolicy.pageRange(47, 4) == (40 until 47))
    check(EverydayPolicy.pageRange(47, 5) == null)
    check(LocalPlan.fromPacket("open\ttelegram") == LocalPlan.Open("telegram"))
    check(LocalPlan.fromPacket("maps\tsydney airport") == LocalPlan.Maps("sydney airport"))
    check(LocalPlan.fromPacket("page_next") == LocalPlan.PageNext)
    check(LocalPlan.fromPacket("send") == LocalPlan.Send)
    println("Everyday app eligibility, target protection, dense paging, field and launch ambiguity tests passed")
}
