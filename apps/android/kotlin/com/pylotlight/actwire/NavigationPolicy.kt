package com.pylotlight.actwire

import java.util.Locale

/** Direct dispatch is an affordance policy, entirely independent of label ranking.
 * An exact label or unique ASR match alone is never authority for a click. */
internal enum class NavigationKind { NONE, ORDINARY, TAB, CHAT_ROW, LAUNCHER_TILE }
internal object NavigationPolicy {
    private val sideEffect = Regex("(^|[^a-z])(send|share|post|publish|reply|comment|like|follow|unfollow|vote|invite|report|submit|upload|download|buy|purchase|pay|payment|transfer|checkout|subscribe|donate|delete|erase|remove|reset|uninstall|install|allow|grant|approve|confirm|continue|done|finish|apply|ok|yes|no|save|agree|accept|authorize|authorise|password|pin|otp|passcode|login|sign in|sign-in|sign up|register|sign out|call|dial|emergency|record|join|leave|block|unblock|mute|unmute|reaction|react|attach|forward|connect|disconnect|enable|disable|unlock|lock|shutdown|reboot)([^a-z]|$)")
    private val navIdentity = Regex("guild.?list|server.?list|channel.?list|conversation.?list|chat.?list|direct.?message.?list|inbox|guild.?item|server.?item|channel.?item|conversation.?item|chat.?item|dm.?item|dm.?row|channel.?row|server.?row|guild.?row|conversation.?row|chat.?row|guild.?icon|server.?icon|channel.?title|chat.?title|navigation.?bar|navigation.?rail|tab.?bar", RegexOption.IGNORE_CASE)
    private val unsafeIdentity = Regex("message.?body|message.?content|message.?text|message.?list|message.?row|message.?item|bubble|chat.?preview|conversation.?preview|send|delete|purchase|payment|reaction|compose|attach|call.?button|permission|link", RegexOption.IGNORE_CASE)
    private val listClass = Regex("RecyclerView|ListView|CollectionView", RegexOption.IGNORE_CASE)
    private val tabClass = Regex("(^|[.$])Tab(View|Item)?$", RegexOption.IGNORE_CASE)
    private val rowRole = Regex("Button|ImageView|TextView|ViewGroup", RegexOption.IGNORE_CASE)

    fun consequential(label: String): Boolean {
        val text = EverydayPolicy.normLabel(label)
        return text.isEmpty() || text.contains("://") || text.startsWith("www.") ||
            sideEffect.containsMatchIn(text) || EverydayPolicy.blockedTarget(text)
    }

    fun classify(pkg: String, label: String, klass: String, viewId: String,
                 ancestry: List<String>, checkable: Boolean, longClickable: Boolean,
                 collectionItem: Boolean, launcher: Boolean): NavigationKind {
        if (EverydayPolicy.blockedPackage(pkg) || consequential(label) || checkable ||
            Regex("Switch|Toggle|CheckBox|RadioButton|SeekBar|Slider", RegexOption.IGNORE_CASE).containsMatchIn(klass)) return NavigationKind.NONE
        val identity = (listOf(viewId) + ancestry).joinToString(" ")
        // Only explicit resource identities can flag risk. A framework class
        // such as androidx.compose.ui.platform.ComposeView is not a send action.
        val resourceIdentity = (listOf(viewId) + ancestry.map { it.substringBefore(" ") }).joinToString(" ")
        if (unsafeIdentity.containsMatchIn(resourceIdentity.replace(Regex("direct.?message.?list", RegexOption.IGNORE_CASE), "dm_list"))) return NavigationKind.NONE
        if (tabClass.containsMatchIn(klass)) return NavigationKind.TAB
        if (launcher && rowRole.containsMatchIn(klass) &&
            Regex("app.?icon|application.?icon|app.?item|icon.?view|all.?apps", RegexOption.IGNORE_CASE).containsMatchIn(identity))
            return NavigationKind.LAUNCHER_TILE
        // Known messaging clients, including the user's Discord Phoenix clone.
        // Require actual navigation identity or a real collection-row semantics
        // triple (list ancestor + row item + long-click context affordance).
        val chat = pkg == "com.discord" || pkg == "com.discord.phoenix" || pkg in setOf(
            "org.telegram.messenger", "org.telegram.messenger.web", "com.whatsapp", "com.whatsapp.w4b", "org.thoughtcrime.securesms")
        if (chat && rowRole.containsMatchIn(klass) &&
            (navIdentity.containsMatchIn(identity) ||
                (klass.endsWith("Button") && longClickable && collectionItem && ancestry.any { listClass.containsMatchIn(it) })))
            return NavigationKind.CHAT_ROW
        // The host scan already guarantees an actual eligible clickable visible
        // node, not pixels or guessed coordinates. Exact user selection is
        // sufficient for ordinary non-checkable actions even without app-
        // specific role metadata (Discord's custom server icons, for example).
        return NavigationKind.ORDINARY
    }

    /** Unlike the broad option ranker, a partial direct request must be an
     * exact normalized or strong word-prefix/token match, never substring/fuzzy. */
    fun strongMatch(query: String, target: String): Boolean {
        val q = EverydayPolicy.normLabel(query)
        val t = EverydayPolicy.normLabel(target)
        if (q == t) return true
        if (q.length < 3 || consequential(q) || q.contains(',') || q.contains(';')) return false
        return t.startsWith("$q ") || t.split(' ').any { it == q }
    }

    fun canDirect(snapshot: Snapshot, target: Control, explicitNumber: Boolean = false): Boolean =
        target.navigation != NavigationKind.NONE && !EverydayPolicy.blockedPackage(snapshot.packageName) && !consequential(target.label) &&
            (explicitNumber || snapshot.controls.count { EverydayPolicy.normLabel(it.label) == EverydayPolicy.normLabel(target.label) } == 1) &&
            snapshot.controls.singleOrNull { it.id == target.id } == target
}

/** User preference for skipping physical "Confirm click" overlays on non-protected targets.
 * Protected packages (settings, banking, wallet, etc.) and destructive targets remain guarded. */
internal object ConfirmPolicy {
    const val DEFAULT_SKIP = true
    fun shouldSkip(skipEnabled: Boolean, packageName: String, label: String): Boolean =
        skipEnabled && !EverydayPolicy.blockedPackage(packageName) && !EverydayPolicy.blockedTarget(label)
    fun shouldSkipWorkflow(skipEnabled: Boolean): Boolean = skipEnabled
}

internal object ConfirmPreferences {
    private fun store(context: android.content.Context) =
        context.getSharedPreferences("actwire_confirm_policy", android.content.Context.MODE_PRIVATE)
    fun skipConfirmations(context: android.content.Context): Boolean =
        store(context).getBoolean("skip_confirm_clicks", ConfirmPolicy.DEFAULT_SKIP)
    fun setSkipConfirmations(context: android.content.Context, skip: Boolean) {
        store(context).edit().putBoolean("skip_confirm_clicks", skip).apply()
    }
}
