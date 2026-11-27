// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#include "Limelight.h"

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeStageName(JNIEnv* env, jobject, jint stage) {
    const char* name = LiGetStageName(stage);
    return name ? env->NewStringUTF(name) : nullptr;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeClockMillis(JNIEnv*, jobject) {
    return static_cast<jlong>(LiGetMillis());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeLaunchQueryParameters(JNIEnv* env, jobject) {
    const char* query = LiGetLaunchUrlQueryParameters();
    return query ? env->NewStringUTF(query) : nullptr;
}
