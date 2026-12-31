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
    fun <T> exactLaunch(label: String, candidates: List<Pair<String, T>>): List<T> =
        candidates.filter { normLabel(it.first) == normLabel(label) }.map { it.second }.distinct()
    fun pageCount(total: Int) = (total + 9) / 10
    fun pageRange(total: Int, page: Int): IntRange? =
        if (total > 0 && page in 0 until pageCount(total)) (page * 10) until minOf(total, (page + 1) * 10) else null
}
