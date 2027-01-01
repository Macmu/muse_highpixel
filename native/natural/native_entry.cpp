// Native entry points for the X8 Ultra natural photo mode.
//
// The module's Xposed hook loads this library in com.oplus.camera and calls
// NaturalNative.applySunsetOff() from Java. A native_init symbol is also kept so an
// LSPosed/third-party native loader that reads assets/native_init can start the same worker.
#include <android/log.h>
#include <cstdint>
#include <jni.h>

#include "native_hooks.h"

extern "C" __attribute__((visibility("default"), used))
void *native_init(const void *entries) {
    (void)entries;
    startSunsetOff();
    return nullptr;
}

extern "C" __attribute__((visibility("default"), used))
JNIEXPORT void JNICALL
Java_local_jiege_aicomposition_natural_NaturalNative_applySunsetOff(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    startSunsetOff();
}
