package com.pylotlight.actwire

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Runs in a separate emulator process with the APK's DEX and ARM64 libraries.
 * Only the digest-checked public atoms.wav fixture reaches this test. */
fun main(args: Array<String>) {
    val dir = File(args.single())
    val path = dir.absolutePath.toByteArray()
    val labels = listOf("Conspira-see 👀", "Search")
    check(SpokenMatch.rank("conspiracy", labels) { it }.direct == labels.first())
    check(SpokenMatch.rank("conspiracy", labels + "Conspirasee") { it }.direct == null)
    println("Blood JNI ranking passed for unique and ambiguous speech")
    val audio = File(dir, "atoms.wav").readBytes()
    // The pinned RIFF file has a 44-byte header. Pad both ends as on the host.
    val samples = ByteBuffer.allocate(16000 + audio.size - 44 + 64000).order(ByteOrder.LITTLE_ENDIAN)
    samples.position(16000)
    samples.put(audio, 44, audio.size - 44)
    samples.rewind()
    val pcm = samples.asShortBuffer()
    val frame = ShortArray(512)
    val out = ByteArray(16384)
    val expected = listOf("Everything in the universe is made of matter.",
        "All matter is made of tiny particles called atoms.")
    check(Native.asrThreadEnter())
    var desk = 0L
    var vad = 0L
    try {
        val size = Native.asrPrepare(path, File(dir, "small").length().toInt())
        check(size > 0)
        desk = Native.asrOpen(path, size)
        check(desk != 0L)
        vad = Native.vadOpen(desk)
        check(vad != 0L)
        repeat(2) {
            pcm.rewind()
            val actual = mutableListOf<String>()
            check(Native.asrBegin(desk) && Native.streamReset(vad, false))
            while (pcm.remaining() >= frame.size) {
                pcm.get(frame)
                val status = Native.streamFrame(vad, frame)
                val event = SpeechFrame.event(status)
                if (status and SpeechFrame.DECODE == 0) continue
                val n = Native.streamRead(desk, vad, out)
                check(n in 0..out.size)
                if (event == SpeechFrame.END) {
                    actual.add(String(out, 0, n, Charsets.UTF_8))
                    check(Native.asrBegin(desk) && Native.streamReset(vad, false))
                }
            }
            check(actual == expected) { "Unexpected public fixture result: $actual" }
        }
        println("Blood JNI speech passed twice with two endpoints each, dotprod=${Native.asrDotprod()}")
    } finally {
        if (vad != 0L) Native.vadClose(vad)
        if (desk != 0L) Native.asrClose(desk)
        Native.asrThreadLeave()
    }
}
