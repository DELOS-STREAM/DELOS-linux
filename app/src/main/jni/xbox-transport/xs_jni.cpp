// JNI glue of com.limelight.xbox.NativeXboxTransport (src/debug): texts cross as UTF-8 byte arrays, a second as a long array.
#include "xs_transport.h"

#include <jni.h>

#include <memory>
#include <string>

namespace {

JavaVM *vm = nullptr;

// The calling thread's environment; a thread of the library is attached on its first event and detached when it ends
JNIEnv *environment() {
    struct Attachment {
        JNIEnv *env = nullptr;
        bool ours = false;
        ~Attachment() { if (ours) vm->DetachCurrentThread(); }
    };
    thread_local Attachment attachment;
    if (!attachment.env && vm->GetEnv(reinterpret_cast<void **>(&attachment.env), JNI_VERSION_1_6) != JNI_OK) {
        attachment.ours = vm->AttachCurrentThread(&attachment.env, nullptr) == JNI_OK;
        if (!attachment.ours) attachment.env = nullptr;
    }
    return attachment.env;
}

struct Peer {
    jobject owner = nullptr;
    jmethodID onState, onCandidate, onChannelOpen, onChannelText, onSecond;
    xs_transport *transport = nullptr;
};

jbyteArray toBytes(JNIEnv *env, const char *text, size_t size) {
    auto array = env->NewByteArray(jsize(size));
    if (array) env->SetByteArrayRegion(array, 0, jsize(size), reinterpret_cast<const jbyte *>(text));
    return array;
}

std::string toString(JNIEnv *env, jbyteArray array) {
    std::string text(size_t(env->GetArrayLength(array)), '\0');
    env->GetByteArrayRegion(array, 0, jsize(text.size()), reinterpret_cast<jbyte *>(text.data()));
    return text;
}

// Calls into Kotlin with the local references released afterwards: a library thread never returns to Java, which would free them
template <typename Call> void upcall(Call call) {
    auto env = environment();
    if (!env || env->PushLocalFrame(8) != 0) return;
    call(env);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->PopLocalFrame(nullptr);
}

const xs_events kEvents = {
    .state = [](void *user, xs_state state) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) { env->CallVoidMethod(peer->owner, peer->onState, jint(state)); });
    },
    .local_candidate = [](void *user, const char *candidate, const char *mid) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) {
            env->CallVoidMethod(peer->owner, peer->onCandidate, candidate ? toBytes(env, candidate, std::string(candidate).size()) : nullptr,
                                mid ? toBytes(env, mid, std::string(mid).size()) : nullptr);
        });
    },
    .channel_open = [](void *user, const char *label) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) { env->CallVoidMethod(peer->owner, peer->onChannelOpen, env->NewStringUTF(label)); });
    },
    .channel_text = [](void *user, const char *label, const char *text, size_t size) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) { env->CallVoidMethod(peer->owner, peer->onChannelText, env->NewStringUTF(label), toBytes(env, text, size)); });
    },
    .second = [](void *user, const xs_second *s) {
        auto peer = static_cast<Peer *>(user);
        // The order is NativeXboxTransport.onSecond's
        const jlong values[] = {
            s->second, s->duration_ms, s->frames, s->video_bytes, s->packets_lost, s->audio_packets,
            jlong(s->audio_packets_total), jlong(s->unknown_packets_total), s->keyframe_requests_total, s->nacks_total,
            jlong(s->video.packets), jlong(s->video.bytes), jlong(s->video.frames), jlong(s->video.frames_damaged),
            jlong(s->video.packets_lost), jlong(s->video.packets_recovered), jlong(s->video.keyframes),
            s->video.first_sps.width, s->video.first_sps.height, s->video.sps.width, s->video.sps.height,
            s->video.sps.profile_idc, s->video.sps.level_idc, s->video.sps_changes,
        };
        upcall([&](JNIEnv *env) {
            const jsize count = sizeof(values) / sizeof(values[0]);
            auto array = env->NewLongArray(count);
            if (!array) return;
            env->SetLongArrayRegion(array, 0, count, values);
            env->CallVoidMethod(peer->owner, peer->onSecond, array);
        });
    },
};

