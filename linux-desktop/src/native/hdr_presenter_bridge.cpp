// SPDX-License-Identifier: GPL-3.0-or-later
// The stream bridge's side of the HDR presenter (hdr_presenter_api.h): it opens libdelos-hdr.so at run time, so a computer without
// libplacebo or a Vulkan loader keeps every other part of the stream, and hands it the stream's frames with the host's HDR metadata.
#include "hdr_presenter_bridge.h"

#include "ffmpeg_video_decoder.h"
#include "Limelight.h"

#include <jni.h>
#include <dlfcn.h>

#include <atomic>
#include <cstdio>
#include <mutex>
#include <string>
#include <vector>

namespace {
std::atomic<const DelosHdrApi*> g_api{nullptr};
std::mutex g_attach_mutex;

DelosHdrMetadata metadataOf(const SS_HDR_METADATA& host) {
    DelosHdrMetadata metadata{};
    for (int i = 0; i < 3; ++i) {
        metadata.primaries[i][0] = host.displayPrimaries[i].x;
        metadata.primaries[i][1] = host.displayPrimaries[i].y;
    }
    metadata.whitePoint[0] = host.whitePoint.x;
    metadata.whitePoint[1] = host.whitePoint.y;
    metadata.maxDisplayLuminance = host.maxDisplayLuminance;
    metadata.minDisplayLuminance = host.minDisplayLuminance;
    metadata.maxContentLightLevel = host.maxContentLightLevel;
    metadata.maxFrameAverageLightLevel = host.maxFrameAverageLightLevel;
    return metadata;
}

const DelosHdrApi* attached() { return g_api.load(std::memory_order_acquire); }
} // namespace

