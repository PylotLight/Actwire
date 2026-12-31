/* Thin Android JNI ABI. Capture lifecycle and the PCM meter live in Blood. */
#include <jni.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

extern uint64_t actwire_listener_open(void);
extern bool actwire_listener_close(uint64_t);
extern uint64_t actwire_listener_request(uint64_t);
extern bool actwire_listener_started(uint64_t, uint64_t);
extern bool actwire_listener_stopped(uint64_t, uint64_t);
extern bool actwire_listener_complete(uint64_t, uint64_t);
extern bool actwire_listener_fail(uint64_t, uint64_t);
extern bool actwire_listener_cancel(uint64_t);
extern uint32_t actwire_listener_phase(uint64_t);
extern uint32_t actwire_pcm_peak(const int16_t *, size_t);

#define JAVA(type, name) static type JNICALL aw_##name
#define UNUSED (void)env; (void)klass
#define EPOCH(name) JAVA(jboolean, name)(JNIEnv *env, jclass klass, jlong handle, jlong epoch) { \
    UNUSED; return actwire_listener_##name((uint64_t)handle, (uint64_t)epoch) ? JNI_TRUE : JNI_FALSE; }
JAVA(jlong, open)(JNIEnv *env, jclass klass) { UNUSED; return (jlong)actwire_listener_open(); }
JAVA(jboolean, close)(JNIEnv *env, jclass klass, jlong handle) { UNUSED; return actwire_listener_close((uint64_t)handle) ? JNI_TRUE : JNI_FALSE; }
JAVA(jlong, request)(JNIEnv *env, jclass klass, jlong handle) { UNUSED; return (jlong)actwire_listener_request((uint64_t)handle); }
EPOCH(started)
EPOCH(stopped)
EPOCH(complete)
EPOCH(fail)
JAVA(jboolean, cancel)(JNIEnv *env, jclass klass, jlong handle) { UNUSED; return actwire_listener_cancel((uint64_t)handle) ? JNI_TRUE : JNI_FALSE; }
JAVA(jint, phase)(JNIEnv *env, jclass klass, jlong handle) { UNUSED; return (jint)actwire_listener_phase((uint64_t)handle); }
JAVA(jint, peak)(JNIEnv *env, jclass klass, jshortArray pcm, jint count) {
    (void)klass;
    if (!pcm || count <= 0 || count > (*env)->GetArrayLength(env, pcm)) return 0;
    jshort *data = (*env)->GetShortArrayElements(env, pcm, NULL);
    if (!data) return 0;
    uint32_t result = actwire_pcm_peak((const int16_t *)data, (size_t)count);
    (*env)->ReleaseShortArrayElements(env, pcm, data, JNI_ABORT);
    return (jint)result;
}

/* Register the listener alongside upstream BloodView. The Blood cdylib linker
 * only guarantees declared @exports and the Android entrypoint, so do not rely
 * on name-based Java_* exports surviving link-time symbol stripping. */
extern int32_t blood_android_register_view(uint64_t);
int32_t actwire_android_register(uint64_t raw_vm) {
    int32_t version = blood_android_register_view(raw_vm);
    if (version != JNI_VERSION_1_6) return JNI_ERR;
    JavaVM *vm = (JavaVM *)(uintptr_t)raw_vm;
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass klass = (*env)->FindClass(env, "com/pylotlight/actwire/Native");
    if (!klass) return JNI_ERR;
    const JNINativeMethod methods[] = {
        {"open", "()J", aw_open},
        {"close", "(J)Z", aw_close},
        {"request", "(J)J", aw_request},
        {"started", "(JJ)Z", aw_started},
        {"stopped", "(JJ)Z", aw_stopped},
        {"complete", "(JJ)Z", aw_complete},
        {"fail", "(JJ)Z", aw_fail},
        {"cancel", "(J)Z", aw_cancel},
        {"phase", "(J)I", aw_phase},
        {"peak", "([SI)I", aw_peak},
    };
    jint ok = (*env)->RegisterNatives(env, klass, methods, sizeof methods / sizeof methods[0]);
    (*env)->DeleteLocalRef(env, klass);
    return ok == JNI_OK ? JNI_VERSION_1_6 : JNI_ERR;
}