Peer *from(jlong handle) { return reinterpret_cast<Peer *>(handle); }

void release(JNIEnv *env, Peer *peer) {
    env->DeleteGlobalRef(peer->owner);
    delete peer;
}

} // namespace

extern "C" {

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *javaVm, void *) {
    vm = javaVm;
    return JNI_VERSION_1_6;
}

JNIEXPORT jlong JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeCreate(JNIEnv *env, jobject self, jbyteArray audio, jbyteArray video,
                                                                                jint bitsPerSecond) {
    auto type = env->GetObjectClass(self);
    auto peer = std::make_unique<Peer>();
    peer->onState = env->GetMethodID(type, "onState", "(I)V");
    peer->onCandidate = env->GetMethodID(type, "onCandidate", "([B[B)V");
    peer->onChannelOpen = env->GetMethodID(type, "onChannelOpen", "(Ljava/lang/String;)V");
    peer->onChannelText = env->GetMethodID(type, "onChannelText", "(Ljava/lang/String;[B)V");
    peer->onSecond = env->GetMethodID(type, "onSecond", "([J)V");
    if (env->ExceptionCheck()) return 0;
    peer->owner = env->NewGlobalRef(self);
    const std::string audioSection = toString(env, audio), videoSection = toString(env, video);
    const xs_config config = {audioSection.c_str(), videoSection.c_str(), uint32_t(bitsPerSecond), nullptr};
    peer->transport = xs_create(&config, &kEvents, peer.get());
    if (!peer->transport) {
        release(env, peer.release());
        return 0;
    }
    return reinterpret_cast<jlong>(peer.release());
}

JNIEXPORT jbyteArray JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeOffer(JNIEnv *env, jobject, jlong handle) {
    std::string offer(16384, '\0');
    const int size = xs_offer(from(handle)->transport, offer.data(), offer.size());
    return size < 0 ? nullptr : toBytes(env, offer.data(), size_t(size));
}

JNIEXPORT jboolean JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeSetAnswer(JNIEnv *env, jobject, jlong handle, jbyteArray sdp) {
    return xs_set_answer(from(handle)->transport, toString(env, sdp).c_str());
}

JNIEXPORT jboolean JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeAddCandidate(JNIEnv *env, jobject, jlong handle, jbyteArray candidate,
                                                                                         jbyteArray mid) {
    return xs_add_remote_candidate(from(handle)->transport, toString(env, candidate).c_str(), toString(env, mid).c_str());
}

JNIEXPORT jboolean JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeSend(JNIEnv *env, jobject, jlong handle, jbyteArray label, jbyteArray data,
                                                                                 jboolean text) {
    const std::string bytes = toString(env, data);
    return xs_send(from(handle)->transport, toString(env, label).c_str(), bytes.data(), bytes.size(), text);
}

JNIEXPORT jobjectArray JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeSelectedPath(JNIEnv *env, jobject, jlong handle) {
    char local[512], remote[512];
    if (!xs_selected_path(from(handle)->transport, local, sizeof(local), remote, sizeof(remote))) return nullptr;
    auto pair = env->NewObjectArray(2, env->FindClass("java/lang/String"), nullptr);
    if (!pair) return nullptr;
    env->SetObjectArrayElement(pair, 0, env->NewStringUTF(local));
    env->SetObjectArrayElement(pair, 1, env->NewStringUTF(remote));
    return pair;
}

JNIEXPORT void JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeDestroy(JNIEnv *env, jobject, jlong handle) {
    auto peer = from(handle);
    xs_destroy(peer->transport);
    release(env, peer);
}

} // extern "C"
