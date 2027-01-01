package com.pylotlight.actwire

import android.content.Context
import java.io.File
import java.security.MessageDigest

/** Files remain app-private; only the public model and its prepared weights are persisted. */
internal object LocalAsr {
    const val MODEL_BYTES = 30_389_548
    const val MODEL_HASH = "c713954c2c20783b69137478aa4330fe66e5e21dac39aef8862dd6dc0f045ba5"
    // At most one native inference worker, even if a service is disabled and re-enabled quickly.
    val lock = Any()

    class Model(val handle: Long, val cached: Boolean)

    fun open(context: Context): Model {
        // Keep existing baseline weights. The ARM kernel can use a different dense layout.
        val variant = if (Native.asrDotprod()) "-dotprod-v1" else ""
        val dir = File(context.noBackupFilesDir, "asr-$MODEL_HASH$variant")
        check(dir.isDirectory || dir.mkdirs()) { "Cannot create model directory" }
        val ready = File(dir, "ready1")
        val marker = File(dir, "ready.version")
        val path = dir.absolutePath.toByteArray(Charsets.UTF_8)
        val readySize = marker.takeIf { it.isFile }?.readText()?.toLongOrNull()
        if (readySize != null && readySize > 0 && readySize == ready.length() && readySize <= Int.MAX_VALUE) {
            val handle = Native.asrOpen(path, readySize.toInt())
            if (handle != 0L) return Model(handle, cached = true)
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
            return Model(handle, cached = false)
        } finally {
            // Prepared weights are sufficient for future sessions.
            model.delete()
            temp.delete()
        }
    }
}

/** Numeric ABI shared with pkg/core/speech.blood. Only END can dispatch. */
internal object SpeechFrame {
    const val START = 2
    const val END = 4
    const val TOO_LONG = 5
    const val READY = 8
    const val VOICED = 16
    const val DECODE = 32
    fun event(status: Int): Int {
        val event = status and 15
        check(status in 1..63 && event in 1..READY &&
            (event != END || status == END + DECODE) &&
            (status and DECODE == 0 || event in START..END)) { "Invalid speech frame" }
        return event
    }
}
