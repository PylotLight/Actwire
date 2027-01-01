package com.pylotlight.actwire

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.security.MessageDigest

internal object UpdateTransport {
    fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun connect(url: String, metadata: Boolean): HttpsURLConnection {
        var next = url
        repeat(5) {
            if (!UpdatePolicy.allowedUrl(next, metadata)) throw IOException("Unexpected update server.")
            val c = URL(next).openConnection() as HttpsURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.setRequestProperty("User-Agent", "Actwire-Android-Updater")
            c.setRequestProperty("Accept", if (metadata) "application/vnd.github+json" else "application/octet-stream")
            c.setRequestProperty("Accept-Encoding", "identity")
            try {
                when (c.responseCode) {
                    200 -> return c
                    301, 302, 303, 307, 308 -> {
                        val location = c.getHeaderField("Location") ?: throw IOException("Missing redirect.")
                        next = URI(next).resolve(location).toString()
                    }
                    403, 429 -> throw IOException("GitHub rate limit or access restriction. Try again later.")
                    else -> throw IOException("GitHub returned HTTP ${c.responseCode}.")
                }
            } catch (e: Exception) { c.disconnect(); throw e }
            c.disconnect()
        }
        throw IOException("Too many redirects.")
    }
    fun history(): String {
        val c = connect(UpdatePolicy.HISTORY_URL, true)
        try {
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > UpdatePolicy.MAX_HISTORY) throw IOException("Release history too large.")
                    out.write(buf, 0, n)
                }
            }
            return out.toString(Charsets.UTF_8.name())
        } finally { c.disconnect() }
    }
    fun download(asset: UpdatePolicy.Asset, destination: File, cancelled: () -> Boolean, progress: (Int) -> Unit) {
        val c = connect(asset.url, false)
        try {
            if (c.contentLengthLong >= 0 && c.contentLengthLong != asset.size) throw IOException("Download size differs from release.")
            c.inputStream.use { input ->
                destination.outputStream().use { output ->
                    copyVerified(asset, input, output, cancelled, progress)
                }
            }
        } finally { c.disconnect() }
    }

    /** Stream while enforcing the same byte and digest gates in the host tests. */
    fun copyVerified(asset: UpdatePolicy.Asset, input: InputStream, output: OutputStream,
                     cancelled: () -> Boolean, progress: (Int) -> Unit) {
        if (asset.size !in 1..UpdatePolicy.MAX_APK) throw IOException("Invalid expected download size.")
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        var old = -1
        val buf = ByteArray(65536)
        val started = System.nanoTime()
        while (true) {
            if (cancelled()) throw IOException("Download cancelled.")
            if (System.nanoTime() - started > 300_000_000_000L) throw IOException("Download timed out.")
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > asset.size || total > UpdatePolicy.MAX_APK) throw IOException("Download exceeds expected size.")
            digest.update(buf, 0, n)
            output.write(buf, 0, n)
            val percent = (total * 100 / asset.size).toInt()
            if (percent != old) { old = percent; progress(percent) }
        }
        if (total != asset.size || digest.digest().hex() != asset.hash) throw IOException("APK checksum does not match release.")
    }
}
