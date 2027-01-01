package com.pylotlight.actwire

/** Thin adapter delegating Telegram DialogCell parsing to Blood (`pkg/core/ocr_telegram.blood`). */
internal object TelegramLabels {
    fun supported(pkg: String): Boolean = Native.callBool(11, pkg)
    fun row(pkg: String, klass: String, click: Boolean, longClick: Boolean, previewAction: Boolean,
            collectionItem: Boolean, viewId: String, topicDescription: Boolean = false): Boolean {
        if (!supported(pkg) || !click) return false
        if (previewAction || klass.endsWith("DialogCell")) return true
        if (!longClick) return false
        return (topicDescription && klass in setOf("android.view.View", "android.view.ViewGroup", "android.widget.FrameLayout")) ||
            (collectionItem && (klass.endsWith("ViewGroup") || klass.endsWith("View")) &&
                (viewId.isBlank() || Regex("dialog|chat|archive", RegexOption.IGNORE_CASE).containsMatchIn(viewId)))
    }
    fun topic(description: CharSequence?): Boolean =
        description != null && Native.callBool(12, description.toString())
    fun navigationLabel(title: String): String = Native.callTx(5, title, 128)
    fun title(description: CharSequence?): String =
        if (description.isNullOrEmpty()) "" else Native.callTx(4, description.toString(), 512)
}
