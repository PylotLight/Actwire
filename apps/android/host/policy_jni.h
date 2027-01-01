#pragma once
#include <jni.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

extern bool actwire_str_bool(uint32_t, const uint8_t *, size_t, const uint8_t *, size_t);
extern uint32_t actwire_str_u32(uint32_t, const uint8_t *, size_t);
extern uint32_t actwire_str_tx(uint32_t, const uint8_t *, size_t, uint8_t *, size_t);
extern uint32_t actwire_nav_classify(const uint8_t *, size_t, uint32_t);
extern uint32_t actwire_page_count(uint32_t);
extern uint32_t actwire_armed_transition(bool, bool, bool);
extern bool actwire_semantic_tap(uint32_t, int32_t, int32_t, int32_t, int32_t, int32_t, int32_t, int32_t, int32_t);
extern bool actwire_bounds_contains(int32_t, int32_t, int32_t, int32_t, int32_t, int32_t);
extern int32_t actwire_media_target(int32_t, int32_t, int32_t, bool, int32_t);
extern int32_t actwire_media_percent(int32_t, int32_t, int32_t);
extern int64_t actwire_cue_guarded_ms(int64_t, bool);
extern uint32_t actwire_cue_preview_block(bool, int32_t, bool);
extern bool actwire_cue_eligible(const uint8_t *, size_t, int64_t);
extern int32_t actwire_hud_layout_width(uint32_t, bool);
extern int32_t actwire_hud_dock_width(int32_t, bool, int32_t);
extern double actwire_dock_shift(double, double, int32_t, int32_t);
extern double actwire_dock_anchor(double, int32_t, int32_t, int32_t);
extern bool actwire_dock_fling(double *, size_t, double, double, double, double, double);
extern bool actwire_ocr_bounds_near(int32_t, int32_t, int32_t, int32_t, int32_t, int32_t, int32_t, int32_t);

static jboolean JNICALL aw_strBool(JNIEnv *env, jclass klass, jint op, jbyteArray a, jbyteArray b) {
    (void)klass;
    if (!a || !b) return JNI_FALSE;
    jsize alen = (*env)->GetArrayLength(env, a);
    jsize blen = (*env)->GetArrayLength(env, b);
    if (alen < 0 || blen < 0 || alen > 8192 || blen > 8192) return JNI_FALSE;
    uint8_t empty = 0;
    jbyte *ap = alen ? (*env)->GetByteArrayElements(env, a, NULL) : NULL;
    jbyte *bp = blen ? (*env)->GetByteArrayElements(env, b, NULL) : NULL;
    bool res = false;
    if ((!alen || ap) && (!blen || bp)) {
        res = actwire_str_bool((uint32_t)op, alen ? (const uint8_t *)ap : &empty, (size_t)alen,
            blen ? (const uint8_t *)bp : &empty, (size_t)blen);
    }
    if (ap) (*env)->ReleaseByteArrayElements(env, a, ap, JNI_ABORT);
    if (bp) (*env)->ReleaseByteArrayElements(env, b, bp, JNI_ABORT);
    return res ? JNI_TRUE : JNI_FALSE;
}

static jint JNICALL aw_strU32(JNIEnv *env, jclass klass, jint op, jbyteArray a) {
    (void)klass;
    if (!a) return 0;
    jsize alen = (*env)->GetArrayLength(env, a);
    if (alen < 0 || alen > 8192) return 0;
    uint8_t empty = 0;
    jbyte *ap = alen ? (*env)->GetByteArrayElements(env, a, NULL) : NULL;
    uint32_t res = (!alen || ap) ? actwire_str_u32((uint32_t)op, alen ? (const uint8_t *)ap : &empty, (size_t)alen) : 0;
    if (ap) (*env)->ReleaseByteArrayElements(env, a, ap, JNI_ABORT);
    return (jint)res;
}

static jint JNICALL aw_strTx(JNIEnv *env, jclass klass, jint op, jbyteArray a, jbyteArray out) {
    (void)klass;
    if (!a || !out) return 0;
    jsize alen = (*env)->GetArrayLength(env, a);
    jsize cap = (*env)->GetArrayLength(env, out);
    if (alen < 0 || cap <= 0 || alen > 16384) return 0;
    uint8_t empty = 0;
    jbyte *ap = alen ? (*env)->GetByteArrayElements(env, a, NULL) : NULL;
    jbyte *optr = (*env)->GetByteArrayElements(env, out, NULL);
    uint32_t n = 0;
    if ((!alen || ap) && optr) {
        n = actwire_str_tx((uint32_t)op, alen ? (const uint8_t *)ap : &empty, (size_t)alen,
            (uint8_t *)optr, (size_t)cap);
    }
    if (ap) (*env)->ReleaseByteArrayElements(env, a, ap, JNI_ABORT);
    if (optr) (*env)->ReleaseByteArrayElements(env, out, optr, n && n <= (uint32_t)cap ? 0 : JNI_ABORT);
    return n <= (uint32_t)cap ? (jint)n : 0;
}

static jint JNICALL aw_navClassify(JNIEnv *env, jclass klass, jbyteArray packet, jint flags) {
    (void)klass;
    if (!packet) return 0;
    jsize len = (*env)->GetArrayLength(env, packet);
    if (len <= 0 || len > 16384) return 0;
    jbyte *p = (*env)->GetByteArrayElements(env, packet, NULL);
    uint32_t res = p ? actwire_nav_classify((const uint8_t *)p, (size_t)len, (uint32_t)flags) : 0;
    if (p) (*env)->ReleaseByteArrayElements(env, packet, p, JNI_ABORT);
    return (jint)res;
}

