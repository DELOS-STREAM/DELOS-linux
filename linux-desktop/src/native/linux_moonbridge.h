#pragma once

#include <jni.h>
#include <Limelight.h>

#ifdef __cplusplus
extern "C" {
#endif

// The engine installs its native sinks before entering the shared JNI start.
int DelosLinuxStartConnection(PSERVER_INFORMATION server, PSTREAM_CONFIGURATION stream, int videoCapabilities);
void DelosLinuxStopConnection(JNIEnv*, jobject owner);
void DelosLinuxInterruptConnection(JNIEnv*, jobject owner);

JNIEXPORT jint JNICALL Java_com_limelight_nvstream_jni_MoonBridge_startConnection(
    JNIEnv*, jclass, jstring address, jstring appVersion, jstring gfeVersion, jstring rtspSessionUrl,
    jint serverCodecModeSupport, jint width, jint height, jint fps, jint bitrate, jint packetSize,
    jint streamingRemotely, jint audioConfiguration, jint supportedVideoFormats, jint clientRefreshRateX100,
    jbyteArray riAesKey, jbyteArray riAesIv, jint videoCapabilities, jint colorSpace, jint colorRange);

#ifdef __cplusplus
}
#endif
