package com.pylotlight.actwire

/** Declarative, package-specific navigation only. A catalog entry must resolve
 * to precisely one eligible, already observed semantic role and label. No
 * inferred package names, arbitrary URI, coordinates, or automatic approval. */
internal object ContextCapabilities {
    data class Entry(val id: String, val phrases: Set<String>, val example: String, val labels: Set<String>, val role: String)

    private fun catalog(pkg: String): List<Entry> =
        Native.callTx(9, pkg).lineSequence().mapNotNull { line ->
            val fields = line.split('\t')
            if (fields.size != 4 || fields[3] !in setOf("tab", "chat")) return@mapNotNull null
            val phrases = fields[1].split('|')
            Entry(fields[0], phrases.toSet(), phrases.first(), fields[2].split('|').toSet(), fields[3])
        }.take(8).toList()

    private fun resolve(snapshot: Snapshot, entry: Entry): Control? {
        if (snapshot.telegramUnreliable || snapshot.telegramForum || EverydayPolicy.blockedPackage(snapshot.packageName)) return null
        // Any duplicate eligible label makes this ambiguous, even if only one
        // control advertises the desired role.
        val candidate = snapshot.controls.singleOrNull { EverydayPolicy.normLabel(it.label) in entry.labels } ?: return null
        val properRole = when (entry.role) {
            "tab" -> candidate.navigation == NavigationKind.TAB
            "chat" -> candidate.navigation != NavigationKind.NONE &&
                candidate.telegramBounds?.isValid == true && candidate.traceableLabel
            else -> false
        }
        return candidate.takeIf { properRole && NavigationPolicy.canDirect(snapshot, it) }
    }

    private fun phrase(text: String) = EverydayPolicy.normLabel(text).trimEnd('.', '!', '?')
    fun target(snapshot: Snapshot, transcript: String): Control? {
        val normalized = phrase(transcript)
        val entry = catalog(snapshot.packageName).singleOrNull { normalized in it.phrases } ?: return null
        return resolve(snapshot, entry)
    }

    fun recognized(packageName: String, transcript: String): Boolean =
        catalog(packageName).any { phrase(transcript) in it.phrases }

    fun guidance(snapshot: Snapshot): String {
        val examples = catalog(snapshot.packageName).filter { resolve(snapshot,it) != null }.map { it.example }.take(3)
        val hints = (examples + if (snapshot.controls.isNotEmpty()) listOf("show controls", "go back") else listOf("go back")).take(4)
        return "Here: " + hints.joinToString(" · ") { "“$it”" } + "."
    }
}
