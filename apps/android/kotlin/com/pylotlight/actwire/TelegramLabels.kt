package com.pylotlight.actwire

/** Telegram upstream DialogCell adds CLICK/LONG_CLICK and a custom
 * "Chat Preview" action; its description concatenates title first, metadata
 * and message preview later. Read only the first title segment(s), never
 * materialize the remainder or turn preview text into a control. English only.
 * Sources: DrKLO/Telegram TMessagesProj/.../ui/Cells/DialogCell.java
 * onInitializeAccessibilityNodeInfo/onPopulateAccessibilityEvent and values/strings.xml. */
internal object TelegramLabels {
    fun supported(pkg: String) = pkg in setOf("org.telegram.messenger", "org.telegram.messenger.web")
    fun row(pkg: String, klass: String, click: Boolean, longClick: Boolean, previewAction: Boolean,
            collectionItem: Boolean, viewId: String, topicDescription: Boolean = false): Boolean {
        if (!supported(pkg) || !click) return false
        if (previewAction || klass.endsWith("DialogCell")) return true
        if (!longClick) return false
        return (topicDescription && klass in setOf("android.view.View", "android.view.ViewGroup", "android.widget.FrameLayout")) ||
            (collectionItem && (klass.endsWith("ViewGroup") || klass.endsWith("View")) &&
                (viewId.isBlank() || Regex("dialog|chat|archive", RegexOption.IGNORE_CASE).containsMatchIn(viewId)))
    }
    // The official DialogCell topic branch emits precisely "Topic. <title>. "
    // and may lack Chat Preview when parentFragment == null.
    fun topic(description: CharSequence?): Boolean {
        if (description == null || description.length < 7) return false
        return description.subSequence(0, 7).toString() == "Topic. " ||
            description.subSequence(0, 6).toString() == "Topic\n"
    }
    private val prefixes = setOf("Group", "Channel", "Topic", "bot")
    private val nav = setOf("Chats", "Contacts", "Calls", "Settings", "Search", "More options", "All chats",
        "Archived Chats", "Saved Messages", "New message", "Back")
    fun navigationLabel(title: String) = title.takeIf { it in nav } ?: ""
    fun title(description: CharSequence?): String {
        if (description == null || description.isEmpty()) return ""
        fun segment(start: Int): Triple<String, Int, Boolean>? {
            val out = StringBuilder()
            var i = start
            while (i < description.length && out.length <= 120) {
                val c = description[i]
                if (c == '\n' || c == '\r') {
                    val next = if (c == '\r' && description.getOrNull(i + 1) == '\n') i + 2 else i + 1
                    return Triple(out.toString().trim(), next, true)
                }
                if (c == '.' && i + 1 < description.length && description[i + 1].isWhitespace())
                    return Triple(out.toString().trim(), i + 2, true)
                if (Character.isISOControl(c)) return null
                out.append(c); i++
            }
            return if (i == description.length && out.length <= 120) Triple(out.toString().trim(), i, false) else null
        }
        val first = segment(0) ?: return ""
        // Upstream always delimits the title. A completely unlabeled/custom
        // row is not a reason to treat arbitrary text as a conversation title.
        if (!first.third && first.first !in setOf("Archived Chats", "Saved Messages")) return ""
        if (first.first.equals("Secret chat", ignoreCase = true)) return ""
        val name = if (prefixes.any { it.equals(first.first, ignoreCase = true) }) {
            val second = segment(first.second) ?: return ""
            if (!second.third) return ""
            second.first
        } else first.first
        return name.takeIf { it.isNotBlank() && it.length <= 120 && !it.equals("Secret chat", true) } ?: ""
    }
}
