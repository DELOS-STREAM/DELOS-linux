// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#include "Limelight.h"

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <vector>

namespace {
JavaVM* g_vm = nullptr;
jobject g_listener = nullptr;
jobject g_renderer = nullptr;
jobject g_owner = nullptr;
bool g_is_connected = false;
std::atomic<bool> g_cancel_requested{false};
std::mutex g_refs_mutex;
jmethodID g_stage_starting = nullptr;
jmethodID g_stage_complete = nullptr;
jmethodID g_stage_failed = nullptr;
jmethodID g_connection_started = nullptr;
jmethodID g_connection_terminated = nullptr;
jmethodID g_status_update = nullptr;
jmethodID g_video_setup = nullptr;
jmethodID g_video_start = nullptr;
jmethodID g_video_stop = nullptr;
jmethodID g_video_cleanup = nullptr;
jmethodID g_video_submit = nullptr;
jmethodID g_audio_init = nullptr;
jmethodID g_audio_start = nullptr;
jmethodID g_audio_stop = nullptr;
jmethodID g_audio_cleanup = nullptr;
jmethodID g_audio_submit = nullptr;

void secureClear(char* data, size_t length) {
    volatile unsigned char* cursor = reinterpret_cast<volatile unsigned char*>(data);
    while (length-- != 0) *cursor++ = 0;
}

int streamEncryptionFlags() {
#if defined(__x86_64__) || defined(__i386__)
    __builtin_cpu_init();
    if (__builtin_cpu_supports("aes")) return ENCFLG_ALL;
#endif
    return ENCFLG_AUDIO;
}

JNIEnv* callbackEnv(bool& detach) {
    detach = false;
    if (g_vm == nullptr) return nullptr;
    JNIEnv* env = nullptr;
    jint result = g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (result == JNI_OK) return env;
    if (result != JNI_EDETACHED || g_vm->AttachCurrentThread(reinterpret_cast<void**>(&env), nullptr) != JNI_OK) return nullptr;
    detach = true;
    return env;
}

void finishCallback(JNIEnv* env, bool detach) {
    if (env != nullptr && env->ExceptionCheck()) env->ExceptionClear();
    if (detach) g_vm->DetachCurrentThread();
}

void listenerVoid(jmethodID method, jint value) {
    if (g_listener == nullptr || method == nullptr) return;
    bool detach;
    JNIEnv* env = callbackEnv(detach);
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, method, value);
    finishCallback(env, detach);
}

void cbStageStarting(int stage) {
    if (g_cancel_requested.exchange(false)) LiInterruptConnection();
    listenerVoid(g_stage_starting, stage);
}
void cbStageComplete(int stage) { listenerVoid(g_stage_complete, stage); }
void cbConnectionStarted() {
    if (g_listener == nullptr || g_connection_started == nullptr) return;
    bool detach;
    JNIEnv* env = callbackEnv(detach);
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, g_connection_started);
    finishCallback(env, detach);
}
void cbConnectionTerminated(int error) { listenerVoid(g_connection_terminated, error); }
void cbStatusUpdate(int status) { listenerVoid(g_status_update, status); }
void cbStageFailed(int stage, int error) {
    if (g_listener == nullptr || g_stage_failed == nullptr) return;
    bool detach;
    JNIEnv* env = callbackEnv(detach);
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, g_stage_failed, stage, error);
    finishCallback(env, detach);
}

int cbVideoSetup(int format, int width, int height, int rate, void*, int) {
    if (g_renderer == nullptr || g_video_setup == nullptr) return -1;
    bool detach;
    JNIEnv* env = callbackEnv(detach);
    if (env == nullptr) return -1;
    jboolean accepted = env->CallBooleanMethod(g_renderer, g_video_setup, format, width, height, rate);
    bool failed = env->ExceptionCheck();
    finishCallback(env, detach);
    return failed || accepted != JNI_TRUE ? -1 : 0;
}
void rendererVoid(jmethodID method) {
    if (g_renderer == nullptr || method == nullptr) return;
    bool detach;
    JNIEnv* env = callbackEnv(detach);
    if (env == nullptr) return;
    env->CallVoidMethod(g_renderer, method);
    finishCallback(env, detach);
}
void cbVideoStart() { rendererVoid(g_video_start); }
void cbVideoStop() { rendererVoid(g_video_stop); }
void cbVideoCleanup() { rendererVoid(g_video_cleanup); }

