#pragma once
#include <jni.h>
#include <stdint.h>

extern uint32_t actwire_spoken(const uint16_t *, size_t, uint8_t *, size_t);

// Preserve UTF-16 code units and make a single call for the full snapshot.
// Failed/partial packets must never yield a winner. Use stack buffers for
// typical snapshots to avoid ART array pinning/malloc on the ranking hot path.
static jint JNICALL aw_spoken(JNIEnv *env, jclass klass, jcharArray packet, jbyteArray scores) {
    (void)klass;
    if (!packet || !scores) return 0;
    jsize n = (*env)->GetArrayLength(env, packet);
    jsize count = (*env)->GetArrayLength(env, scores);
    if (n < 1 || n > 131072 || count < 1 || count > 4096) return 0;
    if (n <= 4096 && count <= 512) {
        jchar text[4096];
        jbyte out[512];
        (*env)->GetCharArrayRegion(env, packet, 0, n, text);
        if ((*env)->ExceptionCheck(env)) return 0;
        uint32_t code = actwire_spoken(text, (size_t)n, (uint8_t *)out, (size_t)count);
        if (code && code <= 101) {
            (*env)->SetByteArrayRegion(env, scores, 0, count, out);
            if ((*env)->ExceptionCheck(env)) return 0;
        }
        return code <= 101 ? (jint)code : 0;
    }
    jchar *text = (*env)->GetCharArrayElements(env, packet, NULL);
    if (!text) return 0;
    jbyte *out = (*env)->GetByteArrayElements(env, scores, NULL);
    uint32_t code = out ? actwire_spoken(text, (size_t)n, (uint8_t *)out, (size_t)count) : 0;
    (*env)->ReleaseCharArrayElements(env, packet, text, JNI_ABORT);
    if (out) (*env)->ReleaseByteArrayElements(env, scores, out, code && code <= 101 ? 0 : JNI_ABORT);
    return code <= 101 ? (jint)code : 0;
}
