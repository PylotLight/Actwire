package com.pylotlight.actwire

import java.util.Locale

/** Platform policy, not intent inference. Never treats an app name or a visible
 * control label as authority to dispatch a consequential action unattended. */
internal object EverydayPolicy {
    private val protectedPackages = Regex("(^|[._])(systemui|settings|permissioncontroller|packageinstaller|keychain|authenticator|wallet|bank|banking|payment|finance|crypto|vending|passwordmanager|securitycenter|devicepolicy)([._]|$)")
    private val protectedTargets = Regex("(^|[^a-z])(buy|purchase|pay|payment|transfer|checkout|subscribe|donate|delete|erase|remove account|reset|uninstall|install|allow|grant|approve|authorize|authorise|password|passcode|otp|pin|sign in|login|sign out|unlock|lock|shut down|reboot|enable accessibility|disable accessibility|emergency)([^a-z]|$)")
    private val sensitiveFields = Regex("password|passcode|one.?time|verification|otp|(?:^|[^a-z])pin(?:[^a-z]|$)|credential|secret|token|card.?number|cvv|cvc|account.?number|login|email.?address|phone.?number", RegexOption.IGNORE_CASE)
    private val chats = Regex("telegram|discord|whatsapp|signal|messenger|slack|teams|message|sms", RegexOption.IGNORE_CASE)
    private val role = Regex("Button|ImageView|CheckBox|RadioButton|Switch|Tab|MenuItem", RegexOption.IGNORE_CASE)
    private val navigationId = Regex("search|toolbar|navigation|action_|menu|tab|back|compose|send|attach|reaction|channel.?title|chat.?title", RegexOption.IGNORE_CASE)
    private val messageBodyId = Regex("message.?body|message.?text|bubble|chat.?preview|conversation.?preview|message.?content", RegexOption.IGNORE_CASE)
    private val composerId = Regex("composer|compose|message.?input|chat.?input|message.?edit|chat.?edit|type.?a.?message|write.?a.?message|send.?a.?message|message.?field", RegexOption.IGNORE_CASE)
    fun blockedPackage(pkg: String): Boolean = pkg == "android" ||
        protectedPackages.containsMatchIn(pkg.lowercase(Locale.ROOT)) ||
        Regex("bank|paypal|wallet|authenticator|passwordmanager|keychain|payment|crypto|finance|securitycenter", RegexOption.IGNORE_CASE).containsMatchIn(pkg)
    fun blockedTarget(label: String): Boolean = protectedTargets.containsMatchIn(label.lowercase(Locale.ROOT))
    fun sensitiveField(identity: String): Boolean = sensitiveFields.containsMatchIn(identity)
    fun chatApp(pkg: String): Boolean = chats.containsMatchIn(pkg)
    fun controlRole(pkg: String, klass: String, viewId: String): Boolean {
        // Never harvest chat bubbles/previews. Only actual role/known navigation
        // structure is eligible within messaging apps; some custom UIs abstain.
        if (!chatApp(pkg)) return true
        return !messageBodyId.containsMatchIn(viewId) &&
            (role.containsMatchIn(klass) || navigationId.containsMatchIn(viewId))
    }
    fun customComposer(pkg: String, identity: String): Boolean =
        chatApp(pkg) && composerId.containsMatchIn(identity) && !sensitiveField(identity)
    fun normLabel(value: String) = value.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private fun words(label: String) = normLabel(label).split(separators).filter { it.isNotEmpty() }

    // Keep ties in display order. Never break a tie by launcher or tree order.
    fun <T> best(query: String, candidates: List<T>, label: (T) -> String): List<T> {
        val parts = words(query)
        val key = parts.joinToString("")
        if (key.isEmpty()) return emptyList()
        val matches = mutableListOf<T>()
        var highest = 1
        for (candidate in candidates) {
            val name = label(candidate)
            val tokens = words(name)
            val compact = tokens.joinToString("")
            val score = when {
                normLabel(name) == normLabel(query) -> 6
                compact == key -> 5
                key in tokens -> 4
                key.length < 3 -> 0
                compact.startsWith(key) -> 3
                tokens.any { it.startsWith(key) } -> 2
                compact.contains(key) -> 1
                else -> 0
            }
            if (score < highest) continue
            if (score > highest) matches.clear()
            highest = score
            matches.add(candidate)
        }
        return matches
    }

    fun option(text: String): String {
        val value = normLabel(text).trimEnd('.', '!', '?')
        return value.replaceFirst(Regex("^(?:(?:click|tap|press|select|choose|pick|open) )?(?:the )?(?:(?:option|number|item) )?"), "")
    }
    fun number(value: String): Int? {
        val names = listOf("one","two","three","four","five","six","seven","eight","nine","ten")
        val ordinals = listOf("first","second","third","fourth","fifth","sixth","seventh","eighth","ninth","tenth")
        val index = maxOf(names.indexOf(value), ordinals.indexOf(value.removeSuffix(" one")))
        return value.toIntOrNull() ?: if (index >= 0) index + 1 else null
    }
    /** Applies only while a live numbered choice list is visible. */
    fun choiceNumber(spoken: String): Int? = number(option(spoken).trim().trimEnd('.', '!', '?', ',', ';', ':'))
    fun pageCount(total: Int) = (total + 9) / 10
    fun pageRange(total: Int, page: Int): IntRange? =
        if (total > 0 && page in 0 until pageCount(total)) (page * 10) until minOf(total, (page + 1) * 10) else null
}