static jint JNICALL aw_pageCount(JNIEnv *env, jclass klass, jint total) {
    (void)env; (void)klass;
    return total < 0 ? 0 : (jint)actwire_page_count((uint32_t)total);
}

static jint JNICALL aw_armedTransition(JNIEnv *env, jclass klass, jboolean armed, jboolean suspended, jboolean accessible) {
    (void)env; (void)klass;
    return (jint)actwire_armed_transition(armed == JNI_TRUE, suspended == JNI_TRUE, accessible == JNI_TRUE);
}

static jboolean JNICALL aw_semanticTap(JNIEnv *env, jclass klass, jint flags,
        jint l1, jint t1, jint r1, jint b1, jint l2, jint t2, jint r2, jint b2) {
    (void)env; (void)klass;
    return actwire_semantic_tap((uint32_t)flags, l1, t1, r1, b1, l2, t2, r2, b2) ? JNI_TRUE : JNI_FALSE;
}

static jboolean JNICALL aw_boundsContains(JNIEnv *env, jclass klass, jint l, jint t, jint r, jint b, jint x, jint y) {
    (void)env; (void)klass;
    return actwire_bounds_contains(l, t, r, b, x, y) ? JNI_TRUE : JNI_FALSE;
}

static jint JNICALL aw_mediaTarget(JNIEnv *env, jclass klass, jint idx, jint min_v, jint max_v, jboolean muted, jint pct) {
    (void)env; (void)klass;
    return (jint)actwire_media_target(idx, min_v, max_v, muted == JNI_TRUE, pct);
}

static jint JNICALL aw_mediaPercent(JNIEnv *env, jclass klass, jint idx, jint min_v, jint max_v) {
    (void)env; (void)klass;
    return (jint)actwire_media_percent(idx, min_v, max_v);
}

static jlong JNICALL aw_cueGuardedMs(JNIEnv *env, jclass klass, jlong ms, jboolean during_decision) {
    (void)env; (void)klass;
    return (jlong)actwire_cue_guarded_ms((int64_t)ms, during_decision == JNI_TRUE);
}

static jint JNICALL aw_cuePreviewBlock(JNIEnv *env, jclass klass, jboolean reserved, jint vol, jboolean known) {
    (void)env; (void)klass;
    return (jint)actwire_cue_preview_block(reserved == JNI_TRUE, vol, known == JNI_TRUE);
}

static jboolean JNICALL aw_cueEligible(JNIEnv *env, jclass klass, jbyteArray event_id, jlong ms) {
    (void)klass;
    if (!event_id) return JNI_FALSE;
    jsize len = (*env)->GetArrayLength(env, event_id);
    if (len <= 0 || len > 64) return JNI_FALSE;
    jbyte buf[64];
    (*env)->GetByteArrayRegion(env, event_id, 0, len, buf);
    if ((*env)->ExceptionCheck(env)) return JNI_FALSE;
    return actwire_cue_eligible((const uint8_t *)buf, (size_t)len, (int64_t)ms) ? JNI_TRUE : JNI_FALSE;
}

static jint JNICALL aw_hudLayoutWidth(JNIEnv *env, jclass klass, jint phase, jboolean has_brief) {
    (void)env; (void)klass;
    return (jint)actwire_hud_layout_width((uint32_t)phase, has_brief == JNI_TRUE);
}

static jint JNICALL aw_hudDockWidth(JNIEnv *env, jclass klass, jint available, jboolean has_panel, jint width) {
    (void)env; (void)klass;
    return (jint)actwire_hud_dock_width(available, has_panel == JNI_TRUE, width);
}

static jdouble JNICALL aw_dockShift(JNIEnv *env, jclass klass, jdouble anchor, jdouble delta, jint extent, jint size) {
    (void)env; (void)klass;
    return (jdouble)actwire_dock_shift((double)anchor, (double)delta, extent, size);
}

static jdouble JNICALL aw_dockAnchor(JNIEnv *env, jclass klass, jdouble center, jint origin, jint extent, jint size) {
    (void)env; (void)klass;
    return (jdouble)actwire_dock_anchor((double)center, origin, extent, size);
}

static jboolean JNICALL aw_dockFling(JNIEnv *env, jclass klass, jdoubleArray state,
        jdouble min_x, jdouble max_x, jdouble min_y, jdouble max_y, jdouble dt) {
    (void)klass;
    if (!state || (*env)->GetArrayLength(env, state) != 4) return JNI_FALSE;
    jdouble buf[4];
    (*env)->GetDoubleArrayRegion(env, state, 0, 4, buf);
    if ((*env)->ExceptionCheck(env)) return JNI_FALSE;
    bool moving = actwire_dock_fling(buf, 4, min_x, max_x, min_y, max_y, dt);
    (*env)->SetDoubleArrayRegion(env, state, 0, 4, buf);
    return moving ? JNI_TRUE : JNI_FALSE;
}

static jboolean JNICALL aw_ocrBoundsNear(JNIEnv *env, jclass klass,
        jint l1, jint t1, jint r1, jint b1, jint l2, jint t2, jint r2, jint b2) {
    (void)env; (void)klass;
    return actwire_ocr_bounds_near(l1, t1, r1, b1, l2, t2, r2, b2) ? JNI_TRUE : JNI_FALSE;
}
