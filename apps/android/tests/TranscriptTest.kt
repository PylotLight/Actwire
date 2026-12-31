package com.pylotlight.actwire

/** JVM smoke test for BloodASR delta assembly, using real org.json rather than SDK stubs. */
fun main() {
    val transcript = Transcript()
    fun update(json: String): String {
        val bytes = json.toByteArray(Charsets.UTF_8)
        return transcript.update(bytes, bytes.size)
    }
    check(update("""{"open":"A spe","from":0,"words":[]}""") == "A spe")
    check(update("""{"open":"recog","from":0,"words":[["A",0,0.2],["speech",0.2,0.5]]}""") == "A speech recog")
    check(update("""{"open":"test","from":1,"words":[["voice",0.2,0.5],["recognition",0.5,0.9]]}""") == "A voice recognition test")
    check(update("""{"open":"","from":3,"words":[["test.",0.9,1.2]]}""") == "A voice recognition test.")
    check(update("""{"open":"","from":4,"words":[]}""") == "A voice recognition test.")
    check(runCatching { update("""{"open":"","from":99,"words":[]}""") }.isFailure)
    println("Transcript delta tests passed")
}
