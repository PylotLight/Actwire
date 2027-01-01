package com.pylotlight.actwire

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.os.Bundle
import android.text.InputType
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Locale

internal data class Control(
    val id: Int, val path: List<Int>, val label: String, val viewId: String, val className: String,
    val navigation: NavigationKind = NavigationKind.NONE,
    val traceableLabel: Boolean = false,
    val telegramBounds: ControlBounds? = null,
    val identity: TargetIdentity? = null
)
internal data class Snapshot(
    val connection: Long, val packageName: String, val windowId: Int, val appLabel: String,
    val controls: List<Control>, val fixtureToken: Long = 0L,
    val telegramForum: Boolean = false, val telegramUnreliable: Boolean = false
) {
    fun packet(): ByteArray = controls.joinToString("\n") { "${it.id}\t${it.label}" }.toByteArray(Charsets.UTF_8)
}
internal data class ClickProposal(val snapshot: Snapshot, val control: Control, val transcript: String, val expiresAt: Long, val choice: RankedChoice = RankedChoice("ready", control.id, 100, 0))
internal data class ProposalResult(val proposal: ClickProposal?, val message: String)

internal data class RankedChoice(val status: String, val id: Int, val score: Int, val runner: Int) {
    val isExact: Boolean get() = status == "ready"
    val isSuggestion: Boolean get() = status == "suggestion"
    val valid: Boolean get() = (isExact || isSuggestion) && id > 0
}

internal sealed interface LocalPlan {
    data class Sequence(val steps: List<String>) : LocalPlan
    data class Number(val number: Int) : LocalPlan
    data class Open(val app: String) : LocalPlan
    data class Maps(val place: String) : LocalPlan
    data class Navigate(val destination: String) : LocalPlan
    data class PlayQuery(val query: String) : LocalPlan
    data object Home : LocalPlan
    data object Back : LocalPlan
    data object Undo : LocalPlan
    data object ScrollDown : LocalPlan
    data object ScrollUp : LocalPlan
    data object Send : LocalPlan
    data object PageNext : LocalPlan
    data object PagePrevious : LocalPlan
    data object Show : LocalPlan
    data object Hide : LocalPlan
    data object None : LocalPlan
    companion object {
        // Parsing remains Blood. Validate the transport before the host will use it.
        fun fromPacket(packet: String): LocalPlan = when {
            packet == "show" -> Show
            packet == "hide" -> Hide
            packet == "page_next" -> PageNext
            packet == "page_previous" -> PagePrevious
            packet == "home" -> Home
            packet == "back" -> Back
            packet == "undo" -> Undo
            packet == "scroll_down" -> ScrollDown
            packet == "scroll_up" -> ScrollUp
            packet == "send" -> Send
            packet.startsWith("open\t") -> packet.substringAfter('\t').takeIf { it.length in 1..120 }?.let { Open(it) } ?: None
            packet.startsWith("maps\t") -> packet.substringAfter('\t').takeIf { it.length in 1..200 }?.let { Maps(it) } ?: None
            packet.startsWith("navigate\t") -> packet.substringAfter('\t').takeIf { it.length in 1..200 }?.let { Navigate(it) } ?: None
            packet.startsWith("play_query\t") -> packet.substringAfter('\t').takeIf { it.length in 1..160 }?.let { PlayQuery(it) } ?: None
            packet.startsWith("number\t") -> packet.substringAfter('\t').toIntOrNull()
                ?.takeIf { it in 1..30 }?.let { Number(it) } ?: None
            packet.startsWith("sequence\n") -> {
                val steps = packet.split('\n').drop(1)
                if (steps.size in 2..4 && steps.all { it in setOf("click next", "click previous", "click show status") })
                    Sequence(steps) else None
            }
            else -> None
        }
    }
}

internal object ClickDecision {
    /** JNI is called only for final speech and for a physically confirmed re-resolution. */
    fun preflight(transcript: String): Boolean = decide(transcript, ByteArray(0)) == ("no_match" to 0)

    fun select(transcript: String, snapshot: Snapshot): Pair<String, Int> = decide(transcript, snapshot.packet())

    fun rank(transcript: String, snapshot: Snapshot): RankedChoice =
        CommandTiming.rank { rankCandidates(transcript, snapshot) }

    private fun rankCandidates(transcript: String, snapshot: Snapshot): RankedChoice {
        val out = ByteArray(128)
        val n = Native.rank(transcript.toByteArray(Charsets.UTF_8), snapshot.packet(), out)
        val invalid = RankedChoice("invalid", 0, 0, 0)
        if (n !in 1..out.size) return invalid
        val p = String(out, 0, n, Charsets.UTF_8).split('\t')
        if (p.size != 4) return invalid
        val id = p[1].toIntOrNull() ?: return invalid
        val score = p[2].toIntOrNull() ?: return invalid
        val runner = p[3].toIntOrNull() ?: return invalid
        if (id < 0 || score !in 0..100 || runner !in 0..score) return invalid
        return RankedChoice(p[0], id, score, runner)
    }

    fun plan(transcript: String): LocalPlan {
        val out = ByteArray(1024)
        val n = Native.plan(transcript.toByteArray(Charsets.UTF_8), out)
        return if (n in 1..out.size) LocalPlan.fromPacket(String(out, 0, n, Charsets.UTF_8)) else LocalPlan.None
    }

    fun workflow(transcript: String): WorkflowPlan? {
        val out = ByteArray(2048)
        val n = Native.workflow(transcript.toByteArray(Charsets.UTF_8), out)
        return if (n in 1..out.size) WorkflowPlan.fromPacket(String(out, 0, n, Charsets.UTF_8)) else null
    }


    private fun decide(transcript: String, candidates: ByteArray): Pair<String, Int> {
        val out = ByteArray(1024)
        val result = Native.decide(transcript.toByteArray(Charsets.UTF_8), candidates, out)
        if (result !in 1..out.size) return "invalid" to 0
        val parts = String(out, 0, result, Charsets.UTF_8).split('\t', limit = 3)
        if (parts.size != 3) return "invalid" to 0
        return parts[0] to (parts[1].toIntOrNull() ?: 0)
    }
}

/**
 * No background tree harvesting: event callbacks intentionally do not read their source.
 * Only final speech creates a candidate snapshot; only explicit confirmation re-resolves it.
 */
