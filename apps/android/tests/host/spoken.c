#include "spoken_jni.h"
#include "policy_jni.h"

// The host JVM can use standard JNI symbol resolution. Android registers
// this same implementation in JNI_OnLoad alongside the platform methods.
#define HOST_FN(ret, name) JNIEXPORT ret JNICALL Java_com_pylotlight_actwire_Native_##name

HOST_FN(jint, spoken)(JNIEnv *env, jclass klass, jcharArray packet, jbyteArray scores) {
    return aw_spoken(env, klass, packet, scores);
}
HOST_FN(jboolean, strBool)(JNIEnv *env, jclass klass, jint op, jbyteArray a, jbyteArray b) {
    return aw_strBool(env, klass, op, a, b);
}
HOST_FN(jint, strU32)(JNIEnv *env, jclass klass, jint op, jbyteArray a) {
    return aw_strU32(env, klass, op, a);
}
HOST_FN(jint, strTx)(JNIEnv *env, jclass klass, jint op, jbyteArray a, jbyteArray out) {
    return aw_strTx(env, klass, op, a, out);
}
HOST_FN(jint, navClassify)(JNIEnv *env, jclass klass, jbyteArray packet, jint flags) {
    return aw_navClassify(env, klass, packet, flags);
}
HOST_FN(jint, pageCount)(JNIEnv *env, jclass klass, jint total) {
    return aw_pageCount(env, klass, total);
}
HOST_FN(jint, armedTransition)(JNIEnv *env, jclass klass, jboolean armed, jboolean suspended, jboolean accessible) {
    return aw_armedTransition(env, klass, armed, suspended, accessible);
}
HOST_FN(jboolean, semanticTap)(JNIEnv *env, jclass klass, jint flags,
        jint l1, jint t1, jint r1, jint b1, jint l2, jint t2, jint r2, jint b2) {
    return aw_semanticTap(env, klass, flags, l1, t1, r1, b1, l2, t2, r2, b2);
}
HOST_FN(jboolean, boundsContains)(JNIEnv *env, jclass klass, jint l, jint t, jint r, jint b, jint x, jint y) {
    return aw_boundsContains(env, klass, l, t, r, b, x, y);
}
HOST_FN(jint, mediaTarget)(JNIEnv *env, jclass klass, jint idx, jint min_v, jint max_v, jboolean muted, jint pct) {
    return aw_mediaTarget(env, klass, idx, min_v, max_v, muted, pct);
}
HOST_FN(jint, mediaPercent)(JNIEnv *env, jclass klass, jint idx, jint min_v, jint max_v) {
    return aw_mediaPercent(env, klass, idx, min_v, max_v);
}
HOST_FN(jlong, cueGuardedMs)(JNIEnv *env, jclass klass, jlong ms, jboolean during_decision) {
    return aw_cueGuardedMs(env, klass, ms, during_decision);
}
HOST_FN(jint, cuePreviewBlock)(JNIEnv *env, jclass klass, jboolean reserved, jint vol, jboolean known) {
    return aw_cuePreviewBlock(env, klass, reserved, vol, known);
}
HOST_FN(jboolean, cueEligible)(JNIEnv *env, jclass klass, jbyteArray event_id, jlong ms) {
    return aw_cueEligible(env, klass, event_id, ms);
}
HOST_FN(jint, hudLayoutWidth)(JNIEnv *env, jclass klass, jint phase, jboolean has_brief) {
    return aw_hudLayoutWidth(env, klass, phase, has_brief);
}
HOST_FN(jint, hudDockWidth)(JNIEnv *env, jclass klass, jint available, jboolean has_panel, jint width) {
    return aw_hudDockWidth(env, klass, available, has_panel, width);
}
HOST_FN(jdouble, dockShift)(JNIEnv *env, jclass klass, jdouble anchor, jdouble delta, jint extent, jint size) {
    return aw_dockShift(env, klass, anchor, delta, extent, size);
}
HOST_FN(jdouble, dockAnchor)(JNIEnv *env, jclass klass, jdouble center, jint origin, jint extent, jint size) {
    return aw_dockAnchor(env, klass, center, origin, extent, size);
}
HOST_FN(jboolean, dockFling)(JNIEnv *env, jclass klass, jdoubleArray state,
        jdouble min_x, jdouble max_x, jdouble min_y, jdouble max_y, jdouble dt) {
    return aw_dockFling(env, klass, state, min_x, max_x, min_y, max_y, dt);
}
HOST_FN(jboolean, ocrBoundsNear)(JNIEnv *env, jclass klass,
        jint l1, jint t1, jint r1, jint b1, jint l2, jint t2, jint r2, jint b2) {
    return aw_ocrBoundsNear(env, klass, l1, t1, r1, b1, l2, t2, r2, b2);
}
