// SPDX-License-Identifier: GPL-3.0-or-later
// JNI of com.limelight.desktop.nativeapi.TrailerNative: the FFmpeg trailer decoder (trailer_decoder.h) for the shell's TrailerEngine.
#include <jni.h>

#include <string>
#include <vector>

#include "trailer_decoder.h"

namespace {
TrailerDecoder* decoder(jlong handle) { return reinterpret_cast<TrailerDecoder*>(handle); }
AVPacket* packet(jlong handle) { return reinterpret_cast<AVPacket*>(handle); }

void fail(JNIEnv* env, const std::string& message) {
    jclass type = env->FindClass("java/io/IOException");
    if (type) env->ThrowNew(type, message.c_str());
}

jlong received(JNIEnv* env, int64_t pts, int error, const char* what) {
    if (error != 0) fail(env, std::string(what) + ": " + TrailerDecoder::describe(error));
    return static_cast<jlong>(pts);
}
}  // namespace

#define TRAILER(name) Java_com_limelight_desktop_nativeapi_TrailerNative_##name

extern "C" {
JNIEXPORT jlong JNICALL TRAILER(open)(JNIEnv* env, jclass, jobjectArray urls) {
    std::vector<std::string> inputs;
    const jsize count = env->GetArrayLength(urls);
    for (jsize i = 0; i < count; ++i) {
        auto url = static_cast<jstring>(env->GetObjectArrayElement(urls, i));
        const char* chars = env->GetStringUTFChars(url, nullptr);
        inputs.emplace_back(chars);
        env->ReleaseStringUTFChars(url, chars);
        env->DeleteLocalRef(url);
    }
    auto* opened = new TrailerDecoder();
    std::string error;
    if (!opened->open(inputs, error)) {
        delete opened;
        fail(env, error);
        return 0;
    }
    return reinterpret_cast<jlong>(opened);
}

/** width, height, pixel aspect, duration (µs), sound rate, sound channels. */
JNIEXPORT void JNICALL TRAILER(info)(JNIEnv* env, jclass, jlong handle, jdoubleArray out) {
    const TrailerDecoder::Info& info = decoder(handle)->info();
    const jdouble values[6] = {static_cast<jdouble>(info.width), static_cast<jdouble>(info.height), info.pixelAspect,
                               static_cast<jdouble>(info.durationUs), static_cast<jdouble>(info.audioRate),
                               static_cast<jdouble>(info.audioChannels)};
    env->SetDoubleArrayRegion(out, 0, 6, values);
}

/** false at the end; [out]: the packet, 1 for video, its time (µs). */
JNIEXPORT jboolean JNICALL TRAILER(read)(JNIEnv* env, jclass, jlong handle, jlongArray out) {
    AVPacket* read = nullptr;
    bool video = false;
    int64_t pts = 0;
    const int result = decoder(handle)->read(&read, video, pts);
    if (result < 0) {
        fail(env, "read: " + TrailerDecoder::describe(result));
        return JNI_FALSE;
    }
    if (result == 0) return JNI_FALSE;
    const jlong values[3] = {reinterpret_cast<jlong>(read), video ? 1 : 0, static_cast<jlong>(pts)};
    env->SetLongArrayRegion(out, 0, 3, values);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL TRAILER(seek)(JNIEnv* env, jclass, jlong handle, jlong us) {
    if (!decoder(handle)->seek(us)) fail(env, "seek failed");
}

JNIEXPORT void JNICALL TRAILER(abort)(JNIEnv*, jclass, jlong handle) { decoder(handle)->abort(); }

JNIEXPORT void JNICALL TRAILER(sendVideo)(JNIEnv* env, jclass, jlong handle, jlong sent) {
    const int result = decoder(handle)->sendVideo(packet(sent));
    if (result < 0) fail(env, "video decode: " + TrailerDecoder::describe(result));
}

JNIEXPORT jlong JNICALL TRAILER(receiveVideo)(JNIEnv* env, jclass, jlong handle) {
    int error = 0;
    const int64_t pts = decoder(handle)->receiveVideo(error);
    return received(env, pts, error, "video decode");
}

JNIEXPORT jboolean JNICALL TRAILER(copyVideo)(JNIEnv*, jclass, jlong handle, jlong address, jint rowBytes) {
    return decoder(handle)->copyVideo(reinterpret_cast<uint8_t*>(address), rowBytes) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL TRAILER(flushVideo)(JNIEnv*, jclass, jlong handle) { decoder(handle)->flushVideo(); }

JNIEXPORT void JNICALL TRAILER(sendAudio)(JNIEnv* env, jclass, jlong handle, jlong sent) {
    const int result = decoder(handle)->sendAudio(packet(sent));
    if (result < 0) fail(env, "audio decode: " + TrailerDecoder::describe(result));
}

JNIEXPORT jlong JNICALL TRAILER(receiveAudio)(JNIEnv* env, jclass, jlong handle) {
    int error = 0;
    const int64_t pts = decoder(handle)->receiveAudio(error);
    return received(env, pts, error, "audio decode");
}

JNIEXPORT jint JNICALL TRAILER(copyAudio)(JNIEnv* env, jclass, jlong handle, jbyteArray target) {
    const jsize capacity = env->GetArrayLength(target);
    auto* bytes = static_cast<uint8_t*>(env->GetPrimitiveArrayCritical(target, nullptr));
    if (!bytes) return 0;
    const int length = decoder(handle)->copyAudio(bytes, capacity);
    env->ReleasePrimitiveArrayCritical(target, bytes, 0);
    return length;
}

JNIEXPORT void JNICALL TRAILER(flushAudio)(JNIEnv*, jclass, jlong handle) { decoder(handle)->flushAudio(); }

JNIEXPORT void JNICALL TRAILER(free)(JNIEnv*, jclass, jlong freed) { TrailerDecoder::freePacket(packet(freed)); }

JNIEXPORT void JNICALL TRAILER(close)(JNIEnv*, jclass, jlong handle) { delete decoder(handle); }
}