class ActwireAccessibilityService : AccessibilityService() {
    companion object {
        internal var current: ActwireAccessibilityService? = null
            private set
        private val connectionObservers = mutableSetOf<() -> Unit>()
        internal fun observeConnection(listener: () -> Unit) { connectionObservers.add(listener) }
        internal fun forgetConnection(listener: () -> Unit) { connectionObservers.remove(listener) }
        private fun notifyConnection() { connectionObservers.toList().forEach { it() } }
        private const val MAX_NODES = 4096
        private const val MAX_CONTROLS = 240
        private const val MAX_DEPTH = 48
        private const val EXPIRE_MS = 15_000L
    }
    private var connection = 0L
    @Volatile private var textUndo: TextUndo? = null
    private val undoHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val undoExpiry = Runnable { textUndo = null }
    internal fun clearUndo() { textUndo = null; undoHandler.removeCallbacks(undoExpiry) }
    internal fun hasTextUndo(): Boolean = textUndo != null

    override fun onServiceConnected() {
        super.onServiceConnected()
        connection = SystemClock.elapsedRealtimeNanos()
        current = this
        notifyConnection()
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && TelegramLabels.supported(e.packageName?.toString().orEmpty())) {
            CaptureService.current?.telegramScrolled(e.windowId)
            return
        }
        val receipt = textUndo ?: return
        // Only event metadata, never event text/source. Overlay resize is not
        // a focus transfer. Any app window/focus change invalidates text undo.
        if ((e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) &&
            e.packageName?.toString() != packageName) clearUndo()
        else if (e.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED && e.windowId == receipt.field.window &&
            e.windowChanges and (AccessibilityEvent.WINDOWS_CHANGE_REMOVED or AccessibilityEvent.WINDOWS_CHANGE_FOCUSED) != 0)
            clearUndo()
    }
    override fun onInterrupt() { clearUndo(); connection = SystemClock.elapsedRealtimeNanos() }
    override fun onUnbind(intent: Intent?): Boolean {
        clearUndo()
        if (current === this) { current = null; notifyConnection() }
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        clearUndo()
        if (current === this) { current = null; notifyConnection() }
        super.onDestroy()
    }

    private fun protectedPackage(pkg: String): Boolean = pkg == packageName || EverydayPolicy.blockedPackage(pkg)
    private fun unlocked(): Boolean = current === this && connection != 0L &&
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false &&
        getSystemService(android.os.PowerManager::class.java)?.isInteractive == true

    /** The IME may own focus while the underlying app still owns the input
     * field. A focused non-IME system/dialog window remains a hard rejection. */
    private fun applicationWindow(all: List<AccessibilityWindowInfo>): AccessibilityWindowInfo? {
        if (all.any { it.isFocused && it.type != AccessibilityWindowInfo.TYPE_APPLICATION && it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD })
            return null
        val apps = all.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode }
        val active = apps.filter { it.isActive || it.isFocused }
        if (active.size == 1) return active.single()
        if (active.isEmpty() && apps.size == 1 && all.any { it.isFocused && it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD })
            return apps.single()
        return null
    }

    private fun telegramDescription(node: AccessibilityNodeInfo): CharSequence? {
        node.contentDescription?.takeIf { it.isNotEmpty() }?.let { return it }
        // A generic collection item may be a message. Only a DialogCell or
        // a dedicated preview action identifies node text as a chat description.
        if (node.className?.toString()?.endsWith("DialogCell") == true ||
            node.actionList.any { it.label?.toString() == "Chat Preview" }) return node.text
        return null
    }

    internal fun telegramRow(node: AccessibilityNodeInfo, pkg: String): Boolean =
        TelegramLabels.row(pkg, node.className?.toString().orEmpty(),
            node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK },
            node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK },
            node.actionList.any { it.label?.toString() == "Chat Preview" },
            node.collectionItemInfo != null, node.viewIdResourceName.orEmpty(),
            TelegramLabels.topic(node.contentDescription))

    private fun label(node: AccessibilityNodeInfo): String {
        if (!node.isVisibleToUser || !node.isEnabled || node.isPassword || node.isEditable) return ""
        if (node.actionList.none { it.id == AccessibilityNodeInfo.ACTION_CLICK }) return ""
        val pkg = node.packageName?.toString().orEmpty()
        // Telegram's custom list rows advertise ACTION_CLICK even when the
        // underlying view's clickable flag is false. Use actual verified role.
        if (telegramRow(node, pkg)) {
            return clean(TelegramLabels.title(telegramDescription(node)))
        }
        if (TelegramLabels.supported(pkg) && TelegramLabels.topic(node.contentDescription)) return ""
        if (!node.isClickable) return ""
        if (!EverydayPolicy.controlRole(pkg, node.className?.toString().orEmpty(), node.viewIdResourceName.orEmpty())) {
            if (TelegramLabels.supported(pkg) && node.className?.toString() == "android.widget.TextView") {
                val value = node.contentDescription ?: node.text ?: return ""
                if (value.length <= 32) return TelegramLabels.navigationLabel(clean(value.toString()))
            }
            return ""
        }
        // In chats read actual semantic controls, never candidate message body text.
        val raw = node.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: node.text?.toString().orEmpty()
        val own = clean(raw)
        if (own.isNotBlank()) return own
        // Chat/custom message trees retain their original role scope. No
        // descendant chat text, editable values or password fields are read.
        if (EverydayPolicy.chatApp(pkg) || node.childCount == 0) return ""
        return derivedLabel(node, pkg)
    }

    @Suppress("DEPRECATION")
    private fun derivedLabel(root: AccessibilityNodeInfo, pkg: String): String {
        val labels = mutableListOf<String>()
        var visited = 0
        var invalid = false
        val window = root.windowId
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (invalid || !node.isVisibleToUser) return
            if (++visited > ControlLabels.MAX_VISITS || node.packageName?.toString() != pkg || node.windowId != window) {
                invalid = true; return
            }
            // An independently clickable child is a separate candidate, not
            // part of its parent's derived action label.
            if (node.isPassword || node.isEditable || node.isClickable) return
            val raw = node.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: node.text?.toString().orEmpty()
            val label = clean(raw)
            if (label.isNotBlank() && label !in labels) labels.add(label)
            if (labels.size > ControlLabels.MAX_PARTS) { invalid = true; return }
            if (depth >= ControlLabels.MAX_DEPTH) {
                if (node.childCount > 0) invalid = true
                return
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: run { invalid = true; return }
                try { visit(child, depth + 1) } finally { child.recycle() }
                if (invalid) return
            }
        }
        if (root.childCount > ControlLabels.MAX_VISITS) return ""
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: return ""
            try { visit(child, 1) } finally { child.recycle() }
            if (invalid) return ""
        }
        return ControlLabels.combine(labels)
    }

    private fun clean(raw: String): String {
        if (raw.contains('\n') || raw.contains('\r')) return ""
        val s = raw.map { if (Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt()) ' ' else it }
            .joinToString("").replace(Regex("\\s+"), " ").trim()
        return s.takeIf { it.length in 1..120 && it.toByteArray(Charsets.UTF_8).size <= 256 } ?: ""
    }

    private fun protectedLabel(text: String): Boolean = EverydayPolicy.blockedTarget(text)

    private fun isHomeApp(pkg: String): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == pkg
    }

    private fun structure(node: AccessibilityNodeInfo): String =
        "${node.viewIdResourceName.orEmpty()} ${node.className?.toString().orEmpty()}"

    private fun navigation(node: AccessibilityNodeInfo, pkg: String, text: String, ancestors: List<String>, launcher: Boolean): NavigationKind =
        NavigationPolicy.classify(pkg, text, node.className?.toString().orEmpty(), node.viewIdResourceName.orEmpty(),
            ancestors, node.isCheckable, node.isLongClickable, node.collectionItemInfo != null, launcher)

    private fun targetIdentity(node: AccessibilityNodeInfo, ancestors: List<String>): TargetIdentity {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val bounds = ControlBounds(rect.left, rect.top, rect.right, rect.bottom).takeIf { it.isValid }
        return TargetIdentity(node.uniqueId.orEmpty(), ancestors, bounds,
            node.actionList.map { it.id }.distinct().sorted(), node.isCheckable, node.isSelected)
    }

    @Suppress("DEPRECATION")
    private fun refreshedIdentity(node: AccessibilityNodeInfo): TargetIdentity {
        val ancestors = mutableListOf<String>()
        var parent = node.parent
        while (parent != null && ancestors.size < 12) {
            val current = parent
            try { ancestors.add(structure(current)); parent = current.parent } finally { current.recycle() }
        }
        parent?.recycle()
        return targetIdentity(node, ancestors)
    }

    @Suppress("DEPRECATION")
    private fun screenCurrent(snapshot: Snapshot): Boolean {
        if (!unlocked() || connection != snapshot.connection) return false
        val all = windows ?: return false
        try {
            val win = applicationWindow(all) ?: return false
            if (win.id != snapshot.windowId) return false
            val root = win.root ?: return false
            try { return root.packageName?.toString() == snapshot.packageName }
            finally { root.recycle() }
        } finally { all.forEach { it.recycle() } }
    }

    @Suppress("DEPRECATION")
    private fun refreshedNavigation(node: AccessibilityNodeInfo, pkg: String, text: String): NavigationKind {
        val ancestors = mutableListOf<String>()
        var parent = node.parent
        while (parent != null && ancestors.size < 12) {
            val current = parent
            try { ancestors.add(structure(current)); parent = current.parent } finally { current.recycle() }
        }
        parent?.recycle()
        return navigation(node, pkg, text, ancestors, isHomeApp(pkg))
    }

    private data class Scan(val snapshot: Snapshot, val selected: AccessibilityNodeInfo?, val bounds: Map<Int, ControlBounds> = emptyMap())
    internal data class Discovery(val snapshot: Snapshot, val bounds: Map<Int, ControlBounds>)
    private fun scan(target: Control? = null, discovery: Boolean = false, collectBounds: Boolean = false): Scan? =
        CommandTiming.scan { scanWindow(target, discovery, collectBounds) }

    /** Retain no AccessibilityNodeInfo beyond the synchronous confirmed click. */
    @Suppress("DEPRECATION")
    private fun scanWindow(target: Control?, discovery: Boolean, collectBounds: Boolean): Scan? {
        if (!unlocked()) return null
        val allWindows = windows ?: return null
        var selected: AccessibilityNodeInfo? = null
        var success = false
        var matchingNodes = 0
        try {
            val window = applicationWindow(allWindows) ?: return null
            val root = window.root ?: return null
            try {
                val pkg = root.packageName?.toString() ?: return null
                // The only exception to the own-package prohibition is the live,
                // identified fixture Activity. Its three local button IDs are immutable.
                val fixtureToken = if (pkg == packageName) CommandTestActivity.current?.token ?: 0L else 0L
                val fixture = fixtureToken != 0L
                if (!fixture && protectedPackage(pkg)) return null
                val appLabel = try {
                    clean(packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString())
                } catch (_: Exception) { "" }
                val launcher = !fixture && isHomeApp(pkg)
                val controls = mutableListOf<Control>()
                val telegram = TelegramLabels.supported(pkg)
                // RecyclerView can reuse a node ID for a different chat after scrolling.
                // Drop cached descendants before traversing and revalidating the list.
                if (telegram) {
                    clearCachedSubtree(root)
                    if (!root.refresh() || root.windowId != window.id || root.packageName?.toString() != pkg) return null
                }
                // Pane filtering must run on *every* Telegram scan, including
                // proposals, revalidation and direct gesture checks.
                val bounds = if (collectBounds || telegram) mutableMapOf<Int, ControlBounds>() else null
                val scratchRect = if (bounds != null) Rect() else null
                val telegramKinds = mutableMapOf<Int, TelegramPanePolicy.Kind>()
                var topicEvidence = false
                var topicRows = 0
                var topicLabeled = 0
                var nodes = 0
                var invalid = false
                var fixtureRoots = 0
                var telegramRows = 0
                var telegramLabeled = 0
                val fixtureIds = mutableSetOf<String>()
                val deadline = SystemClock.elapsedRealtime() + 2200L
                fun walk(node: AccessibilityNodeInfo, path: List<Int>, depth: Int, insideFixture: Boolean = false, ancestors: List<String> = emptyList()) {
                    if (invalid) return
                    nodes++
                    if (nodes > MAX_NODES || depth > MAX_DEPTH || SystemClock.elapsedRealtime() >= deadline) { invalid = true; return }
                    if (!node.isVisibleToUser) return
                    if (node.packageName?.toString() != pkg || node.windowId != window.id) { invalid = true; return }
                    // A visible password/credential surface blocks the entire snapshot. No values are read.
                    if (node.isPassword) { invalid = true; return }
                    if (node.isEditable) return
                    val viewId = node.viewIdResourceName.orEmpty()
                    val rootMarker = fixture && viewId == FixtureControls.ROOT_ID
                    if (rootMarker) fixtureRoots++
                    val inFixture = insideFixture || rootMarker
                    // Never read labels from the fixture's microphone, setup, confirm or other controls.
                    val expected = if (fixture && inFixture) FixtureControls.label(viewId) else null
                    val row = telegram && telegramRow(node, pkg)
                    val topic = telegram && TelegramLabels.topic(if (row) telegramDescription(node) else node.contentDescription) &&
                        node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
                    if (topic) { topicEvidence = true; topicRows++ }
                    val text = if (!fixture || expected != null) label(node) else ""
                    if (row) {
                        telegramRows++
                        if (text.isNotBlank()) { telegramLabeled++; if (topic) topicLabeled++ }
                    }
                    if (fixture && expected != null && text.isNotEmpty() && (text != expected || !fixtureIds.add(viewId))) {
                        invalid = true; return
                    }
                    if (text.isNotEmpty()) {
                        // Protected targets are ineligible, not a reason to hide other
                        // buttons. Send/post and unknown actions remain confirmation-only.
                        if (fixture || !protectedLabel(text)) {
                            if (controls.size >= MAX_CONTROLS) { invalid = true; return }
                            val kind = if (fixture) NavigationKind.NONE else navigation(node, pkg, text, ancestors, launcher)
                            // Persist chat labels only if the verified title-only
                            // extractor or explicit navigation semantics supplied them.
                            val traceable = fixture || !EverydayPolicy.chatApp(pkg) ||
                                telegramRow(node, pkg) || kind == NavigationKind.TAB || kind == NavigationKind.CHAT_ROW
                            val rect = scratchRect?.let {
                                node.getBoundsInScreen(it)
                                ControlBounds(it.left, it.top, it.right, it.bottom).takeIf { b -> b.isValid }
                            }
                            val control = Control(controls.size + 1, path, text, viewId, node.className?.toString().orEmpty(),
                                kind, traceable, if (row) rect else null, targetIdentity(node, ancestors))
                            controls.add(control)
                            if (telegram) telegramKinds[control.id] = when {
                                topic -> TelegramPanePolicy.Kind.TOPIC
                                row -> TelegramPanePolicy.Kind.CHAT
                                else -> TelegramPanePolicy.Kind.OTHER
                            }
                            if (rect != null) bounds?.put(control.id, rect)
                            if (target != null && TargetFreshness.sameTarget(target, control)) {
                                matchingNodes++
                                if (matchingNodes == 1) selected = AccessibilityNodeInfo.obtain(node)
                                else { selected?.recycle(); selected = null }
                            }
                        }
                    }
                    val count = node.childCount
                    if (count > MAX_NODES - nodes || (depth >= MAX_DEPTH && count > 0)) { invalid = true; return }
                    for (i in 0 until count) {
                        val child = node.getChild(i) ?: run { invalid = true; return }
                        try { walk(child, path + i, depth + 1, inFixture, (listOf(structure(node)) + ancestors).take(12)) } finally { child.recycle() }
                        if (invalid) return
                    }
                }
                walk(root, emptyList(), 0)
                if (invalid || (fixture && (fixtureRoots != 1 || CommandTestActivity.current?.token != fixtureToken))) return null
                val pane = if (telegram) {
                    val area = Rect()
                    window.getBoundsInScreen(area)
                    TelegramPanePolicy.filter(controls.map { c ->
                        TelegramPanePolicy.Row(c.id,c.label,telegramKinds[c.id] ?: TelegramPanePolicy.Kind.OTHER,bounds?.get(c.id))
                    }, topicEvidence, ControlBounds(area.left,area.top,area.right,area.bottom))
                } else null
                val retained = controls.filter { pane == null || it.id in pane.ids }
                val unreliable = pane?.unreliable == true || topicRows > topicLabeled || telegramRows > telegramLabeled
                if (discovery && telegram)
                    Diagnostics.record(this, "Telegram discovery • nodes=$nodes rows=$telegramRows labeled=$telegramLabeled topics=$topicRows/$topicLabeled eligible=${retained.size} suppressed=${pane?.suppressed ?: 0} complete=true")
                if (target != null && retained.count { TargetFreshness.sameTarget(target, it) } != 1) { selected?.recycle(); selected = null }
                val snap = Snapshot(connection, pkg, window.id, if (fixture) "Actwire command test" else appLabel.ifBlank { pkg },
                    retained, fixtureToken, pane?.forum == true, unreliable)
                val keptBounds = bounds?.filterKeys { id -> retained.any { it.id == id } }.orEmpty()
                success = true
                return Scan(snap, selected, keptBounds)
            } finally { root.recycle() }
        } finally {
            if (!success) selected?.recycle()
            allWindows.forEach { it.recycle() }
        }
    }

    /** No text is read until an explicit type/say endpoint, and only one
     * focused native plain-text EditText is accepted. No clipboard or IME action. */
    @Suppress("DEPRECATION")
    internal fun type(payload: String): String = editFocused(payload, false)
    internal fun undoText(): String = editFocused("", true)
    private fun editFocused(payload: String, undo: Boolean): String {
        val receipt = textUndo
        clearUndo() // a receipt is single-use, even when revalidation rejects
        if (undo && receipt == null) return "No recent verified insertion to undo."
        if ((!undo && (payload.isBlank() || payload.length > 512)) || current !== this ||
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) return "No eligible text field. Nothing typed."
        val all = windows ?: return "No eligible text field. Nothing typed."
        var selected: AccessibilityNodeInfo? = null
        var fieldPath = emptyList<Int>()
        try {
            val window = applicationWindow(all) ?: return "No eligible text field. Nothing typed."
            val root = window.root ?: return "No eligible text field. Nothing typed."
            try {
                val pkg = root.packageName?.toString() ?: return "No eligible text field. Nothing typed."
                val fixture = pkg == packageName && CommandTestActivity.current?.token != null && CommandTestActivity.current?.token != 0L
                if (!fixture && protectedPackage(pkg)) return "This app is protected. Nothing typed."
                val token = CommandTestActivity.current?.token
                var invalid = false
                var count = 0
                fun identity(node: AccessibilityNodeInfo) = listOf(node.viewIdResourceName.orEmpty(),
                    node.hintText?.toString().orEmpty(), node.contentDescription?.toString().orEmpty()).joinToString(" ")
                fun plainField(node: AccessibilityNodeInfo): Boolean {
                    val variation = node.inputType and InputType.TYPE_MASK_VARIATION
                    val plain = node.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
                        variation in listOf(InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
                            InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_FILTER)
                    val custom = node.inputType == 0 && EverydayPolicy.customComposer(pkg, identity(node))
                    return (plain || custom) && node.isEnabled && node.isVisibleToUser && node.isFocused && node.isEditable && !node.isPassword &&
                        node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT } &&
                        !EverydayPolicy.sensitiveField(identity(node)) &&
                        (!fixture || node.viewIdResourceName == FixtureControls.TEXT_ID)
                }
                fun walk(node: AccessibilityNodeInfo, depth: Int, path: List<Int> = emptyList()) {
                    if (invalid || !node.isVisibleToUser) return
                    if (++count > MAX_NODES || depth > MAX_DEPTH || node.packageName?.toString() != pkg || node.windowId != window.id || node.isPassword) {
                        invalid = true; return
                    }
                    if (node.isEditable) {
                        if (node.isFocused) {
                            if (!plainField(node) || selected != null) { invalid = true; return }
                            selected = AccessibilityNodeInfo.obtain(node)
                            fieldPath = path
                        }
                        return
                    }
                    val children = node.childCount
                    if (children > MAX_NODES - count || (depth >= MAX_DEPTH && children > 0)) { invalid = true; return }
                    for (i in 0 until children) {
                        val child = node.getChild(i) ?: run { invalid = true; return }
                        try { walk(child, depth + 1, path + i) } finally { child.recycle() }
                    }
                }
                walk(root, 0)
                val node = selected
                if (invalid || node == null || !node.refresh() || !plainField(node) ||
                    getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false ||
                    node.windowId != window.id || node.packageName?.toString() != pkg ||
                    (fixture && (CommandTestActivity.current?.token != token || node.viewIdResourceName != FixtureControls.TEXT_ID)))
                    return "Text field unavailable or protected. Nothing typed."
                // Preserve the existing contents and current selection; never replace an
                // unknown selection, submit, or invoke a keyboard action.
                val currentText = if (node.isShowingHintText) "" else node.text?.toString().orEmpty()
                val start = node.textSelectionStart
                val end = node.textSelectionEnd
                val field = FieldIdentity(connection, pkg, window.id, node.viewIdResourceName.orEmpty(),
                    node.className?.toString().orEmpty(), fieldPath,
                    node.uniqueId.orEmpty(),
                    if (fixture) token ?: 0L else 0L)
                if (undo) {
                    val prior = receipt ?: return "No recent verified insertion to undo."
                    if (!prior.accepts(SystemClock.elapsedRealtime(), field, currentText, start, end))
                        return "Text field or insertion changed. Nothing undone."
                    val restore = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, prior.before) }
                    if (!CommandTiming.request { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, restore) }) return "Android rejected text undo."
                    val selection = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, prior.start)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, prior.end)
                    }
                    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)
                    if (node.refresh() && (if (node.isShowingHintText) "" else node.text?.toString().orEmpty()) == prior.before) {
                        CommandTiming.current?.verified()
                        return "Actwire insertion undone."
                    }
                    return "Android accepted text undo; restoration not yet verified."
                }
                val next = insertText(currentText, start, end, payload)
                    ?: return "Text selection unavailable. Nothing typed."
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next.content) }
                if (!CommandTiming.request { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }) return "Android rejected text insertion."
                val cursor = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, next.cursor)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, next.cursor)
                }
                val selectedCursor = node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, cursor)
                // Require stable field identity and bounded text. Actual content
                // and cursor must match exactly when undo is requested.
                if (selectedCursor && (field.viewId.isNotBlank() || field.unique.isNotBlank()) &&
                    currentText.length <= 8192 && next.content.length <= 8192) {
                    textUndo = TextUndo(field, currentText, start, end, next.content, next.cursor,
                        SystemClock.elapsedRealtime() + 30_000L)
                    undoHandler.postDelayed(undoExpiry, 30_000L)
                    return "Android accepted text insertion. Say undo to restore the draft."
                }
                return "Android accepted text insertion. Nothing submitted."
            } finally { root.recycle() }
        } finally { selected?.recycle(); all.forEach { it.recycle() } }
    }

    @Suppress("DEPRECATION")
    internal fun foregroundPackage(): String? {
        if (!unlocked()) return null
        val all = windows ?: return null
        return try {
            val window = applicationWindow(all) ?: return null
            val root = window.root ?: return null
            try { root.packageName?.toString() } finally { root.recycle() }
        } finally { all.forEach { it.recycle() } }
    }

    internal fun goHome(): String {
        if (!unlocked()) return "Device locked or accessibility unavailable."
        return if (CommandTiming.request { performGlobalAction(GLOBAL_ACTION_HOME) }) "Android accepted Home." else "Android rejected Home."
    }

    internal fun goBack(): String {
        if (!unlocked()) return "Device locked or accessibility unavailable."
        return if (CommandTiming.request { performGlobalAction(GLOBAL_ACTION_BACK) }) "Android accepted Back." else "Android rejected Back."
    }

    internal fun appMatches(name: String): SpokenMatch.Result<Pair<String, ComponentName>> {
        if (!unlocked()) return SpokenMatch.Result(emptyList())
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = packageManager.queryIntentActivities(launcher, 0).filter {
            it.activityInfo.exported && it.activityInfo.enabled && it.activityInfo.applicationInfo.enabled &&
                !EverydayPolicy.blockedPackage(it.activityInfo.packageName)
        }.map { it.loadLabel(packageManager).toString() to ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        return SpokenMatch.rank(name, candidates.distinctBy { it.second }) { it.first }
    }

    internal fun apps(name: String): List<Pair<String, ComponentName>> = appMatches(name).matches

    internal fun openApp(app: Pair<String, ComponentName>): String {
        val (name, component) = app
        if (app !in apps(name)) return "App changed or unavailable. Try again."
        if (!unlocked()) return "Device locked; nothing opened."
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            CommandTiming.request { startActivity(intent) }
            "Android accepted opening $name."
        } catch (_: Exception) { "Android couldn't open $name." }
    }

    /** Explicit preferred packages must resolve the exact typed URI themselves.
     * Generic search may use Android's standard chooser, never fallback after
     * an attempted startActivity whose effect is not known. */
    private fun mapIntent(uri: Uri, preferredPackage: String?): Intent? {
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (preferredPackage != null) {
            if (preferredPackage.isBlank() || protectedPackage(preferredPackage)) return null
            intent.setPackage(preferredPackage)
            val handler = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return null
            if (handler.packageName != preferredPackage || !handler.exported || !handler.enabled ||
                !handler.applicationInfo.enabled) return null
            intent.setComponent(ComponentName(handler.packageName, handler.name))
        } else if (intent.resolveActivity(packageManager) == null) return null
        return intent
    }

    internal fun searchMaps(place: String, preferredPackage: String? = null): String {
        if (!unlocked()) return "Device locked or accessibility unavailable."
        if (place.isBlank() || EverydayPolicy.blockedTarget(place)) return "Protected destination rejected."
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(place)}")
        val intent = mapIntent(uri, preferredPackage)
            ?: return if (preferredPackage != null) "The selected app cannot handle map search."
                else "No installed app accepts map search."
        if (!unlocked()) return "Device locked; nothing opened."
        return try {
            CommandTiming.request { startActivity(intent) }
            "Android accepted map search for “$place”."
        } catch (_: Exception) { "Map search request failed; outcome unverified." }
    }

    internal fun navigateMaps(destination: String, preferredPackage: String? = null): String {
        if (!unlocked()) return "Device locked or accessibility unavailable."
        val clean = destination.trim()
        if (clean.isEmpty() || EverydayPolicy.blockedTarget(clean)) return "Destination unavailable."
        val query = if (clean.equals("home", ignoreCase = true)) "Home" else clean
        val uri = Uri.parse("google.navigation:q=${Uri.encode(query)}")
        // Select a handler before attempting the action; no fallback to a
        // different package or a differently interpreted search after dispatch.
        val intent = if (preferredPackage != null) mapIntent(uri, preferredPackage)
            else mapIntent(uri, "com.google.android.apps.maps") ?: mapIntent(uri, null)
        if (intent == null) return if (preferredPackage != null) "The selected app cannot handle navigation."
            else "No installed app accepts navigation. Say search maps instead."
        if (!unlocked()) return "Device locked; nothing opened."
        return try {
            CommandTiming.request { startActivity(intent) }
            "Android accepted navigation request to “$clean”. Route not verified."
        } catch (_: Exception) { "Navigation request failed; outcome unverified." }
    }

    internal fun clickControlByName(name: String): String {
        val result = propose("click $name", allowSuggestion = false)
        val proposal = result.proposal ?: return result.message
        if (!NavigationPolicy.canDirect(proposal.snapshot,proposal.control))
            return "No unique ordinary “$name” control found."
        return confirm(proposal)
    }

    private fun mediaTarget(snap: Snapshot, command: MediaCommand): Control? {
        val wanted = when (command) {
            MediaCommand.PLAY -> listOf("play", "resume", "play music", "play/pause", "play pause")
            MediaCommand.PAUSE -> listOf("pause", "stop", "play/pause", "play pause")
            MediaCommand.TOGGLE -> listOf("play/pause", "play pause", "play", "pause")
            MediaCommand.NEXT -> listOf("next", "next track", "next song", "skip", "skip to next")
            MediaCommand.PREVIOUS -> listOf("previous", "prev", "previous track", "previous song", "skip to previous")
        }
        return snap.controls.singleOrNull { EverydayPolicy.normLabel(it.label) in wanted }
            ?.takeIf { NavigationPolicy.canDirect(snap,it) }
    }

    internal fun clickMediaControl(command: MediaCommand): Boolean {
        val snap = discover() ?: return false
        val target = mediaTarget(snap,command) ?: return false
        val proposal = ClickProposal(snap,target,command.name,SystemClock.elapsedRealtime() + EXPIRE_MS,
            RankedChoice("media",target.id,100,0))
        return confirm(proposal).startsWith("Android accepted")
    }

    @Suppress("DEPRECATION")
    internal fun scroll(forward: Boolean): String {
        if (!unlocked()) return "Device locked or accessibility unavailable."
        val all = windows ?: return "Screen unavailable."
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        var selected: AccessibilityNodeInfo? = null
        try {
            val window = applicationWindow(all) ?: return "Screen unavailable."
            val root = window.root ?: return "Screen unavailable."
            try {
                val pkg = root.packageName?.toString() ?: return "Screen unavailable."
                if (protectedPackage(pkg)) return "Protected screen. Nothing scrolled."
                var visited = 0
                var invalid = false
                fun walk(node: AccessibilityNodeInfo, depth: Int) {
                    if (invalid || !node.isVisibleToUser) return
                    if (++visited > MAX_NODES || depth > MAX_DEPTH || node.isPassword ||
                        node.packageName?.toString() != pkg || node.windowId != window.id) { invalid = true; return }
                    if (node.isEnabled && node.isScrollable && node.actionList.any { it.id == action }) {
                        if (selected != null) { invalid = true; return }
                        selected = AccessibilityNodeInfo.obtain(node)
                    }
                    if (node.isEditable) return
                    for (i in 0 until node.childCount) {
                        val child = node.getChild(i) ?: run { invalid = true; return }
                        try { walk(child, depth + 1) } finally { child.recycle() }
                    }
                }
                walk(root, 0)
                val node = selected
                if (invalid || node == null || !unlocked() || !node.refresh() || !node.isVisibleToUser || !node.isEnabled ||
                    !node.isScrollable || node.windowId != window.id || node.packageName?.toString() != pkg ||
                    node.actionList.none { it.id == action }) return "No unique scrollable control. Nothing scrolled."
                return if (CommandTiming.request { node.performAction(action) }) "Android accepted scroll." else "Android rejected scroll."
            } finally { root.recycle() }
        } finally { selected?.recycle(); all.forEach { it.recycle() } }
    }

    internal fun propose(transcript: String, allowSuggestion: Boolean = true): ProposalResult {
        if (!ClickDecision.preflight(transcript)) return ProposalResult(null, "Command not accepted. No click proposed.")
        val snapshot = scan()?.snapshot ?: return ProposalResult(null, "No eligible app screen. System and sensitive screens are excluded.")
        val choice = ClickDecision.rank(transcript, snapshot)
        val target = snapshot.controls.singleOrNull { it.id == choice.id }
        if (!choice.valid || (!allowSuggestion && !choice.isExact) || target == null) return ProposalResult(null, when (choice.status) {
            "unknown" -> "Say click, tap or press followed by an exact visible control label."
            "ambiguous" -> "More than one matching control. No click proposed."
            "no_match" -> "No matching visible control. No click proposed."
            else -> "Command not accepted. No click proposed."
        })
        return ProposalResult(ClickProposal(snapshot, target, transcript, SystemClock.elapsedRealtime() + EXPIRE_MS, choice), "")
    }

    /** A read-only app pack is useful only when its real eligible label/role
     * is present. The host does not synthesize an action from a phrase. */
    internal fun contextual(snapshot: Snapshot, transcript: String): ProposalResult {
        val target = ContextCapabilities.target(snapshot, transcript)
            ?: return ProposalResult(null, "No unique eligible control for that context. Say show controls.")
        return ProposalResult(ClickProposal(snapshot, target, transcript, SystemClock.elapsedRealtime() + EXPIRE_MS,
            RankedChoice("context", target.id, 100, 0)), "")
    }

    internal fun contextGuidance(): String? =
        scan()?.snapshot?.let { ContextCapabilities.guidance(it) }

    internal fun discover(): Snapshot? = scan(discovery = true)?.snapshot?.takeIf { it.controls.isNotEmpty() }
    internal fun discoverWithBounds(): Discovery? = scan(discovery = true, collectBounds = true)
        ?.takeIf { it.snapshot.controls.isNotEmpty() }
        ?.let { Discovery(it.snapshot, it.bounds) }
    internal fun stillCurrent(snapshot: Snapshot): Boolean = scan()?.snapshot == snapshot
    internal fun choicesCurrent(snapshot: Snapshot, offered: List<Control>): Boolean =
        scan()?.snapshot?.let { TargetFreshness.choicesCurrent(snapshot, it, offered) } == true
    /** Re-rank the complete fresh accessibility snapshot before accepting
     * a high-confidence spoken match. No pixel coordinates enter this path. */
    internal fun spoken(snapshot: Snapshot, query: String, target: Control): ProposalResult {
        val fresh = scan()?.snapshot ?: return ProposalResult(null, "Screen unavailable or protected. Nothing clicked.")
        val rebound = TargetFreshness.rebind(snapshot, fresh, target)
        if (rebound == null || NavigationPolicy.consequential(query) ||
            SpokenMatch.rank(query, fresh.controls) { it.label }.direct != rebound)
            return ProposalResult(null, "Spoken target changed or is ambiguous. Nothing clicked.")
        // The final click repeats spoken-ranking against the complete fresh
        // tree; a spoken direct match is not an explicit numbered selection.
        return ProposalResult(ClickProposal(fresh, rebound, query, SystemClock.elapsedRealtime() + EXPIRE_MS,
            RankedChoice("spoken", rebound.id, 100, 0)), "")
    }

    internal fun numbered(snapshot: Snapshot, number: Int): ProposalResult {
        val fresh = scan()?.snapshot ?: return ProposalResult(null, "Screen unavailable or protected. Nothing clicked.")
        val original = snapshot.controls.singleOrNull { it.id == number }
            ?: return ProposalResult(null, "No such control number.")
        val target = TargetFreshness.rebind(snapshot, fresh, original)
            ?: return ProposalResult(null, "Screen changed. Say show controls again.")
        return ProposalResult(ClickProposal(fresh, target, "number $number", SystemClock.elapsedRealtime() + EXPIRE_MS,
            RankedChoice("number", target.id, 100, 0)), "")
    }

    /** Direct navigation uses the same fresh snapshot and complete target
     * revalidation as physical confirmation, plus a refreshed role gate. */
    internal fun directNavigation(proposal: ClickProposal, freePoint: (Int, Int) -> Boolean,
                                  onTapResult: (String) -> Unit): String =
        dispatchClick(proposal, true, freePoint, onTapResult)
    internal fun confirm(proposal: ClickProposal): String = dispatchClick(proposal, false)

    @Suppress("DEPRECATION")
    private fun dispatchClick(proposal: ClickProposal, direct: Boolean,
                              freePoint: ((Int, Int) -> Boolean)? = null,
                              onTapResult: ((String) -> Unit)? = null): String {
        if (direct && !NavigationPolicy.canDirect(proposal.snapshot, proposal.control, proposal.choice.status == "number"))
            return "Target not eligible for direct click. Nothing clicked."
        if (SystemClock.elapsedRealtime() >= proposal.expiresAt) return "Proposal expired. Nothing clicked."
        val fresh = scan(proposal.control, collectBounds = direct) ?: return "Screen unavailable or protected. Nothing clicked."
        try {
            val node = fresh.selected
            val target = TargetFreshness.rebind(proposal.snapshot, fresh.snapshot, proposal.control)
            if (target == null || node == null) return "Screen changed. Nothing clicked."
            when (proposal.choice.status) {
                "number" -> Unit // rebound by original identity, never by fresh ordinal
                "spoken" -> if (SpokenMatch.rank(proposal.transcript, fresh.snapshot.controls) { it.label }.direct != target)
                    return "Spoken target changed or became ambiguous. Nothing clicked."
                "context" -> if (ContextCapabilities.target(fresh.snapshot, proposal.transcript) != target)
                    return "Context target changed or became ambiguous. Nothing clicked."
                "media" -> {
                    val command = MediaCommand.entries.singleOrNull { it.name == proposal.transcript }
                    if (command == null || mediaTarget(fresh.snapshot,command) != target)
                        return "Media control changed or became ambiguous. Nothing clicked."
                }
                else -> {
                    val choice = ClickDecision.rank(proposal.transcript, fresh.snapshot)
                    if (!choice.valid || choice.copy(id = proposal.choice.id) != proposal.choice || choice.id != target.id)
                        return "Target changed. Nothing clicked."
                }
            }
            if (!node.refresh() || node.packageName?.toString() != fresh.snapshot.packageName ||
                node.windowId != fresh.snapshot.windowId || label(node) != proposal.control.label ||
                node.className?.toString().orEmpty() != proposal.control.className ||
                node.viewIdResourceName.orEmpty() != proposal.control.viewId ||
                refreshedIdentity(node) != target.identity || !screenCurrent(fresh.snapshot) ||
                SystemClock.elapsedRealtime() >= proposal.expiresAt ||
                (if (fresh.snapshot.fixtureToken != 0L)
                    CommandTestActivity.current?.token != fresh.snapshot.fixtureToken ||
                        FixtureControls.label(proposal.control.viewId) != proposal.control.label
                 else protectedLabel(proposal.control.label))) {
                return "Target no longer available. Nothing clicked."
            }
            proposal.control.telegramBounds?.let { expected ->
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (ControlBounds(rect.left, rect.top, rect.right, rect.bottom) != expected)
                    return "Chat moved. Ask again."
            }
            if (direct && (!NavigationPolicy.canDirect(fresh.snapshot, target, proposal.choice.status == "number") ||
                refreshedNavigation(node, fresh.snapshot.packageName, proposal.control.label) != proposal.control.navigation))
                return "Target eligibility changed. Nothing clicked."
            val accepted = CommandTiming.request { node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
            if (accepted) {
                Diagnostics.record(this, "Semantic ACTION_CLICK accepted")
                return "Android accepted the click request."
            }
            Diagnostics.record(this, "Semantic ACTION_CLICK explicitly rejected")
            // A false result is the only condition that can try a tap. Do not
            // retry an accepted action, exception or unknown outcome.
            if (direct && freePoint != null && onTapResult != null && fresh.snapshot == proposal.snapshot)
                return rejectedTap(proposal, fresh, freePoint, onTapResult)
            return "Android rejected the click request."
        } catch (_: Exception) {
            return "Click request failed; outcome unverified."
        } finally { fresh.selected?.recycle() }
    }
    @Suppress("DEPRECATION")
    private fun rejectedTap(proposal: ClickProposal, before: Scan, freePoint: (Int, Int) -> Boolean,
                            result: (String) -> Unit): String {
        fun decline(reason: String): String {
            Diagnostics.record(this, "Semantic fallback not used • $reason")
            return "Android rejected the click request. No safe fallback."
        }
        if (!unlocked() || proposal.snapshot.fixtureToken != 0L || SystemClock.elapsedRealtime() >= proposal.expiresAt)
            return decline("expired, fixture or locked")
        val again = scan(proposal.control, collectBounds = true) ?: return decline("fresh screen unavailable")
        try {
            val node = again.selected ?: return decline("target missing")
            val control = proposal.control
            val bounds = again.bounds[control.id] ?: return decline("no target bounds")
            val x = bounds.left + bounds.width / 2
            val y = bounds.top + bounds.height / 2
            val consistent = node.refresh() && node.packageName?.toString() == proposal.snapshot.packageName &&
                node.windowId == proposal.snapshot.windowId && label(node) == control.label &&
                node.className?.toString().orEmpty() == control.className &&
                node.viewIdResourceName.orEmpty() == control.viewId &&
                refreshedNavigation(node, proposal.snapshot.packageName, control.label) == control.navigation
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val currentBounds = ControlBounds(rect.left, rect.top, rect.right, rect.bottom)
            // Restrict pixel fallback to verified navigation classes or the
            // Telegram title-only DialogCell semantics. Generic buttons and
            // unknown message content never receive a coordinate fallback.
            val known = control.navigation in setOf(NavigationKind.CHAT_ROW, NavigationKind.TAB, NavigationKind.LAUNCHER_TILE) ||
                telegramRow(node, proposal.snapshot.packageName)
            val conflict = again.bounds.any { (id, other) ->
                id != control.id && SemanticTapPolicy.contains(other, x, y)
            }
            val direct = NavigationPolicy.canDirect(again.snapshot, control, proposal.choice.status == "number")
            if (!SemanticTapPolicy.permitted(true, again.snapshot == before.snapshot && again.snapshot == proposal.snapshot,
                    known, consistent && direct && currentBounds == bounds, before.bounds[control.id], bounds,
                    unlocked() && freePoint(x,y) && fallbackPointClear(proposal.snapshot.windowId,x,y), conflict))
                return decline("target identity, bounds, role or exposed point changed")
            val path = android.graphics.Path().apply { moveTo(x.toFloat(), y.toFloat()) }
            val gesture = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path,0,60)).build()
            val callback = object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) {
                    Diagnostics.record(this@ActwireAccessibilityService, "Semantic fallback tap completed • app outcome unverified")
                    result("Navigation tap dispatched. App outcome not verified.")
                }
                override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) {
                    Diagnostics.record(this@ActwireAccessibilityService, "Semantic fallback tap cancelled • no retry")
                    result("Navigation tap cancelled; outcome unverified.")
                }
            }
            val sent = CommandTiming.request { dispatchGesture(gesture, callback, android.os.Handler(android.os.Looper.getMainLooper())) }
            if (!sent) return decline("Android rejected gesture")
            Diagnostics.record(this, "Semantic fallback tap accepted • single gesture")
            return "Android accepted navigation tap request. Outcome not verified."
        } finally { again.selected?.recycle() }
    }

    @Suppress("DEPRECATION")
    private fun fallbackPointClear(windowId: Int, x: Int, y: Int): Boolean {
        val all = windows ?: return false
        try {
            val app = applicationWindow(all)?.takeIf { it.id == windowId } ?: return false
            val rect = Rect()
            app.getBoundsInScreen(rect)
            if (!rect.contains(x,y)) return false
            return all.none { other ->
                other.id != app.id && other.layer >= app.layer && run {
                    other.getBoundsInScreen(rect)
                    rect.contains(x,y)
                }
            }
        } finally { all.forEach { it.recycle() } }
    }

}
