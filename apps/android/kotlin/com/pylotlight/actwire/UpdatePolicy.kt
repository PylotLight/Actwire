package com.pylotlight.actwire

import org.json.JSONArray
import java.net.URI

/** Stable Android releases only. Same numeric version mapping as version-code.sh. */
internal object UpdatePolicy {
    const val REPO = "PylotLight/Actwire"
    const val APK = "Actwire-android-arm64.apk"
    const val CERT = "c3cb3afed49e41d0f22e5351dd1b422f4d6a3988d646a648b9afc887e8fd25fa"
    const val MAX_APK = 256L * 1024 * 1024
    const val MAX_HISTORY = 2 * 1024 * 1024
    const val HISTORY_URL = "https://api.github.com/repos/$REPO/releases?per_page=50"
    private val versionPattern = Regex("v(0|[1-9][0-9]{0,3})\\.(0|[1-9][0-9]{0,2})\\.(0|[1-9][0-9]{0,2})")
    private val sha = Regex("[0-9a-f]{64}")
    data class Asset(val url: String, val size: Long, val hash: String)
    data class Release(val tag: String, val code: Long, val date: String, val notes: String, val asset: Asset?)
    fun code(tag: String): Long? {
        val m = versionPattern.matchEntire(tag) ?: return null
        val (major, minor, patch) = m.destructured
        val n = major.toLong() * 1_000_000 + minor.toLong() * 1000 + patch.toLong()
        return n.takeIf { it in 1..2_100_000_000 }
    }
    fun apkUrl(tag: String) = "https://github.com/$REPO/releases/download/$tag/$APK"
    fun parse(json: String): List<Release> {
        val rows = JSONArray(json)
        val result = mutableListOf<Release>()
        for (i in 0 until rows.length().coerceAtMost(50)) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optBoolean("draft", true) || row.optBoolean("prerelease", true)) continue
            val tag = row.optString("tag_name")
            val code = code(tag) ?: continue
            val assets = row.optJSONArray("assets") ?: JSONArray()
            val candidates = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                .filter { it.optString("name") == APK }
            // Never choose among duplicate / malformed APKs; changelog remains readable.
            val a = candidates.singleOrNull()
            val digest = a?.optString("digest", "")?.removePrefix("sha256:") ?: ""
            val size = a?.optLong("size", -1) ?: -1
            val asset = if (a != null && a.optString("state") == "uploaded" &&
                a.optString("digest").startsWith("sha256:") && sha.matches(digest) &&
                size in 1..MAX_APK && a.optString("browser_download_url") == apkUrl(tag))
                Asset(apkUrl(tag), size, digest) else null
            result.add(Release(tag, code, row.optString("published_at").take(10),
                row.optString("body", "").take(24000), asset))
        }
        // Duplicates are invalid; do not silently select one.
        return result.groupBy { it.code }.values.mapNotNull { it.singleOrNull() }.sortedByDescending { it.code }
    }
    fun latest(history: List<Release>, installedCode: Long): Release? =
        history.maxByOrNull { it.code }?.takeIf { it.code > installedCode }
    fun allowedUrl(url: String, metadata: Boolean): Boolean = try {
        val u = URI(url)
        u.scheme == "https" && u.userInfo == null && u.fragment == null &&
            (u.port == -1 || u.port == 443) &&
            (if (metadata) url == HISTORY_URL else
                u.host in setOf("github.com", "release-assets.githubusercontent.com",
                    "objects.githubusercontent.com", "github-releases.githubusercontent.com"))
    } catch (_: Exception) { false }
    fun validPackage(expected: Release, installedCode: Long, actualCode: Long, actualName: String?,
                     actualPackage: String?, actualSigners: Set<String>, installedSigners: Set<String>): Boolean =
        expected.code > installedCode && actualCode == expected.code && actualName == expected.tag.removePrefix("v") &&
            actualPackage == "com.pylotlight.actwire" && actualSigners == setOf(CERT) &&
            installedSigners == setOf(CERT)
}
