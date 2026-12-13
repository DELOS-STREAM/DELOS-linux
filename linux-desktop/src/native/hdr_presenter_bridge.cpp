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
std::atomic<uint64_t> g_refused{0};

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
bool submit(const AVFrame* frame, int slot, bool hostMetadata) {
    const DelosHdrApi* api = attached();
    if (api == nullptr) return false;
    // A PC host's metadata while it streams HDR (Moonlight Qt attaches it to every frame the same way)
    SS_HDR_METADATA host{};
    if (hostMetadata && LiGetHdrMetadata(&host)) {
        const DelosHdrMetadata metadata = metadataOf(host);
        return api->submit(frame, &metadata, slot);
    }
    return api->submit(frame, nullptr, slot);
}

void framePublished() {
    if (const DelosHdrApi* api = attached()) api->framePublished();
}

void refuse(const char* reason) {
    const uint64_t count = g_refused.fetch_add(1, std::memory_order_relaxed) + 1;
    if (count <= 3 || count % 300 == 0) {
        std::fprintf(stderr, "[DELOS HDR] a frame of the HDR stream did not reach its window (%s); %llu so far\n", reason,
            static_cast<unsigned long long>(count));
    }
}

const DelosHdrApi* api() { return attached(); }
} // namespace DelosHdr

/** The HDR stream's frames that did not reach its window since it started (DelosHdr::refuse). */
extern "C" JNIEXPORT jlong JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeRefusedFrames(JNIEnv*, jobject) {
    return static_cast<jlong>(g_refused.load(std::memory_order_relaxed));
}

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
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeStart(JNIEnv*, jobject, jint fps, jint scaleMode, jint revealMs) {
    const DelosHdrApi* api = attached();
    g_refused.store(0, std::memory_order_relaxed);
    return api != nullptr && api->start(fps, scaleMode, revealMs) ? JNI_TRUE : JNI_FALSE;
}

/**
 * [values]: zoom, blur sigma, arrival (0/1), the arrival's scale x and y, skew, warp, blur sigma and RGB split, then the Compact
 * capsule's backdrop: its x, y, width, height, corner radii x and y, blur sigma and opacity (DelosHdrEffect's order).
 */
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSetEffect(JNIEnv* env, jobject, jfloatArray values, jlong serial) {
    const DelosHdrApi* api = attached();
    if (api == nullptr || values == nullptr || env->GetArrayLength(values) < 17) return;
    jfloat v[17];
    env->GetFloatArrayRegion(values, 0, 17, v);
    const DelosHdrEffect effect{v[0], v[1], v[2], {v[3], v[4]}, v[5], v[6], v[7], v[8], {v[9], v[10], v[11], v[12]}, {v[13], v[14]},
                               v[15], v[16], static_cast<uint64_t>(serial)};
    api->setEffect(&effect);
}

/** The presenter's device: instance, physical device, device, queue, queue family, API version, the two proc address functions. */
extern "C" JNIEXPORT jlongArray JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeVulkanDevice(JNIEnv* env, jobject) {
    const DelosHdrApi* api = attached();
    DelosHdrVulkan device{};
    if (api == nullptr || !api->vulkanDevice(&device)) return nullptr;
    const jlong values[8] = {static_cast<jlong>(device.instance), static_cast<jlong>(device.physicalDevice), static_cast<jlong>(device.device),
        static_cast<jlong>(device.queue), static_cast<jlong>(device.queueFamily), static_cast<jlong>(device.apiVersion),
        static_cast<jlong>(device.getInstanceProcAddr), static_cast<jlong>(device.getDeviceProcAddr)};
    jlongArray result = env->NewLongArray(8);
    if (result != nullptr) env->SetLongArrayRegion(result, 0, 8, values);
    return result;
}

namespace {
/**
 * The interface's renderer in Kotlin (HdrInterfaceRenderer): called on the presenter's thread, attached to the JVM as a daemon on its
 * first call and detached after the last (null target: the device goes).
 */
struct KotlinRenderer {
    JavaVM* vm = nullptr;
    jobject object = nullptr;
    jmethodID draw = nullptr;
    jmethodID release = nullptr;
};
KotlinRenderer* g_renderer = nullptr;

bool renderInterface(void* user, const DelosHdrOverlayTarget* target) {
    auto* renderer = static_cast<KotlinRenderer*>(user);
    JNIEnv* env = nullptr;
    if (renderer->vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
        JavaVMAttachArgs args{JNI_VERSION_1_6, const_cast<char*>("DELOS HDR presenter"), nullptr};
        if (renderer->vm->AttachCurrentThreadAsDaemon(reinterpret_cast<void**>(&env), &args) != JNI_OK) return false;
    }
    if (target == nullptr) {
        env->CallVoidMethod(renderer->object, renderer->release);
        if (env->ExceptionCheck()) {
            env->ExceptionDescribe();
            env->ExceptionClear();
        }
        renderer->vm->DetachCurrentThread();
        return true;
    }
    const jboolean drew = env->CallBooleanMethod(renderer->object, renderer->draw, static_cast<jlong>(target->image), target->format,
        target->usage, target->layout, target->width, target->height);
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        return false;
    }
    return drew == JNI_TRUE;
}
} // namespace

