/* Thin Android JNI ABI. Capture lifecycle and the PCM meter live in Blood. */
#include <jni.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <dlfcn.h>
#include "asr.h"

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
extern uint32_t actwire_rank(const uint8_t *, size_t, const uint8_t *, size_t, uint8_t *, size_t);
extern uint32_t actwire_plan(const uint8_t *, size_t, uint8_t *, size_t);
extern uint32_t actwire_workflow(const uint8_t *, size_t, uint8_t *, size_t);
extern uint32_t actwire_goal_hint(const uint8_t *, size_t);
extern uint32_t actwire_decide(const uint8_t *, size_t, const uint8_t *, size_t, uint8_t *, size_t);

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

/* Only the final words and opaque snapshot labels cross into the deterministic Blood matcher. */
JAVA(jint, decide)(JNIEnv *env, jclass klass, jbyteArray transcript, jbyteArray candidates, jbyteArray out) {
    (void)klass;
    if (!transcript || !candidates || !out) return 0;
    jsize tlen = (*env)->GetArrayLength(env, transcript);
    jsize clen = (*env)->GetArrayLength(env, candidates);
    jsize cap = (*env)->GetArrayLength(env, out);
    if (tlen <= 0 || clen < 0 || cap <= 0 || tlen > 1024 || clen > 65536) return 0;
    jbyte *t = (*env)->GetByteArrayElements(env, transcript, NULL);
    uint8_t empty = 0;
    jbyte *c = clen ? (*env)->GetByteArrayElements(env, candidates, NULL) : NULL;
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    uint32_t n = 0;
    if (t && (!clen || c) && o) n = actwire_decide((const uint8_t *)t, (size_t)tlen, clen ? (const uint8_t *)c : &empty,
        (size_t)clen, (uint8_t *)o, (size_t)cap);
    if (t) (*env)->ReleaseByteArrayElements(env, transcript, t, JNI_ABORT);
    if (c) (*env)->ReleaseByteArrayElements(env, candidates, c, JNI_ABORT);
    if (o) (*env)->ReleaseByteArrayElements(env, out, o, n && n <= (uint32_t)cap ? 0 : JNI_ABORT);
    return n <= (uint32_t)cap ? (jint)n : 0;
}

JAVA(jint, rank)(JNIEnv *env, jclass klass, jbyteArray transcript, jbyteArray candidates, jbyteArray out) {
    (void)klass;
    if (!transcript || !candidates || !out) return 0;
    jsize tlen = (*env)->GetArrayLength(env, transcript);
    jsize clen = (*env)->GetArrayLength(env, candidates);
    jsize cap = (*env)->GetArrayLength(env, out);
    if (tlen <= 0 || clen < 0 || cap <= 0 || tlen > 1024 || clen > 65536) return 0;
    jbyte *t = (*env)->GetByteArrayElements(env, transcript, NULL);
    uint8_t empty = 0;
    jbyte *c = clen ? (*env)->GetByteArrayElements(env, candidates, NULL) : NULL;
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    uint32_t n = 0;
    if (t && (!clen || c) && o) n = actwire_rank((const uint8_t *)t, (size_t)tlen, clen ? (const uint8_t *)c : &empty,
        (size_t)clen, (uint8_t *)o, (size_t)cap);
    if (t) (*env)->ReleaseByteArrayElements(env, transcript, t, JNI_ABORT);
    if (c) (*env)->ReleaseByteArrayElements(env, candidates, c, JNI_ABORT);
    if (o) (*env)->ReleaseByteArrayElements(env, out, o, n && n <= (uint32_t)cap ? 0 : JNI_ABORT);
    return n <= (uint32_t)cap ? (jint)n : 0;
}

JAVA(jint, goalHint)(JNIEnv *env, jclass klass, jbyteArray transcript) {
    (void)klass;
    if (!transcript) return 0;
    jsize len = (*env)->GetArrayLength(env, transcript);
    jbyte bytes[256];
    if (len <= 0 || len > 256) return 0;
    (*env)->GetByteArrayRegion(env, transcript, 0, len, bytes);
    if ((*env)->ExceptionCheck(env)) return 0;
    return (jint)actwire_goal_hint((const uint8_t *)bytes, (size_t)len);
}

JAVA(jint, plan)(JNIEnv *env, jclass klass, jbyteArray transcript, jbyteArray out) {
    (void)klass;
    if (!transcript || !out) return 0;
    jsize len = (*env)->GetArrayLength(env, transcript), cap = (*env)->GetArrayLength(env, out);
    if (len <= 0 || len > 1024 || cap <= 0) return 0;
    jbyte *t = (*env)->GetByteArrayElements(env, transcript, NULL);
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    uint32_t n = t && o ? actwire_plan((const uint8_t *)t, (size_t)len, (uint8_t *)o, (size_t)cap) : 0;
    if (t) (*env)->ReleaseByteArrayElements(env, transcript, t, JNI_ABORT);
    if (o) (*env)->ReleaseByteArrayElements(env, out, o, n && n <= (uint32_t)cap ? 0 : JNI_ABORT);
    return n <= (uint32_t)cap ? (jint)n : 0;
}

