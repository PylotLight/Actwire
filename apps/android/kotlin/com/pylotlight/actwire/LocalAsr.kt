package com.pylotlight.actwire

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Files remain app-private; only the public model and its prepared weights are persisted. */
internal object LocalAsr {
    const val MODEL_BYTES = 30_389_548
    const val MODEL_HASH = "c713954c2c20783b69137478aa4330fe66e5e21dac39aef8862dd6dc0f045ba5"
    // At most one native inference worker, even if a service is disabled and re-enabled quickly.
    val lock = Any()

    fun open(context: Context): Long {
        val dir = File(context.noBackupFilesDir, "asr-$MODEL_HASH")
        check(dir.isDirectory || dir.mkdirs()) { "Cannot create model directory" }
        val ready = File(dir, "ready1")
        val marker = File(dir, "ready.version")
        val path = dir.absolutePath.toByteArray(Charsets.UTF_8)
        val readySize = marker.takeIf { it.isFile }?.readText()?.toLongOrNull()
        if (readySize != null && readySize > 0 && readySize == ready.length() && readySize <= Int.MAX_VALUE) {
            val handle = Native.asrOpen(path, readySize.toInt())
            if (handle != 0L) return handle
        }
        marker.delete()
        ready.delete()
        val model = File(dir, "small")
        val temp = File(dir, "small.tmp")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            context.assets.open("actwire-asr/small").use { input ->
                temp.outputStream().use { output ->
                    val bytes = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(bytes)
                        if (count < 0) break
                        digest.update(bytes, 0, count)
                        output.write(bytes, 0, count)
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            check(temp.length() == MODEL_BYTES.toLong() && actual == MODEL_HASH) { "Bundled model checksum mismatch" }
            check(temp.renameTo(model)) { "Cannot install ASR model" }
            val size = Native.asrPrepare(path, MODEL_BYTES)
            check(size > 0 && ready.length() == size.toLong()) { "BloodASR model preparation failed" }
            val handle = Native.asrOpen(path, size)
            check(handle != 0L) { "BloodASR model open failed" }
            try {
                marker.writeText(size.toString())
            } catch (e: Exception) {
                Native.asrClose(handle)
                throw e
            }
            return handle
        } finally {
            // Prepared weights are sufficient for future sessions.
            model.delete()
            temp.delete()
        }
    }
}

/** BloodASR sends committed-word suffix replacements plus a changing open suffix. */
internal class Transcript {
    private val committed = mutableListOf<String>()
    private var open = ""

    fun update(bytes: ByteArray, count: Int): String {
        check(count in 1..bytes.size) { "ASR returned no transcript packet" }
        val packet = JSONObject(String(bytes, 0, count, Charsets.UTF_8))
        val from = packet.getInt("from")
        check(from in 0..committed.size) { "ASR returned invalid word offset" }
        val words = packet.getJSONArray("words")
        while (committed.size > from) committed.removeAt(committed.lastIndex)
        for (i in 0 until words.length()) committed.add(words.getJSONArray(i).getString(0))
        open = packet.getString("open")
        return text(false)
    }

    fun text(final: Boolean): String = (committed + if (final) emptyList() else listOf(open)).filter { it.isNotBlank() }.fold("") { text, word ->
            val token = word.trim()
            val gap = if (text.isEmpty() || token.first() in ".,!?;:)]}’'") "" else " "
            text + gap + token
        }
}
