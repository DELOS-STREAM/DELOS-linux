// SPDX-License-Identifier: GPL-3.0-or-later
// MoonBridge's native init for a system where the stream core (libdelos-core-bridge.so) cannot load (DELOS-STREAM/DELOS-linux#18).
// MoonBridge's class initializer calls init(); without any library that has it, the class cannot initialize and the shell stops
// where it first reads MoonBridge. NativeMoonlightCore loads this library only after the core failed; the stream start then reports
// the missing library instead of streaming.
#include <jni.h>

JNIEXPORT void JNICALL Java_com_limelight_nvstream_jni_MoonBridge_init(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
}