namespace DelosHdr {
bool submit(const AVFrame* frame) {
    const DelosHdrApi* api = attached();
    if (api == nullptr) return false;
    // The host's metadata while it streams HDR (Moonlight Qt attaches it to every frame the same way)
    SS_HDR_METADATA host{};
    if (LiGetHdrMetadata(&host)) {
        const DelosHdrMetadata metadata = metadataOf(host);
        return api->submit(frame, &metadata);
    }
    return api->submit(frame, nullptr);
}
} // namespace DelosHdr

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeAttach(JNIEnv* env, jobject, jstring path) {
    std::lock_guard<std::mutex> guard(g_attach_mutex);
    if (attached() != nullptr) return JNI_TRUE;
    if (path == nullptr) return JNI_FALSE;
    const char* file = env->GetStringUTFChars(path, nullptr);
    if (file == nullptr) return JNI_FALSE;
    void* library = dlopen(file, RTLD_NOW | RTLD_LOCAL);
    env->ReleaseStringUTFChars(path, file);
    if (library == nullptr) {
        const char* error = dlerror();
        std::fprintf(stderr, "[DELOS HDR] presenter library unavailable: %s\n", error != nullptr ? error : "unknown");
        return JNI_FALSE;
    }
    const auto entry = reinterpret_cast<DelosHdrApiEntry>(dlsym(library, "delos_hdr_api"));
    const DelosHdrApi* api = entry != nullptr ? entry() : nullptr;
    if (api == nullptr || api->version != DELOS_HDR_API_VERSION) {
        std::fprintf(stderr, "[DELOS HDR] presenter library has no matching entry (version %u)\n", api != nullptr ? api->version : 0);
        dlclose(library);
        return JNI_FALSE;
    }
    // The library stays loaded for the process: the presenter's thread may still run its last frame when a stream ends
    g_api.store(api, std::memory_order_release);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeProbe(JNIEnv* env, jobject) {
    const DelosHdrApi* api = attached();
    if (api == nullptr) return nullptr;
    char report[768]{};
    const int result = api->probe(report, sizeof(report));
    const std::string line = std::to_string(result) + "|" + report;
    return env->NewStringUTF(line.c_str());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeDecodesMain10(JNIEnv*, jobject, jint format) {
    return FfmpegVideoDecoder::canDecodeMain10InHardware(format) ? JNI_TRUE : JNI_FALSE;
}

// Owner thread (SdlThread): the window's SDL calls
extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeOpenWindow(JNIEnv* env, jobject, jint width, jint height, jintArray display) {
    const DelosHdrApi* api = attached();
    if (api == nullptr) return nullptr;
    int32_t bounds[4]{};
    if (display != nullptr && env->GetArrayLength(display) == 4) env->GetIntArrayRegion(display, 0, 4, reinterpret_cast<jint*>(bounds));
    char report[256]{};
    const bool opened = api->openWindow(width, height, display != nullptr ? bounds : nullptr, report, sizeof(report));
    const std::string line = std::string(opened ? "1|" : "0|") + report;
    return env->NewStringUTF(line.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeCloseWindow(JNIEnv*, jobject) {
    if (const DelosHdrApi* api = attached()) api->closeWindow();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeStart(JNIEnv*, jobject, jint fps, jint scaleMode) {
    const DelosHdrApi* api = attached();
    return api != nullptr && api->start(fps, scaleMode) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSetOverlay(JNIEnv*, jobject, jlong pixels, jint width, jint height, jint rowBytes,
                                                                          jboolean rgba) {
    const DelosHdrApi* api = attached();
    return api != nullptr && api->setOverlay(reinterpret_cast<const void*>(pixels), width, height, rowBytes, rgba == JNI_TRUE) ? JNI_TRUE
                                                                                                                           : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSetEffect(JNIEnv*, jobject, jfloat zoom, jfloat blurSigma) {
    const DelosHdrEffect effect{zoom, blurSigma};
    if (const DelosHdrApi* api = attached()) api->setEffect(&effect);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSetPreview(JNIEnv*, jobject, jint maxWidth, jint maxHeight) {
    if (const DelosHdrApi* api = attached()) api->setPreview(maxWidth, maxHeight);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeWaitPreview(JNIEnv* env, jobject, jlong after, jlong pixels, jint rowBytes,
                                                                           jint capacityWidth, jint capacityHeight, jintArray size,
                                                                           jint timeoutMs) {
    const DelosHdrApi* api = attached();
    if (api == nullptr || size == nullptr || env->GetArrayLength(size) < 2) return 0;
    int width = 0;
    int height = 0;
    const uint64_t id = api->waitPreview(static_cast<uint64_t>(after), reinterpret_cast<void*>(pixels), rowBytes, capacityWidth,
        capacityHeight, &width, &height, timeoutMs);
    if (id == 0) return 0;
    const jint dimensions[2] = {width, height};
    env->SetIntArrayRegion(size, 0, 2, dimensions);
    return static_cast<jlong>(id);
}

static_assert(sizeof(DelosHdrAmbient) == DELOS_HDR_AMBIENT_FLOATS * sizeof(float), "DelosHdrAmbient is DELOS_HDR_AMBIENT_FLOATS floats");

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSetAmbient(JNIEnv* env, jobject, jfloatArray values) {
    const DelosHdrApi* api = attached();
    if (api == nullptr) return;
    if (values == nullptr || env->GetArrayLength(values) != DELOS_HDR_AMBIENT_FLOATS) {
        api->setAmbient(nullptr);
        return;
    }
    DelosHdrAmbient ambient{};
    env->GetFloatArrayRegion(values, 0, DELOS_HDR_AMBIENT_FLOATS, reinterpret_cast<jfloat*>(&ambient));
    api->setAmbient(&ambient);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeAmbientCopy(JNIEnv* env, jobject, jlong after, jintArray pixels,
                                                                           jintArray size) {
    const DelosHdrApi* api = attached();
    if (api == nullptr || pixels == nullptr || size == nullptr || env->GetArrayLength(size) < 2) return 0;
    const jsize capacity = env->GetArrayLength(pixels);
    int width = 0;
    int height = 0;
    // Written in place: the copy is small and the presenter only holds its lock while copying it
    void* target = env->GetPrimitiveArrayCritical(pixels, nullptr);
    if (target == nullptr) return 0;
    const uint64_t serial = api->ambientCopy(static_cast<uint64_t>(after), static_cast<uint32_t*>(target), capacity, &width, &height);
    env->ReleasePrimitiveArrayCritical(pixels, target, serial == 0 ? JNI_ABORT : 0);
    if (serial == 0) return 0;
    const jint dimensions[2] = {width, height};
    env->SetIntArrayRegion(size, 0, 2, dimensions);
    return static_cast<jlong>(serial);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeDrainSamples(JNIEnv* env, jobject, jlongArray samples) {
    const DelosHdrApi* api = attached();
    if (api == nullptr || samples == nullptr) return 0;
    const jsize capacity = env->GetArrayLength(samples);
    std::vector<int64_t> buffer(static_cast<size_t>(capacity));
    const int count = api->drainSamples(buffer.data(), capacity);
    if (count > 0) env->SetLongArrayRegion(samples, 0, count * DELOS_HDR_SAMPLE_FIELDS, reinterpret_cast<const jlong*>(buffer.data()));
    return count;
}

extern "C" JNIEXPORT jshortArray JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeCapture(JNIEnv* env, jobject, jintArray size) {
    const DelosHdrApi* api = attached();
    if (api == nullptr || size == nullptr || env->GetArrayLength(size) < 2) return nullptr;
    uint16_t* pixels = nullptr;
    int width = 0;
    int height = 0;
    if (!api->capture(&pixels, &width, &height)) return nullptr;
    const jsize count = static_cast<jsize>(static_cast<size_t>(width) * height * 4);
    jshortArray result = env->NewShortArray(count);
    if (result != nullptr) env->SetShortArrayRegion(result, 0, count, reinterpret_cast<const jshort*>(pixels));
    api->freeCapture(pixels);
    const jint dimensions[2] = {width, height};
    env->SetIntArrayRegion(size, 0, 2, dimensions);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSetVisible(JNIEnv*, jobject, jboolean visible) {
    if (const DelosHdrApi* api = attached()) api->setVisible(visible == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSetPointer(JNIEnv*, jobject, jboolean relative, jboolean cursorVisible) {
    if (const DelosHdrApi* api = attached()) api->setPointer(relative == JNI_TRUE, cursorVisible == JNI_TRUE);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeWaitInput(JNIEnv* env, jobject, jintArray events, jint timeoutMs) {
    const DelosHdrApi* api = attached();
    if (api == nullptr || events == nullptr) return -1;
    const jsize capacity = env->GetArrayLength(events);
    std::vector<int32_t> buffer(static_cast<size_t>(capacity));
    const int count = api->waitInput(buffer.data(), capacity, timeoutMs);
    if (count > 0) env->SetIntArrayRegion(events, 0, count * DELOS_HDR_INPUT_FIELDS, reinterpret_cast<const jint*>(buffer.data()));
    return count;
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeStats(JNIEnv* env, jobject) {
    uint64_t values[DELOS_HDR_STAT_COUNT]{};
    if (const DelosHdrApi* api = attached()) api->stats(values, DELOS_HDR_STAT_COUNT);
    jlong copy[DELOS_HDR_STAT_COUNT];
    for (int i = 0; i < DELOS_HDR_STAT_COUNT; ++i) copy[i] = static_cast<jlong>(values[i]);
    jlongArray result = env->NewLongArray(DELOS_HDR_STAT_COUNT);
    if (result != nullptr) env->SetLongArrayRegion(result, 0, DELOS_HDR_STAT_COUNT, copy);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeStop(JNIEnv*, jobject) {
    if (const DelosHdrApi* api = attached()) api->stop();
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativePumpEvents(JNIEnv*, jobject) {
    if (const DelosHdrApi* api = attached()) api->pumpEvents();
}
