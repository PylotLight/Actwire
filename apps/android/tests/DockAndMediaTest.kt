package com.pylotlight.actwire
fun main() {
    val d = DockPosition()
    val a = ControlBounds(20,40,1060,1920)
    check(d.placed(a,72,48,48) == (504 to 1872))
    val move = d.drag(-10000f, -10000f, a, 72, 48)
    check(d.drag(0f, -6f, a, 72, 48).placed(a, 72, 48, 48) == (504 to 1866))
    check(move.drag(5f, 8f, a, 72, 48).placed(a, 72, 48, 48) == (25 to 48))
    check(move.drag(0f, 0f, a, 72, 48) == move)
    check(d.drag(8f, -5f, a, a.width, a.height) == d)
    check(move == DockPosition(0f,0f))
    check(move.placed(a,344,280,48) == (20 to 40))
    check(DockPosition(1f,1f).placed(a,344,280,48) == (716 to 1640))
    check(DockPosition(.5f,1f).placed(ControlBounds(30,20,1880,1060),344,280,48).second == 780)
    check(MediaCommand.parse("Play music.") == MediaCommand.PLAY)
    check(MediaCommand.parse("pause") == MediaCommand.PAUSE)
    check(MediaCommand.parse("next track") == MediaCommand.NEXT)
    check(MediaCommand.parse("previous song") == MediaCommand.PREVIOUS)
    check(MediaCommand.parse("next") == null)
    check(MediaCommand.parse("type next track") == null)
    check(MediaCommand.parse("click play") == null)
    check(EverydayPolicy.choiceNumber("two.") == 2)
    check(EverydayPolicy.choiceNumber("2!") == 2)
    check(EverydayPolicy.choiceNumber("number two?") == 2)
    check(EverydayPolicy.choiceNumber("say two") == null)
    // Inertia glide moves smoothly, rebounds off safe edges, and settles.
    val area = ControlBounds(20, 40, 1060, 1920)
    val (cx0, cy0) = DockPosition(.5f, .5f).centerIn(area, 52, 52)
    check(DockPosition.fromCenter(cx0, cy0, area, 52, 52) == DockPosition(.5f, .5f))
    val fling = DockFling(cx0, cy0, 2400f, -1200f, 46f, 1034f, 66f, 1894f)
    var steps = 0
    var moving = true
    while (moving && steps < 200) { moving = fling.step(1f / 60f); steps++ }
    check(!moving && steps in 10..120)
    check(fling.cx in 46f..1034f && fling.cy in 66f..1894f)
    // Hard flick into left edge clamps and reverses velocity with damping.
    val bounce = DockFling(50f, 500f, -1000f, 0f, 46f, 1034f, 66f, 1894f)
    check(bounce.step(1f / 60f))
    check(bounce.cx == 46f && bounce.vx > 0f && bounce.vx < 300f)
    check(bounce.position(area, 52, 52).x == 0f)
    println("Dock safe clamp, landscape, inertia fling, media grammar and bare numeric choices passed")
}