int cbVideoSubmit(PDECODE_UNIT unit) {
    if (g_renderer == nullptr || g_video_submit == nullptr || unit == nullptr || unit->fullLength <= 0 || unit->fullLength > 256 * 1024 * 1024) return DR_NEED_IDR;
    std::vector<jbyte> bytes(static_cast<size_t>(unit->fullLength));
    size_t copied = 0;
    for (PLENTRY entry = unit->bufferList; entry != nullptr; entry = entry->next) {
        if (entry->data == nullptr || entry->length <= 0 || copied + static_cast<size_t>(entry->length) > bytes.size()) return DR_NEED_IDR;
        std::memcpy(bytes.data() + copied, entry->data, static_cast<size_t>(entry->length));
        copied += static_cast<size_t>(entry->length);
    }
    if (copied != bytes.size()) return DR_NEED_IDR;
    bool detach;
    JNIEnv* env = callbackEnv(detach);
    if (env == nullptr) return DR_NEED_IDR;
    jbyteArray payload = env->NewByteArray(static_cast<jsize>(bytes.size()));
    if (payload != nullptr && !bytes.empty()) env->SetByteArrayRegion(payload, 0, static_cast<jsize>(bytes.size()), bytes.data());
    jint result = DR_NEED_IDR;
    if (payload != nullptr && !env->ExceptionCheck()) {
        result = env->CallIntMethod(g_renderer, g_video_submit, payload, unit->frameNumber, unit->frameType,
                                   static_cast<jlong>(unit->presentationTimeUs), unit->hdrActive ? JNI_TRUE : JNI_FALSE,
                                   static_cast<jint>(unit->colorspace));
    }
    if (payload != nullptr) env->DeleteLocalRef(payload);
    bool failed = env->ExceptionCheck();
    finishCallback(env, detach);
    return failed ? DR_NEED_IDR : result;
}

int cbAudioInit(int audioConfig, const POPUS_MULTISTREAM_CONFIGURATION opus, void*, int) {
    if (g_renderer == nullptr || g_audio_init == nullptr || opus == nullptr || opus->channelCount < 1 || opus->channelCount > AUDIO_CONFIGURATION_MAX_CHANNEL_COUNT) return -1;
    bool detach;
    JNIEnv* env = callbackEnv(detach);
    if (env == nullptr) return -1;
    jbyteArray mapping = env->NewByteArray(opus->channelCount);
    if (mapping != nullptr) env->SetByteArrayRegion(mapping, 0, opus->channelCount, reinterpret_cast<const jbyte*>(opus->mapping));
    jboolean accepted = JNI_FALSE;
    if (mapping != nullptr && !env->ExceptionCheck()) {
        accepted = env->CallBooleanMethod(g_renderer, g_audio_init, audioConfig, opus->sampleRate, opus->channelCount,
                                          opus->streams, opus->coupledStreams, opus->samplesPerFrame, mapping);
    }
    if (mapping != nullptr) env->DeleteLocalRef(mapping);
    bool failed = env->ExceptionCheck();
    finishCallback(env, detach);
    return failed || accepted != JNI_TRUE ? -1 : 0;
}
void cbAudioStart() { rendererVoid(g_audio_start); }
void cbAudioStop() { rendererVoid(g_audio_stop); }
void cbAudioCleanup() { rendererVoid(g_audio_cleanup); }
void cbAudioSubmit(char* data, int length) {
    if (g_renderer == nullptr || g_audio_submit == nullptr || data == nullptr || length <= 0 || length > 16 * 1024 * 1024) return;
    bool detach;
    JNIEnv* env = callbackEnv(detach);
    if (env == nullptr) return;
    jbyteArray payload = env->NewByteArray(length);
    if (payload != nullptr) {
        env->SetByteArrayRegion(payload, 0, length, reinterpret_cast<const jbyte*>(data));
        if (!env->ExceptionCheck()) env->CallVoidMethod(g_renderer, g_audio_submit, payload);
        env->DeleteLocalRef(payload);
    }
    finishCallback(env, detach);
}

CONNECTION_LISTENER_CALLBACKS connectionCallbacks = {
    .stageStarting = cbStageStarting, .stageComplete = cbStageComplete, .stageFailed = cbStageFailed,
    .connectionStarted = cbConnectionStarted, .connectionTerminated = cbConnectionTerminated,
    .connectionStatusUpdate = cbStatusUpdate,
};
DECODER_RENDERER_CALLBACKS videoCallbacks = {
    .setup = cbVideoSetup, .start = cbVideoStart, .stop = cbVideoStop, .cleanup = cbVideoCleanup,
    .submitDecodeUnit = cbVideoSubmit,
};
AUDIO_RENDERER_CALLBACKS audioCallbacks = {
    .init = cbAudioInit, .start = cbAudioStart, .stop = cbAudioStop, .cleanup = cbAudioCleanup,
    .decodeAndPlaySample = cbAudioSubmit, .capabilities = CAPABILITY_SUPPORTS_ARBITRARY_AUDIO_DURATION,
};

