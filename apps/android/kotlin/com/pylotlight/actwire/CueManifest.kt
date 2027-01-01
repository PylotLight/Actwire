package com.pylotlight.actwire

import org.json.JSONObject
import java.util.Locale

internal data class CueClip(
    val id: String, val label: String, val category: String, val tags: List<String>,
    val durationMs: Long
) {
    val searchText = listOf(id.replace('_',' '),label,category).plus(tags).joinToString(" ").lowercase(Locale.ROOT)
}

internal data class CueLibrary(
    val clips: List<CueClip>, val maps: Map<String,Map<String,String>>
) {
    val byId = clips.associateBy { it.id }
    val categories = clips.map { it.category }.distinct().sortedBy { it.lowercase(Locale.ROOT) }
    val packs = maps.keys.associateWith { CueManifest.packTitle(it) }
    fun resolve(pack: String,event: CueEvent,override: String): String? {
        if (pack == CueManifest.OFF || override == CueManifest.OFF) return null
        if (override in byId) return override
        return maps[pack]?.get(event.id)?.takeIf { it in byId }
    }
}

/** Manifest is build-verified; no external/custom file paths or arbitrary audio.
 * Version 1 without category/label/tags remains compatible. Unknown metadata
 * keys are ignored, while malformed identities/durations fail closed. */
internal object CueManifest {
    const val DEFAULT = "quiet"
    const val OFF = "off"
    const val PACK_DEFAULT = "pack"
    const val MAX_CLIPS = 512
    private val idPattern = Regex("[a-z0-9_]{1,64}")
    private val shaPattern = Regex("[0-9a-f]{64}")
    val empty = CueLibrary(emptyList(), linkedMapOf(OFF to emptyMap()))
    fun title(id: String) = id.split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
    fun packTitle(id: String) = when(id) {
        OFF -> "Off"
        DEFAULT -> "Quiet minimal"
        "ruby" -> "Ruby glass"
        "mechanical" -> "Mechanical"
        "crystal" -> "Crystal chime"
        "ceramic" -> "Ceramic soft"
        "brass" -> "Brass studio"
        "alpaca" -> "Alpaca switches"
        "topre" -> "Topre thock"
        "crisp" -> "Crisp compact"
        "bubble" -> "Pop & bubble"
        else -> title(id)
    }
    private fun cleanMeta(s: String, limit: Int): String? =
        s.trim().takeIf { it.isNotEmpty() && it.length <= limit && it.none { ch ->
            Character.isISOControl(ch) || Character.getType(ch) == Character.FORMAT.toInt()
        } }

    fun parse(text: String): CueLibrary? = try {
        require(text.length <= 512*1024)
        val root=JSONObject(text)
        require(root.getInt("schema")==1 && Regex("[0-9a-f]{40}").matches(root.getString("revision")))
        val raw=root.getJSONArray("clips")
        require(raw.length() in 1..MAX_CLIPS)
        val seen=mutableSetOf<String>()
        val list=(0 until raw.length()).map { i ->
            val o=raw.getJSONObject(i)
            val id=o.getString("id")
            val duration=o.getLong("duration_ms")
            require(idPattern.matches(id) && seen.add(id) && o.getString("file")=="$id.ogg" &&
                shaPattern.matches(o.getString("sha256")) && duration in 1..CuePolicy.MAX_CLIP_MS)
            val label=cleanMeta(o.optString("label"),80) ?: title(id)
            val category=cleanMeta(o.optString("category"),48) ?: "Other"
            val tags=o.optJSONArray("tags")?.let { arr ->
                (0 until minOf(arr.length(),12)).mapNotNull { cleanMeta(arr.optString(it),40) }.distinct()
            }.orEmpty()
            CueClip(id,label,category,tags,duration)
        }
        val packs=root.getJSONObject("packs")
        val keys=packs.keys().asSequence().toList()
        require(keys.size in 1..16 && keys.all(idPattern::matches))
        val ordered=linkedMapOf<String,Map<String,String>>()
        ordered[OFF]=emptyMap()
        val present=CueEvent.entries.map { it.id }.toSet()
        val featured = listOf(DEFAULT, "ruby", "mechanical", "crystal", "ceramic", "brass", "alpaca", "topre", "crisp", "bubble")
        for (key in featured.filter(keys::contains) + keys.filterNot { it == OFF || it in featured }) {
            val map=packs.getJSONObject(key)
            ordered[key]=map.keys().asSequence().filter { it in present }.associateWith { event ->
                map.getString(event).also { require(it in seen) }
            }
        }
        require(OFF !in keys || packs.getJSONObject(OFF).length()==0)
        CueLibrary(list,ordered)
    } catch (_: Exception) { null }
}

/** A recommended list is a convenience, never authority for a cue. Duration
 * eligibility is independent of category and search, and still enforced by
 * capture runtime guards even for previously stored preferences. */
internal object CuePickerPolicy {
    fun eligible(clip: CueClip,event: CueEvent?): Boolean = when(event) {
        CueEvent.LISTEN_START -> CuePolicy.activationAllowed(clip.durationMs)
        CueEvent.CHOICE,CueEvent.ACKNOWLEDGE,CueEvent.ERROR,CueEvent.CANCEL -> clip.durationMs<=CuePolicy.MAX_DECISION_CLIP_MS
        else -> clip.durationMs in 1..CuePolicy.MAX_CLIP_MS
    }
    private val hints=mapOf(
        CueEvent.UI_TAP to listOf("tap","click","button","tick","detent","snap","thock","keyboard","key"),
        CueEvent.MENU_OPEN to listOf("menu","transition","whoosh","swipe","motion","slide","sweep"),
        CueEvent.ARM to listOf("activate","activation","power up","toggle on","riser","positive","confirm","pop in","chime"),
        CueEvent.DISARM to listOf("deactivate","activation","power down","toggle off","close","pop out","reverse","soft"),
        CueEvent.LISTEN_START to listOf("activate","activation","start","toggle on","pop in","riser","chime","tap"),
        CueEvent.LISTEN_STOP to listOf("stop","activation","toggle off","pop out","power down","close","cancel"),
        CueEvent.CHOICE to listOf("choice","detent","option","attention","alert","pop","question"),
        CueEvent.ACKNOWLEDGE to listOf("ack","success","confirm","confirmation","positive","chime","glass","pop","thock"),
        CueEvent.ERROR to listOf("error","warning","alert","alarm","thud","negative","reject"),
        CueEvent.CANCEL to listOf("cancel","close","off","pop out","reverse","dismiss")
    )
    fun recommended(clip:CueClip,event:CueEvent):Boolean =
        eligible(clip,event) && (clip.tags.any { it.lowercase(Locale.ROOT)==event.id } ||
            hints[event].orEmpty().any { it in clip.searchText })
    fun filter(library:CueLibrary,query:String,category:String?,event:CueEvent?,recommendedOnly:Boolean):List<CueClip> {
        val terms=query.lowercase(Locale.ROOT).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return library.clips.filter { c ->
            (category==null || c.category==category) &&
                (!recommendedOnly || event==null || recommended(c,event)) &&
                terms.all { it in c.searchText }
        }
    }
}

/** The cache is an LRU of sampled audio, not search results. Keep the selected
 * current event sounds and any current/queued audition; previews evict older
 * inactive samples instead of loading the entire catalogue. */
internal object CueCachePolicy {
    const val MAX_SAMPLES=24
    fun evict(lru:List<String>,protected:Set<String>,current:String?):String? =
        lru.firstOrNull { it != current && it !in protected }
}
