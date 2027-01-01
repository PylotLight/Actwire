package com.pylotlight.actwire

fun main() {
    val multi = WorkflowPlan.fromPacket(
        "workflow\tauto\topen telegram, then show controls\n" +
            "step\topen\ttelegram\tsafe\tforeground\n" +
            "step\tshow\t\tsafe\tdisplay"
    )
    check(multi != null && !multi.requiresReview && multi.steps.size == 2)
    check(multi.steps[0].label() == "Open telegram")
    check(multi.steps[1].label() == "Show controls")

    val cafe = WorkflowPlan.fromPacket(
        "workflow\treview\tSearch maps for cafe\n" +
            "step\tmaps\tcafe\treview\tforeground"
    )
    check(cafe != null && cafe.requiresReview && cafe.steps.size == 1)

    // Reject single auto step, review step under auto header, show before end, >3 steps, invalid media, blocked arg.
    check(WorkflowPlan.fromPacket("workflow\tauto\tgo home\nstep\thome\t\tsafe\tdispatched") == null)
    check(WorkflowPlan.fromPacket("workflow\tauto\tSearch maps for cafe\nstep\tmaps\tcafe\treview\tforeground") == null)
    check(WorkflowPlan.fromPacket(
        "workflow\tauto\tbad\nstep\tshow\t\tsafe\tdisplay\nstep\thome\t\tsafe\tdispatched"
    ) == null)
    check(WorkflowPlan.fromPacket(
        "workflow\tauto\ttoo long\n" +
            "step\thome\t\tsafe\tdispatched\n" +
            "step\tback\t\tsafe\tdispatched\n" +
            "step\tscroll_down\t\tsafe\tdispatched\n" +
            "step\tshow\t\tsafe\tdisplay"
    ) == null)
    check(WorkflowPlan.fromPacket(
        "workflow\tauto\tbad media\nstep\tmedia\tvolume_up\tsafe\tdispatched\nstep\thome\t\tsafe\tdispatched"
    ) == null)
    check(WorkflowPlan.fromPacket(
        "workflow\treview\tbad\nstep\tmaps\tdelete account\treview\tforeground"
    ) == null)
    check(WorkflowPlan.fromPacket(
        "workflow\tauto\tbad url\nstep\topen\thttps://example.com\tsafe\tforeground\nstep\tshow\t\tsafe\tdisplay"
    ) == null)

    val cursor = WorkflowCursor(multi)
    check(cursor.current()?.kind == WorkflowKind.OPEN)
    cursor.expectForeground("org.telegram.messenger")
    check(!cursor.matchesForeground("com.android.launcher"))
    check(!cursor.matchesForeground("com.other.app"))
    check(cursor.matchesForeground("org.telegram.messenger"))
    check(cursor.advance())
    check(cursor.current()?.kind == WorkflowKind.SHOW)
    cursor.expectForeground(null)
    check(!cursor.matchesForeground("com.android.launcher"))
    check(!cursor.matchesForeground("com.google.android.apps.maps"))
    check(cursor.advance())
    check(cursor.isDone && cursor.completed == 2)

    val navHome = WorkflowPlan.fromPacket(
        "workflow\tauto\topen maps, then navigate home\n" +
            "step\topen\tmaps\tsafe\tforeground\n" +
            "step\tnavigate\thome\tsafe\tforeground"
    )
    check(navHome != null && navHome.steps[1].kind == WorkflowKind.NAVIGATE && navHome.steps[1].label() == "Navigate home")

    val playJazz = WorkflowPlan.fromPacket(
        "workflow\tauto\topen spotify, then play jazz\n" +
            "step\topen\tspotify\tsafe\tforeground\n" +
            "step\tplay_query\tjazz\tsafe\tdispatched"
    )
    check(playJazz != null && playJazz.steps[1].kind == WorkflowKind.PLAY_QUERY && playJazz.steps[1].label() == "Play jazz")

    val openSearch = WorkflowPlan.fromPacket(
        "workflow\tauto\topen discord, then tap search\n" +
            "step\topen\tdiscord\tsafe\tforeground\n" +
            "step\ttap\tsearch\tsafe\tdispatched"
    )
    check(openSearch != null && openSearch.steps[1].kind == WorkflowKind.TAP && openSearch.steps[1].label() == "Tap search")

    check(ConfirmPolicy.DEFAULT_SKIP)
    check(ConfirmPolicy.shouldSkip(true, "com.google.android.gms", "No thanks"))
    check(!ConfirmPolicy.shouldSkip(false, "com.google.android.gms", "No thanks"))
    check(!ConfirmPolicy.shouldSkip(true, "com.android.settings", "Reset"))
    check(!ConfirmPolicy.shouldSkip(true, "com.discord", "Delete account"))

    check(LocalPlan.fromPacket("navigate\thome") == LocalPlan.Navigate("home"))
    check(LocalPlan.fromPacket("navigate\tsydney airport") == LocalPlan.Navigate("sydney airport"))
    check(LocalPlan.fromPacket("play_query\tjazz") == LocalPlan.PlayQuery("jazz"))

    val cancelled = WorkflowCursor(multi)
    cancelled.cancel()
    check(cancelled.isDone && !cancelled.advance())

    check(WorkflowPlan.fromPacket("workflow\tauto\tinvalid verification\nstep\topen\ttelegram\tsafe\tdispatched\nstep\tshow\t\tsafe\tdisplay") == null)
    check(WorkflowReceipts.fromNative(WorkflowKind.TAP, "Target changed. Nothing clicked.") == WorkflowReceipt.REJECTED)
    check(WorkflowReceipts.fromNative(WorkflowKind.TAP, "Click request failed; outcome unverified.") == WorkflowReceipt.REJECTED)
    check(WorkflowReceipts.fromNative(WorkflowKind.TAP, "Android accepted the click request.") == WorkflowReceipt.REQUESTED)
    check(WorkflowReceipts.fromNative(WorkflowKind.OPEN, "Android accepted opening Telegram.") == WorkflowReceipt.REQUESTED)
    check(WorkflowReceipts.fromNative(WorkflowKind.NAVIGATE, "Android accepted navigation request to “home”. Route not verified.") == WorkflowReceipt.REQUESTED)
    check(WorkflowReceipts.fromNative(WorkflowKind.PLAY_QUERY, "Selected media app cannot play from search. Nothing requested.") == WorkflowReceipt.REJECTED)
    check(WorkflowReceipts.fromMedia(MediaReceipt(true, false, "Track requested")) == WorkflowReceipt.REQUESTED)
    check(WorkflowReceipts.fromMedia(MediaReceipt(true, true, "Audio inactive")) == WorkflowReceipt.OBSERVED)
    check(WorkflowReceipts.fromMedia(MediaReceipt(false, false, "Unavailable")) == WorkflowReceipt.REJECTED)
    println("Workflow policy, transport validation and cursor tests passed")
}
