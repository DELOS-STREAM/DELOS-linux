// PyroWave needs Vulkan 1.3, which the 32-bit ABIs never get: Delos reports it as unavailable there.
#include <jni.h>

JNIEXPORT jboolean JNICALL
Java_com_limelight_binding_video_PyroWaveRenderer_nativeIsAvailable(JNIEnv *env, jclass clazz) {
    return JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_limelight_binding_video_PyroWaveRenderer_nativeCreate(JNIEnv *env, jclass clazz, jobject surface, jboolean stage,
                                                               jint width, jint height, jint frameRate, jboolean chroma444,
                                                               jboolean fullRange, jint matrix, jboolean tenBit) {
    return 0;
}

JNIEXPORT jboolean JNICALL Java_com_limelight_binding_video_PyroWaveRenderer_nativeSetOutput(JNIEnv *env, jclass clazz, jlong handle, jobject surface, jboolean stage) { return JNI_FALSE; }
JNIEXPORT jlong JNICALL Java_com_limelight_binding_video_PyroWaveRenderer_nativeGetPresentedFrames(JNIEnv *env, jclass clazz, jlong handle) { return 0; }
JNIEXPORT void JNICALL Java_com_limelight_binding_video_PyroWaveRenderer_nativeSetLaunchArrivalPose(JNIEnv *env, jclass clazz, jlong handle, jboolean prepare, jfloat progress, jfloat scaleX, jfloat scaleY, jfloat skew, jfloat warp, jfloat blur, jfloat chromatic, jfloat maxBlurSourcePixels) {}
JNIEXPORT jboolean JNICALL Java_com_limelight_binding_video_PyroWaveRenderer_nativeIsLaunchArrivalReady(JNIEnv *env, jclass clazz, jlong handle) { return JNI_FALSE; }
JNIEXPORT jboolean JNICALL Java_com_limelight_binding_video_PyroWaveRenderer_nativeIsLaunchArrivalComplete(JNIEnv *env, jclass clazz, jlong handle) { return JNI_FALSE; }
JNIEXPORT jstring JNICALL Java_com_limelight_binding_video_PyroWaveRenderer_nativeGetLaunchArrivalError(JNIEnv *env, jclass clazz, jlong handle) { return (*env)->NewStringUTF(env, "PyroWave launch arrival is unavailable on this ABI (Vulkan 1.3 renderer required)"); }
JNIEXPORT jboolean JNICALL Java_com_limelight_binding_video_PyroWaveRenderer_nativeHasPresentedFrame(JNIEnv *env, jclass clazz, jlong handle) { return JNI_FALSE; }

JNIEXPORT jint JNICALL
Java_com_limelight_binding_video_PyroWaveRenderer_nativeGetLastGpuDecodeUs(JNIEnv *env, jclass clazz, jlong handle) {
    return 0;
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_video_PyroWaveRenderer_nativeSetHdrMode(JNIEnv *env, jclass clazz, jlong handle, jboolean enabled) {
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_video_PyroWaveRenderer_nativeTakeStats(JNIEnv *env, jclass clazz, jlongArray out) {
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_video_PyroWaveRenderer_nativeDestroy(JNIEnv *env, jclass clazz, jlong handle) {
}
