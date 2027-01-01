package com.pylotlight.actwire

fun main() {
    fun rank(query: String, vararg labels: String) = SpokenMatch.rank(query, labels.toList()) { it }
    check(rank("conspiracy", "Conspira-see 👀", "Search", "Archived Chats").direct == "Conspira-see 👀")
    check(rank("conspiracy", "Conspira-see 👀", "Conspirasee").direct == null)
    check(rank("Café noir", "#CAFE-NOIR ☕").direct == "#CAFE-NOIR ☕")
    check(rank("telegram", "Telegram", "Telegram X").direct == "Telegram")
    check(rank("telegram", "Telegram", "TELEGRAM!").direct == null)
    check(rank("disc", "Discord").direct == null)
    check(rank("no relation", "Only one").direct == null)
    check(rank("conspir", "Conspira-see 👀").direct == null)
    check(rank("play", "Playlist", "Playlists").direct == null)
    check(rank("testroom", "Testroam", "Testroop").direct == null)
    check(rank("testroom", "Testroam", "Settings").direct == "Testroam")
    check(rank("a", "Album").direct == null)
    val visible = rank("conspiracy", "Conspira-see 👀", "Archived Chats")
    val launcher = rank("conspiracy", "Conspiracy theory app")
    check(SpokenMatch.openRoute(false, launcher.matches.size, visible.direct != null, visible.matches.size) == SpokenMatch.OpenRoute.CONTROL)
    check(SpokenMatch.openRoute(true, 1, true, 1) == SpokenMatch.OpenRoute.APP)
    check(SpokenMatch.openRoute(false, 2, false, 1) == SpokenMatch.OpenRoute.APP_CHOICES)
    check(SpokenMatch.openRoute(false, 0, false, 1) == SpokenMatch.OpenRoute.CONTROL_CHOICES)
    println("Spoken normalization, phonetic collision, edit margin and weak singleton tests passed")
}
