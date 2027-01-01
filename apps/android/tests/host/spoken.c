#include "spoken_jni.h"

// The host JVM can use standard JNI symbol resolution. Android registers
// this same implementation in JNI_OnLoad alongside the platform methods.
JNIEXPORT jint JNICALL Java_com_pylotlight_actwire_Native_spoken(
        JNIEnv *env, jclass klass, jcharArray packet, jbyteArray scores) {
    return aw_spoken(env, klass, packet, scores);
}