void releaseRefs(JNIEnv* env) {
    std::lock_guard<std::mutex> guard(g_refs_mutex);
    if (g_listener != nullptr) env->DeleteGlobalRef(g_listener);
    if (g_renderer != nullptr) env->DeleteGlobalRef(g_renderer);
    if (g_owner != nullptr) env->DeleteGlobalRef(g_owner);
    g_listener = nullptr;
    g_renderer = nullptr;
    g_owner = nullptr;
    g_is_connected = false;
    g_cancel_requested.store(false);
}

bool installRefs(JNIEnv* env, jobject owner, jobject listener, jobject renderer) {
    std::lock_guard<std::mutex> guard(g_refs_mutex);
    if (g_listener != nullptr || g_renderer != nullptr) return false;
    jclass listenerClass = env->GetObjectClass(listener);
    jclass rendererClass = env->GetObjectClass(renderer);
    if (listenerClass == nullptr || rendererClass == nullptr) return false;
    g_stage_starting = env->GetMethodID(listenerClass, "onStageStarting", "(I)V");
    g_stage_complete = env->GetMethodID(listenerClass, "onStageComplete", "(I)V");
    g_stage_failed = env->GetMethodID(listenerClass, "onStageFailed", "(II)V");
    g_connection_started = env->GetMethodID(listenerClass, "onConnectionStarted", "()V");
    g_connection_terminated = env->GetMethodID(listenerClass, "onConnectionTerminated", "(I)V");
    g_status_update = env->GetMethodID(listenerClass, "onStatusUpdate", "(I)V");
    g_video_setup = env->GetMethodID(rendererClass, "setupVideo", "(IIII)Z");
    g_video_start = env->GetMethodID(rendererClass, "startVideo", "()V");
    g_video_stop = env->GetMethodID(rendererClass, "stopVideo", "()V");
    g_video_cleanup = env->GetMethodID(rendererClass, "cleanupVideo", "()V");
    g_video_submit = env->GetMethodID(rendererClass, "submitVideoFrame", "([BIIJZI)I");
    g_audio_init = env->GetMethodID(rendererClass, "initAudio", "(IIIIII[B)Z");
    g_audio_start = env->GetMethodID(rendererClass, "startAudio", "()V");
    g_audio_stop = env->GetMethodID(rendererClass, "stopAudio", "()V");
    g_audio_cleanup = env->GetMethodID(rendererClass, "cleanupAudio", "()V");
    g_audio_submit = env->GetMethodID(rendererClass, "submitAudioSample", "([B)V");
    env->DeleteLocalRef(listenerClass);
    env->DeleteLocalRef(rendererClass);
    if (env->ExceptionCheck() || g_stage_starting == nullptr || g_stage_complete == nullptr || g_stage_failed == nullptr ||
        g_connection_started == nullptr || g_connection_terminated == nullptr || g_status_update == nullptr ||
        g_video_setup == nullptr || g_video_start == nullptr || g_video_stop == nullptr || g_video_cleanup == nullptr ||
        g_video_submit == nullptr || g_audio_init == nullptr || g_audio_start == nullptr || g_audio_stop == nullptr ||
        g_audio_cleanup == nullptr || g_audio_submit == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return false;
    }
    g_listener = env->NewGlobalRef(listener);
    g_renderer = env->NewGlobalRef(renderer);
    g_owner = env->NewGlobalRef(owner);
    if (g_listener == nullptr || g_renderer == nullptr || g_owner == nullptr) {
        if (g_listener != nullptr) env->DeleteGlobalRef(g_listener);
        if (g_renderer != nullptr) env->DeleteGlobalRef(g_renderer);
        if (g_owner != nullptr) env->DeleteGlobalRef(g_owner);
        g_listener = nullptr;
        g_renderer = nullptr;
        g_owner = nullptr;
        return false;
    }
    return true;
}

