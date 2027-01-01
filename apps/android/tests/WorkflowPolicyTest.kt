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
    cursor.expectForeground("com.android.launcher", "org.telegram.messenger")
    check(!cursor.matchesForeground("com.android.launcher"))
    check(!cursor.matchesForeground("com.other.app"))
    check(cursor.matchesForeground("org.telegram.messenger"))
    check(cursor.advance())
    check(cursor.current()?.kind == WorkflowKind.SHOW)
    cursor.expectForeground("com.android.launcher", null)
    check(!cursor.matchesForeground("com.android.launcher"))
    check(cursor.matchesForeground("com.google.android.apps.maps"))
    check(cursor.advance())
    check(cursor.isDone && cursor.completed == 2)

    val cancelled = WorkflowCursor(multi)
    cancelled.cancel()
    check(cancelled.isDone && !cancelled.advance())

    println("Workflow policy, transport validation and cursor tests passed")
}
