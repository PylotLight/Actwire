package com.pylotlight.actwire

import org.json.JSONArray
import org.json.JSONObject

fun main() {
    fun checkThat(value: Boolean) = check(value)
    fun release(tag: String, draft: Boolean = false, pre: Boolean = false, url: String = UpdatePolicy.apkUrl(tag),
                digest: String = "sha256:" + "a".repeat(64), size: Long = 45038960): JSONObject =
        JSONObject().put("tag_name", tag).put("draft", draft).put("prerelease", pre)
            .put("published_at", "2027-01-01T09:50:00Z").put("body", "Release notes")
            .put("assets", JSONArray().put(JSONObject().put("name", UpdatePolicy.APK)
                .put("state", "uploaded").put("size", size).put("digest", digest).put("browser_download_url", url)))
    fun parse(vararg entries: JSONObject) = UpdatePolicy.parse(JSONArray(entries.toList()).toString())
    checkThat(UpdatePolicy.code("v0.0.23") == 23L)
    checkThat(UpdatePolicy.code("v1.2.3") == 1002003L)
    for (bad in listOf("v0.0.0", "v0.00.23", "v0.0.23-beta", "v1.1000.1", "v9999.0.1", "0.0.24", "v0.0.-1"))
        checkThat(UpdatePolicy.code(bad) == null)
    val rows = parse(release("v0.0.23"), release("v0.0.9"), release("v0.0.25", draft = true),
        release("v0.0.26", pre = true), release("v0.0.24"))
    checkThat(rows.map { it.code } == listOf(24L, 23L, 9L))
    checkThat(UpdatePolicy.latest(rows, 23)?.code == 24L)
    checkThat(UpdatePolicy.latest(rows, 24) == null)
    checkThat(UpdatePolicy.latest(rows, 25) == null)
    checkThat(parse(release("v0.0.24"), release("v0.0.24")).isEmpty())
    checkThat(parse(release("v0.0.24", url = "https://example.com/file.apk")).single().asset == null)
    checkThat(parse(release("v0.0.24", digest = "a".repeat(64))).single().asset == null)
    checkThat(parse(release("v0.0.24", digest = "sha256:broken")).single().asset == null)
    checkThat(parse(release("v0.0.24", size = UpdatePolicy.MAX_APK + 1)).single().asset == null)
    checkThat(parse(release("v0.0.24", size = 0)).single().asset == null)
    val latest = rows.first()
    val cert = setOf(UpdatePolicy.CERT)
    checkThat(UpdatePolicy.validPackage(latest, 23, 24, "0.0.24", "com.pylotlight.actwire", cert, cert))
    checkThat(!UpdatePolicy.validPackage(latest, 24, 24, "0.0.24", "com.pylotlight.actwire", cert, cert))
    checkThat(!UpdatePolicy.validPackage(latest, 23, 25, "0.0.24", "com.pylotlight.actwire", cert, cert))
    checkThat(!UpdatePolicy.validPackage(latest, 23, 24, "0.0.25", "com.pylotlight.actwire", cert, cert))
    checkThat(!UpdatePolicy.validPackage(latest, 23, 24, "0.0.24", "com.attacker.app", cert, cert))
    checkThat(!UpdatePolicy.validPackage(latest, 23, 24, "0.0.24", "com.pylotlight.actwire", setOf("a"), cert))
    checkThat(!UpdatePolicy.validPackage(latest, 23, 24, "0.0.24", "com.pylotlight.actwire", cert, setOf("a")))
    checkThat(!UpdatePolicy.validPackage(latest, 23, 24, "0.0.24", "com.pylotlight.actwire", cert + "a", cert))
    checkThat(UpdatePolicy.allowedUrl(UpdatePolicy.HISTORY_URL, true))
    checkThat(UpdatePolicy.allowedUrl(UpdatePolicy.apkUrl("v0.0.24"), false))
    checkThat(UpdatePolicy.allowedUrl("https://release-assets.githubusercontent.com/github-production-release-asset/1?sig=abc", false))
    for (bad in listOf("http://github.com/x", "https://github.com.attacker.com/a", "https://github.com@evil.com/a",
        "https://evil@github.com/a", "https://github.com:444/a", "file:///tmp/a"))
        checkThat(!UpdatePolicy.allowedUrl(bad, false))
    checkThat(!UpdatePolicy.allowedUrl("https://github.com/a", true))
    checkThat(UpdateTransport.sha256("abc".toByteArray()) == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    val bytes = "abc".toByteArray()
    val correct = UpdatePolicy.Asset(UpdatePolicy.apkUrl("v0.0.24"), bytes.size.toLong(), UpdateTransport.sha256(bytes))
    fun copied(asset: UpdatePolicy.Asset, input: ByteArray, cancel: Boolean = false): Boolean = runCatching {
        val output = java.io.ByteArrayOutputStream()
        UpdateTransport.copyVerified(asset, input.inputStream(), output, { cancel }, {})
        output.toByteArray().contentEquals(input)
    }.getOrDefault(false)
    checkThat(copied(correct, bytes))
    checkThat(!copied(correct, "abd".toByteArray()))
    checkThat(!copied(correct, "ab".toByteArray()))
    checkThat(!copied(correct, "abcd".toByteArray()))
    checkThat(!copied(correct, bytes, true))
    println("Update policy: numeric ordering, release filtering, integrity, signer, package and redirect gates passed")
}