jstring smokeDescription(JNIEnv* env) {
    SERVER_INFORMATION server{};
    STREAM_CONFIGURATION stream{};
    CONNECTION_LISTENER_CALLBACKS conn{};
    DECODER_RENDERER_CALLBACKS video{};
    AUDIO_RENDERER_CALLBACKS audio{};
    LiInitializeServerInformation(&server);
    LiInitializeStreamConfiguration(&stream);
    LiInitializeConnectionCallbacks(&conn);
    LiInitializeVideoCallbacks(&video);
    LiInitializeAudioCallbacks(&audio);
    server.address = "smoke.invalid";
    server.serverInfoAppVersion = "7.1.431";
    server.serverCodecModeSupport = SCM_H264;
    stream.width = 1280;
    stream.height = 720;
    stream.fps = 60;
    stream.bitrate = 10000;
    stream.packetSize = 1392;
    stream.streamingRemotely = STREAM_CFG_AUTO;
    stream.audioConfiguration = AUDIO_CONFIGURATION_STEREO;
    stream.supportedVideoFormats = VIDEO_FORMAT_H264;
    if (server.serverCodecModeSupport != SCM_H264 || stream.width != 1280 || stream.height != 720 ||
        stream.fps != 60 || stream.audioConfiguration != AUDIO_CONFIGURATION_STEREO || conn.stageStarting != nullptr ||
        video.setup != nullptr || audio.init != nullptr || LiGetStageName(STAGE_RTSP_HANDSHAKE) == nullptr) return nullptr;
    return env->NewStringUTF("dry-run: SERVER_INFORMATION, STREAM_CONFIGURATION and callback tables initialized; no host contacted");
}
} // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) { g_vm = vm; return JNI_VERSION_1_6; }

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeStageName(JNIEnv* env, jobject, jint stage) {
    const char* name = LiGetStageName(stage);
    return name ? env->NewStringUTF(name) : nullptr;
}
extern "C" JNIEXPORT jlong JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeClockMillis(JNIEnv*, jobject) { return static_cast<jlong>(LiGetMillis()); }
extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeLaunchQueryParameters(JNIEnv* env, jobject) {
    const char* query = LiGetLaunchUrlQueryParameters();
    return query ? env->NewStringUTF(query) : nullptr;
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeConnectionSmoke(JNIEnv* env, jobject) { return smokeDescription(env); }
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeCallbackSmoke(JNIEnv* env, jobject owner, jobject listener, jobject renderer) {
    if (!installRefs(env, owner, listener, renderer)) return JNI_FALSE;
    cbStageStarting(STAGE_RTSP_HANDSHAKE);
    cbStageComplete(STAGE_RTSP_HANDSHAKE);
    cbConnectionStarted();
    cbStatusUpdate(1);
    bool ok = cbVideoSetup(VIDEO_FORMAT_H264, 1280, 720, 60, nullptr, 0) == 0;
    cbVideoStart();
    char videoData[] = {0, 0, 1, 0x65};
    LENTRY entry{};
    entry.data = videoData;
    entry.length = sizeof(videoData);
    DECODE_UNIT unit{};
    unit.frameNumber = 7;
    unit.frameType = FRAME_TYPE_IDR;
    unit.presentationTimeUs = 123456;
    unit.fullLength = sizeof(videoData);
    unit.bufferList = &entry;
    ok = cbVideoSubmit(&unit) == DR_OK && ok;
    cbVideoStop();
    cbVideoCleanup();
    unsigned char mapping[] = {0, 1};
    OPUS_MULTISTREAM_CONFIGURATION opus{};
    opus.sampleRate = 48000;
    opus.channelCount = 2;
    opus.streams = 1;
    opus.coupledStreams = 1;
    opus.samplesPerFrame = 240;
    std::memcpy(opus.mapping, mapping, sizeof(mapping));
    ok = cbAudioInit(AUDIO_CONFIGURATION_STEREO, &opus, nullptr, 0) == 0 && ok;
    cbAudioStart();
    char audioData[] = {1, 2, 3};
    cbAudioSubmit(audioData, sizeof(audioData));
    cbAudioStop();
    cbAudioCleanup();
    cbStageFailed(STAGE_VIDEO_STREAM_INIT, -42);
    cbConnectionTerminated(0);
    releaseRefs(env);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeStart(
    JNIEnv* env, jobject owner, jstring address, jstring appVersion, jstring gfeVersion, jstring sessionUrl,
    jint codecSupport, jint width, jint height, jint fps, jint bitrate, jint packetSize, jint audioConfiguration,
    jint supportedFormats, jint refreshRate, jbyteArray inputKey, jbyteArray inputIv,
    jobject listener, jobject renderer) {
    if (address == nullptr || appVersion == nullptr || inputKey == nullptr || inputIv == nullptr || listener == nullptr || renderer == nullptr ||
        env->GetArrayLength(inputKey) != 16 || env->GetArrayLength(inputIv) != 16 || codecSupport == 0 ||
        width < 640 || height < 360 || width > 8192 || height > 8192 || (width & 1) || (height & 1) ||
        fps < 30 || fps > 240 || bitrate < 1000 || packetSize < 16 || supportedFormats == 0) {
        g_cancel_requested.store(false);
        return -1;
    }
    if (!installRefs(env, owner, listener, renderer)) return -2;
    if (g_cancel_requested.exchange(false)) {
        releaseRefs(env);
        return -5;
    }

    const char* host = env->GetStringUTFChars(address, nullptr);
    const char* version = env->GetStringUTFChars(appVersion, nullptr);
    const char* gfe = gfeVersion == nullptr ? nullptr : env->GetStringUTFChars(gfeVersion, nullptr);
    const char* rtsp = sessionUrl == nullptr ? nullptr : env->GetStringUTFChars(sessionUrl, nullptr);
    if (host == nullptr || version == nullptr || (gfeVersion != nullptr && gfe == nullptr) || (sessionUrl != nullptr && rtsp == nullptr)) {
        if (host) env->ReleaseStringUTFChars(address, host);
        if (version) env->ReleaseStringUTFChars(appVersion, version);
        if (gfe) env->ReleaseStringUTFChars(gfeVersion, gfe);
        if (rtsp) env->ReleaseStringUTFChars(sessionUrl, rtsp);
        releaseRefs(env);
        return -3;
    }

    SERVER_INFORMATION server{};
    STREAM_CONFIGURATION stream{};
    LiInitializeServerInformation(&server);
    LiInitializeStreamConfiguration(&stream);
    server.address = host;
    server.serverInfoAppVersion = version;
    server.serverInfoGfeVersion = gfe;
    server.rtspSessionUrl = rtsp;
    server.serverCodecModeSupport = codecSupport;
    stream.width = width;
    stream.height = height;
    stream.fps = fps;
    stream.bitrate = bitrate;
    stream.packetSize = packetSize;
    stream.streamingRemotely = STREAM_CFG_AUTO;
    stream.audioConfiguration = audioConfiguration;
    stream.supportedVideoFormats = supportedFormats;
    stream.clientRefreshRateX100 = refreshRate;
    stream.colorSpace = COLORSPACE_REC_709;
    stream.colorRange = COLOR_RANGE_LIMITED;
    stream.encryptionFlags = streamEncryptionFlags();
    env->GetByteArrayRegion(inputKey, 0, 16, reinterpret_cast<jbyte*>(stream.remoteInputAesKey));
    env->GetByteArrayRegion(inputIv, 0, 16, reinterpret_cast<jbyte*>(stream.remoteInputAesIv));

    videoCallbacks.capabilities = 0;
    int result = env->ExceptionCheck() ? -4 : LiStartConnection(&server, &stream, &connectionCallbacks, &videoCallbacks, &audioCallbacks, nullptr, 0, nullptr, 0);
    if (env->ExceptionCheck()) env->ExceptionClear();
    secureClear(stream.remoteInputAesKey, sizeof(stream.remoteInputAesKey));
    secureClear(stream.remoteInputAesIv, sizeof(stream.remoteInputAesIv));
    if (host) env->ReleaseStringUTFChars(address, host);
    if (version) env->ReleaseStringUTFChars(appVersion, version);
    if (gfe) env->ReleaseStringUTFChars(gfeVersion, gfe);
    if (rtsp) env->ReleaseStringUTFChars(sessionUrl, rtsp);
    g_is_connected = result == 0;
    if (result != 0) releaseRefs(env);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeInterrupt(JNIEnv* env, jobject owner) {
    std::lock_guard<std::mutex> guard(g_refs_mutex);
    if (g_owner == nullptr || env->IsSameObject(g_owner, owner)) {
        g_cancel_requested.store(true);
        LiInterruptConnection();
    }
}
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeStop(JNIEnv* env, jobject owner) {
    {
        std::lock_guard<std::mutex> guard(g_refs_mutex);
        if (g_owner == nullptr || !env->IsSameObject(g_owner, owner)) return;
    }
    if (g_is_connected) LiStopConnection();
    releaseRefs(env);
}