JAVA(jint, workflow)(JNIEnv *env, jclass klass, jbyteArray transcript, jbyteArray out) {
    (void)klass;
    if (!transcript || !out) return 0;
    jsize len = (*env)->GetArrayLength(env, transcript), cap = (*env)->GetArrayLength(env, out);
    if (len <= 0 || len > 1024 || cap <= 0) return 0;
    jbyte *t = (*env)->GetByteArrayElements(env, transcript, NULL);
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    uint32_t n = t && o ? actwire_workflow((const uint8_t *)t, (size_t)len, (uint8_t *)o, (size_t)cap) : 0;
    if (t) (*env)->ReleaseByteArrayElements(env, transcript, t, JNI_ABORT);
    if (o) (*env)->ReleaseByteArrayElements(env, out, o, n && n <= (uint32_t)cap ? 0 : JNI_ABORT);
    return n <= (uint32_t)cap ? (jint)n : 0;
}

/* ASR owns its Blood runtime in a separate ELF library; isolate it from the
 * window/runtime library. Load only on the serial ASR worker, never on the UI. */
static void *asr_library;
static __typeof__(&asr_prepare) prepare_asr;
static __typeof__(&asr_open) open_asr;
static __typeof__(&asr_begin) begin_asr;
static __typeof__(&asr_hear) hear_asr;
static __typeof__(&asr_close) close_asr;
static __typeof__(&asr_vad_open) open_vad;
static __typeof__(&asr_vad_probability) probability_vad;
static __typeof__(&asr_vad_reset) reset_vad;
static __typeof__(&asr_vad_close) close_vad;
static __typeof__(&blood_last_trap_code) last_trap;
static __typeof__(&blood_thread_enter) enter_asr_thread;
static __typeof__(&blood_thread_leave) leave_asr_thread;

