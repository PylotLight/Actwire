package com.pylotlight.actwire
fun main() {
    val p = TelegramPanePolicy
    val win = ControlBounds(0,0,1080,2000)
    val chat = TelegramPanePolicy.Kind.CHAT
    val topic = TelegramPanePolicy.Kind.TOPIC
    val other = TelegramPanePolicy.Kind.OTHER
    fun r(i:Int, title:String,k:TelegramPanePolicy.Kind,x:Int,y:Int,right:Int=1080) =
        TelegramPanePolicy.Row(i,title,k,ControlBounds(x,y,right,y+120))
    val ordinary = listOf(r(1,"Example chat",chat,0,100),r(2,"Other chat",chat,0,220),r(3,"Search",other,0,0))
    check(p.filter(ordinary,false,win).ids == setOf(1,2,3))
    val split = ordinary + listOf(r(4,"General",topic,170,100),r(5,"Books",topic,170,220),r(6,"Music",topic,170,340))
    val visible = p.filter(split,true,win)
    check(visible.forum && visible.ids == setOf(3,4,5,6))
    val duplicate = ordinary + r(4,"Example chat 👀",chat,0,340)
    check(p.filter(duplicate,false,win).let { it.unreliable && it.ids == setOf(2,3) })
    val staleFullWidth = ordinary + r(4,"General",topic,0,100)
    check(p.filter(staleFullWidth,true,win).let { it.unreliable && 4 !in it.ids && 1 !in it.ids })
    check(p.filter(ordinary,true,win).let { it.unreliable && 1 !in it.ids && 2 !in it.ids })
    val overlapping = listOf(r(1,"General",topic,170,100),r(2,"Books",topic,170,100))
    check(p.filter(overlapping,true,win).ids.isEmpty())
    check(TelegramLabels.topic("Topic. General. preview withheld"))
    check(TelegramLabels.title("Topic. General. preview withheld") == "General")
    check(TelegramLabels.row("org.telegram.messenger","android.view.View",true,true,false,false,"",true))
    check(!TelegramLabels.row("org.telegram.messenger","android.view.View",true,false,false,false,"",true))
    check(!TelegramLabels.row("com.discord","android.view.View",true,true,false,false,"",true))
    val pkg = "org.telegram.messenger"
    check(TelegramLabels.row(pkg, "org.telegram.ui.Cells.DialogCell", true, false, false, false, ""))
    check(TelegramLabels.row(pkg, "android.view.View", true, false, true, false, ""))
    check(!TelegramLabels.row(pkg, "android.view.View", true, false, false, true, ""))
    check(TelegramLabels.title("Channel\r\nExample News\r\nPrivate preview") == "Example News")
    check(TelegramLabels.title("Group. Secret chat. Private preview").isEmpty())
    check(TelegramLabels.title("Group. No title boundary").isEmpty())
    println("Telegram forum, collapsed rail, stale duplicate, bounds and title-only tests passed")
}