/** The interface's renderer ([renderer]: HdrInterfaceRenderer, null for none); set before the presenter starts, unset after it stopped. */
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSetInterfaceRenderer(JNIEnv* env, jobject, jobject renderer) {
    const DelosHdrApi* api = attached();
    if (api == nullptr) return;
    api->setInterfaceRenderer(nullptr, nullptr);
    if (g_renderer != nullptr) {
        env->DeleteGlobalRef(g_renderer->object);
        delete g_renderer;
        g_renderer = nullptr;
    }
    if (renderer == nullptr) return;
    jclass type = env->GetObjectClass(renderer);
    auto* next = new KotlinRenderer();
    env->GetJavaVM(&next->vm);
    next->draw = env->GetMethodID(type, "draw", "(JIIIII)Z");
    next->release = env->GetMethodID(type, "release", "()V");
    env->DeleteLocalRef(type);
    if (next->draw == nullptr || next->release == nullptr) {
        env->ExceptionClear();
        delete next;
        return;
    }
    next->object = env->NewGlobalRef(renderer);
    g_renderer = next;
    api->setInterfaceRenderer(renderInterface, next);
}

namespace {
/**
 * The stream's pacing in Kotlin (HdrFramePacer, the shared StreamPacing): called on the presenter's thread, which it attaches to the
 * JVM as a daemon if the interface's renderer has not yet (that renderer detaches it as the device goes).
 */
struct KotlinPacer {
    JavaVM* vm = nullptr;
    jobject object = nullptr;
    jmethodID pace = nullptr;
};
KotlinPacer* g_pacer = nullptr;

int64_t paceStream(void* user, int op) {
    auto* pacer = static_cast<KotlinPacer*>(user);
    JNIEnv* env = nullptr;
    if (pacer->vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
        JavaVMAttachArgs args{JNI_VERSION_1_6, const_cast<char*>("DELOS HDR presenter"), nullptr};
        if (pacer->vm->AttachCurrentThreadAsDaemon(reinterpret_cast<void**>(&env), &args) != JNI_OK) return -1;
    }
    const jlong answer = env->CallLongMethod(pacer->object, pacer->pace, op);
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        return -1;
    }
    return answer;
}
} // namespace

/** The stream's pacing ([pacer]: HdrFramePacer, null for none); set before frames come, unset after the presenter stopped. */
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSetFramePacer(JNIEnv* env, jobject, jobject pacer) {
    const DelosHdrApi* api = attached();
    if (api == nullptr) return;
    api->setPacing(nullptr, nullptr);
    if (g_pacer != nullptr) {
        env->DeleteGlobalRef(g_pacer->object);
        delete g_pacer;
        g_pacer = nullptr;
    }
    if (pacer == nullptr) return;
    jclass type = env->GetObjectClass(pacer);
    auto* next = new KotlinPacer();
    env->GetJavaVM(&next->vm);
    next->pace = env->GetMethodID(type, "pace", "(I)J");
    env->DeleteLocalRef(type);
    if (next->pace == nullptr) {
        env->ExceptionClear();
        delete next;
        return;
    }
    next->object = env->NewGlobalRef(pacer);
    g_pacer = next;
    api->setPacing(paceStream, next);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeHold(JNIEnv*, jobject) {
    if (const DelosHdrApi* api = attached()) api->hold();
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeInterfaceChanged(JNIEnv*, jobject) {
    if (const DelosHdrApi* api = attached()) api->interfaceChanged();
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeOverlayClear(JNIEnv*, jobject) {
    if (const DelosHdrApi* api = attached()) api->overlayClear();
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

/** A copy of the picture from the presenter's [copy] (ambientCopy, letterboxCopy) into [pixels] and its size into [size]. */
static jlong pictureCopy(JNIEnv* env, uint64_t (*DelosHdrApi::*copy)(uint64_t, uint32_t*, int, int*, int*), jlong after,
                         jintArray pixels, jintArray size) {
    const DelosHdrApi* api = attached();
    if (api == nullptr || pixels == nullptr || size == nullptr || env->GetArrayLength(size) < 2) return 0;
    const jsize capacity = env->GetArrayLength(pixels);
    int width = 0;
    int height = 0;
    // Written in place: the copy is small and the presenter only holds its lock while copying it
    void* target = env->GetPrimitiveArrayCritical(pixels, nullptr);
    if (target == nullptr) return 0;
    const uint64_t serial = (api->*copy)(static_cast<uint64_t>(after), static_cast<uint32_t*>(target), capacity, &width, &height);
    env->ReleasePrimitiveArrayCritical(pixels, target, serial == 0 ? JNI_ABORT : 0);
    if (serial == 0) return 0;
    const jint dimensions[2] = {width, height};
    env->SetIntArrayRegion(size, 0, 2, dimensions);
    return static_cast<jlong>(serial);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeAmbientCopy(JNIEnv* env, jobject, jlong after, jintArray pixels,
                                                                           jintArray size) {
    return pictureCopy(env, &DelosHdrApi::ambientCopy, after, pixels, size);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeLetterboxCopy(JNIEnv* env, jobject, jlong after, jintArray pixels,
                                                                             jintArray size) {
    return pictureCopy(env, &DelosHdrApi::letterboxCopy, after, pixels, size);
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
