package com.pylotlight.actwire

/** Thin adapter delegating navigation & confirmation policy to Blood (`pkg/core/policy.blood`). */
internal enum class NavigationKind { NONE, ORDINARY, TAB, CHAT_ROW, LAUNCHER_TILE }

internal object NavigationPolicy {
    private val listClass = Regex("RecyclerView|ListView|CollectionView", RegexOption.IGNORE_CASE)

    fun consequential(label: String): Boolean = Native.callBool(7, label)

    fun classify(pkg: String, label: String, klass: String, viewId: String,
                 ancestry: List<String>, checkable: Boolean, longClickable: Boolean,
                 collectionItem: Boolean, launcher: Boolean): NavigationKind {
        val resourceIdentity = (listOf(viewId) + ancestry.map { it.substringBefore(" ") }).joinToString(" ")
        val identity = (listOf(viewId) + ancestry).joinToString(" ")
        val hasListAncestor = ancestry.any { listClass.containsMatchIn(it) }
        val flags =
            (if (checkable) 1 else 0) or
            (if (longClickable) 2 else 0) or
            (if (collectionItem) 4 else 0) or
            (if (hasListAncestor) 8 else 0) or
            (if (launcher) 16 else 0)
        val packet = listOf(pkg, label, klass, resourceIdentity, identity)
            .joinToString("\t") { it.replace('\t', ' ') }
        return when (Native.navClassify(packet.toByteArray(Charsets.UTF_8), flags)) {
            1 -> NavigationKind.ORDINARY
            2 -> NavigationKind.TAB
            3 -> NavigationKind.CHAT_ROW
            4 -> NavigationKind.LAUNCHER_TILE
            else -> NavigationKind.NONE
        }
    }

    fun strongMatch(query: String, target: String): Boolean = Native.callBool(8, query, target)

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
        Native.strBool(9, "$packageName\t$label".toByteArray(Charsets.UTF_8), byteArrayOf(if (skipEnabled) 1 else 0))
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