static bool load_asr(void) {
    if (asr_library) return true;
    void *lib = dlopen("libactwire_asr.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) return false;
    prepare_asr = (__typeof__(prepare_asr))dlsym(lib, "asr_prepare");
    open_asr = (__typeof__(open_asr))dlsym(lib, "asr_open");
    begin_asr = (__typeof__(begin_asr))dlsym(lib, "asr_begin");
    hear_asr = (__typeof__(hear_asr))dlsym(lib, "asr_hear");
    close_asr = (__typeof__(close_asr))dlsym(lib, "asr_close");
    enter_asr_thread = (__typeof__(enter_asr_thread))dlsym(lib, "blood_thread_enter");
    leave_asr_thread = (__typeof__(leave_asr_thread))dlsym(lib, "blood_thread_leave");
    open_vad = (__typeof__(open_vad))dlsym(lib, "asr_vad_open");
    probability_vad = (__typeof__(probability_vad))dlsym(lib, "asr_vad_probability");
    reset_vad = (__typeof__(reset_vad))dlsym(lib, "asr_vad_reset");
    close_vad = (__typeof__(close_vad))dlsym(lib, "asr_vad_close");
    last_trap = (__typeof__(last_trap))dlsym(lib, "blood_last_trap_code");
    if (!open_vad || !probability_vad || !reset_vad || !close_vad || !last_trap || !prepare_asr || !open_asr || !begin_asr || !hear_asr || !close_asr || !enter_asr_thread || !leave_asr_thread) {
        dlclose(lib);
        return false;
    }
    asr_library = lib;
    return true;
}

JAVA(jboolean, asrThreadEnter)(JNIEnv *env, jclass klass) {
    UNUSED;
    return load_asr() && enter_asr_thread() == 0 ? JNI_TRUE : JNI_FALSE;
}
JAVA(void, asrThreadLeave)(JNIEnv *env, jclass klass) {
    UNUSED;
    if (asr_library) leave_asr_thread();
}
JAVA(jint, asrPrepare)(JNIEnv *env, jclass klass, jbyteArray folder, jint size) {
    (void)klass;
    if (!folder || size <= 0 || !load_asr()) return 0;
    jbyte *bytes = (*env)->GetByteArrayElements(env, folder, NULL);
    if (!bytes) return 0;
    uint32_t result = prepare_asr((const uint8_t *)bytes, (size_t)(*env)->GetArrayLength(env, folder), (uint32_t)size, 1u);
    (*env)->ReleaseByteArrayElements(env, folder, bytes, JNI_ABORT);
    return (jint)result;
}
JAVA(jlong, asrOpen)(JNIEnv *env, jclass klass, jbyteArray folder, jint size) {
    (void)klass;
    if (!folder || size <= 0 || !load_asr()) return 0;
    jbyte *bytes = (*env)->GetByteArrayElements(env, folder, NULL);
    if (!bytes) return 0;
    uint64_t result = open_asr((const uint8_t *)bytes, (size_t)(*env)->GetArrayLength(env, folder), (uint32_t)size, 1u);
    (*env)->ReleaseByteArrayElements(env, folder, bytes, JNI_ABORT);
    return (jlong)result;
}
JAVA(jboolean, asrBegin)(JNIEnv *env, jclass klass, jlong handle) {
    UNUSED;
    if (!handle || !load_asr()) return JNI_FALSE;
    begin_asr((uint64_t)handle, 1u, 0u);
    return last_trap() == 0 ? JNI_TRUE : JNI_FALSE;
}
JAVA(jint, asrHear)(JNIEnv *env, jclass klass, jlong handle, jshortArray pcm, jint count, jint what, jbyteArray out) {
    (void)klass;
    if (!handle || !pcm || !out || count < 0 || count > (*env)->GetArrayLength(env, pcm)
            || (what != 1 && what != 2) || !load_asr()) return 0;
    jsize cap = (*env)->GetArrayLength(env, out);
    if (cap <= 0) return 0;
    /* A zero-sample final flush is valid. The slice pointer remains nonnull. */
    int16_t empty = 0;
    jshort *samples = count ? (*env)->GetShortArrayElements(env, pcm, NULL) : NULL;
    if (count && !samples) return 0;
    jbyte *bytes = (*env)->GetByteArrayElements(env, out, NULL);
    uint32_t result = 0;
    if (bytes) {
        result = hear_asr((uint64_t)handle, count ? (const int16_t *)samples : &empty,
                          (size_t)count, (uint32_t)what, (uint8_t *)bytes, (size_t)cap);
        (*env)->ReleaseByteArrayElements(env, out, bytes, result ? 0 : JNI_ABORT);
    }
    if (samples) (*env)->ReleaseShortArrayElements(env, pcm, samples, JNI_ABORT);
    return last_trap() == 0 && result <= (uint32_t)cap ? (jint)result : 0;
}
JAVA(void, asrClose)(JNIEnv *env, jclass klass, jlong handle) {
    UNUSED;
    if (handle && load_asr()) close_asr((uint64_t)handle);
}

JAVA(jlong, vadOpen)(JNIEnv *env, jclass klass, jlong desk) {
    UNUSED;
    if (!desk || !load_asr()) return 0;
    uint64_t h = open_vad((uint64_t)desk);
    if (h && last_trap() != 0) { close_vad(h); return 0; }
    return (jlong)h;
}
JAVA(jint, vadProbability)(JNIEnv *env, jclass klass, jlong handle, jshortArray pcm) {
    (void)klass;
    if (!handle || !pcm || (*env)->GetArrayLength(env, pcm) != 512 || !load_asr()) return -1;
    jshort *samples = (*env)->GetShortArrayElements(env, pcm, NULL);
    if (!samples) return -1;
    uint32_t p = probability_vad((uint64_t)handle, (const int16_t *)samples, 512);
    (*env)->ReleaseShortArrayElements(env, pcm, samples, JNI_ABORT);
    return p <= 1000 && last_trap() == 0 ? (jint)p : -1;
}
JAVA(jboolean, vadReset)(JNIEnv *env, jclass klass, jlong handle) {
    UNUSED;
    if (!handle || !load_asr()) return JNI_FALSE;
    reset_vad((uint64_t)handle);
    return last_trap() == 0 ? JNI_TRUE : JNI_FALSE;
}
JAVA(void, vadClose)(JNIEnv *env, jclass klass, jlong handle) {
    UNUSED;
    if (handle && load_asr()) close_vad((uint64_t)handle);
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
        {"decide", "([B[B[B)I", aw_decide},
        {"rank", "([B[B[B)I", aw_rank},
        {"plan", "([B[B)I", aw_plan},
        {"workflow", "([B[B)I", aw_workflow},
        {"goalHint", "([B)I", aw_goalHint},
        {"asrThreadEnter", "()Z", aw_asrThreadEnter},
        {"asrThreadLeave", "()V", aw_asrThreadLeave},
        {"asrPrepare", "([BI)I", aw_asrPrepare},
        {"asrOpen", "([BI)J", aw_asrOpen},
        {"asrBegin", "(J)Z", aw_asrBegin},
        {"vadOpen", "(J)J", aw_vadOpen},
        {"vadProbability", "(J[S)I", aw_vadProbability},
        {"vadReset", "(J)Z", aw_vadReset},
        {"vadClose", "(J)V", aw_vadClose},
        {"asrHear", "(J[SII[B)I", aw_asrHear},
        {"asrClose", "(J)V", aw_asrClose},
    };
    jint ok = (*env)->RegisterNatives(env, klass, methods, sizeof methods / sizeof methods[0]);
    (*env)->DeleteLocalRef(env, klass);
    return ok == JNI_OK ? JNI_VERSION_1_6 : JNI_ERR;
}
