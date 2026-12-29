// JNI glue of com.limelight.xbox.NativeXboxTransport (src/debug): texts cross as UTF-8 byte arrays, a second as a long array, a picture in
// one Java array that is kept and grows.
#include "xs_transport.h"

#include <jni.h>

#include <memory>
#include <string>

namespace {

JavaVM *vm = nullptr;

// What AttachCurrentThread takes: Android's jni.h declares it otherwise than the JDK's
#ifdef __ANDROID__
using AttachedEnvironment = JNIEnv **;
#else
using AttachedEnvironment = void **;
#endif

// The calling thread's environment; a thread of the library is attached on its first event and detached when it ends
JNIEnv *environment() {
    struct Attachment {
        JNIEnv *env = nullptr;
        bool ours = false;
        ~Attachment() { if (ours) vm->DetachCurrentThread(); }
    };
    thread_local Attachment attachment;
    if (!attachment.env && vm->GetEnv(reinterpret_cast<void **>(&attachment.env), JNI_VERSION_1_6) != JNI_OK) {
        attachment.ours = vm->AttachCurrentThread(reinterpret_cast<AttachedEnvironment>(&attachment.env), nullptr) == JNI_OK;
        if (!attachment.ours) attachment.env = nullptr;
    }
    return attachment.env;
}

struct Peer {
    jobject owner = nullptr;
    jmethodID onState, onCandidate, onChannelOpen, onChannelText, onSecond, onRumble, onInputRevived, onPicture, onAudio;
    jbyteArray picture = nullptr; // of the video thread
    jsize pictureCapacity = 0;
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

// Calls into Kotlin with the local references released afterwards: a library thread never returns to Java, which would free them. False
// when the call threw: what it returned means nothing then
template <typename Call> bool upcall(Call call) {
    auto env = environment();
    if (!env) return false;
    if (env->PushLocalFrame(8) != 0) {
        env->ExceptionClear(); // no memory for it
        return false;
    }
    call(env);
    const bool threw = env->ExceptionCheck();
    if (threw) env->ExceptionClear();
    env->PopLocalFrame(nullptr);
    return !threw;
}

const xs_events kEvents = {
    .state = [](void *user, xs_state state) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) { env->CallVoidMethod(peer->owner, peer->onState, jint(state)); });
    },
    .local_candidate = [](void *user, const char *candidate, const char *mid) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) {
            auto text = candidate ? toBytes(env, candidate, std::string(candidate).size()) : nullptr;
            if (candidate && !text) return; // out of memory: with an exception pending nothing more may be called
            auto section = mid ? toBytes(env, mid, std::string(mid).size()) : nullptr;
            if (!mid || section) env->CallVoidMethod(peer->owner, peer->onCandidate, text, section);
        });
    },
    .channel_open = [](void *user, const char *label) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) { if (auto name = env->NewStringUTF(label)) env->CallVoidMethod(peer->owner, peer->onChannelOpen, name); });
    },
    .channel_text = [](void *user, const char *label, const char *text, size_t size) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) {
            auto name = env->NewStringUTF(label);
            auto bytes = name ? toBytes(env, text, size) : nullptr;
            if (bytes) env->CallVoidMethod(peer->owner, peer->onChannelText, name, bytes);
        });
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
            s->input.metadata, s->input.reports, s->input.heartbeats, s->input.failures, s->input.restarts, s->input.times, s->rumbles_total,
            s->rtt_ms, s->bits_asked, s->waits_total, jlong(s->pictures_total),
            s->rtt_source, s->behind_total, s->refused_total, s->queue_most, s->submit_most_ms, s->gap_most_ms,
            jlong(s->video.packets_late), jlong(s->video.packets_twice), jlong(s->video.packets_slow),
        };
        upcall([&](JNIEnv *env) {
            const jsize count = sizeof(values) / sizeof(values[0]);
            auto array = env->NewLongArray(count);
            if (!array) return;
            env->SetLongArrayRegion(array, 0, count, values);
            env->CallVoidMethod(peer->owner, peer->onSecond, array);
        });
    },
    .rumble = [](void *user, const xs_input_feedback *r) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) {
            env->CallVoidMethod(peer->owner, peer->onRumble, jint(r->pad), jint(r->left), jint(r->right), jint(r->left_trigger), jint(r->right_trigger),
                                jint(r->duration_ms), jint(r->delay_ms), jint(r->repeat));
        });
    },
    .input_revived = [](void *user) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) { env->CallVoidMethod(peer->owner, peer->onInputRevived); });
    },
};

const xs_media kMedia = {
    .picture = [](void *user, const xs_picture *p) {
        auto peer = static_cast<Peer *>(user);
        bool taken = false;
        const bool returned = upcall([&](JNIEnv *env) {
            if (peer->pictureCapacity < jsize(p->size)) {
                const jsize capacity = jsize(p->size + p->size / 2);
                auto grown = env->NewByteArray(capacity);
                if (!grown) return;
                if (peer->picture) env->DeleteGlobalRef(peer->picture);
                peer->picture = static_cast<jbyteArray>(env->NewGlobalRef(grown));
                peer->pictureCapacity = peer->picture ? capacity : 0;
                if (!peer->picture) return;
            }
            env->SetByteArrayRegion(peer->picture, 0, jsize(p->size), reinterpret_cast<const jbyte *>(p->data));
            auto sps = p->sps ? toBytes(env, reinterpret_cast<const char *>(p->sps), p->sps_size) : nullptr;
            if (p->sps && !sps) return;
            auto pps = p->pps ? toBytes(env, reinterpret_cast<const char *>(p->pps), p->pps_size) : nullptr;
            if (p->pps && !pps) return;
            taken = env->CallBooleanMethod(peer->owner, peer->onPicture, peer->picture, jint(p->size), sps, pps,
                                           jint(p->format.width), jint(p->format.height), jint(p->number), jlong(p->first_us), jlong(p->complete_us));
        });
        return returned && taken;
    },
    .audio = [](void *user, const uint8_t *packet, size_t size, uint16_t sequence) {
        auto peer = static_cast<Peer *>(user);
        upcall([&](JNIEnv *env) {
            if (auto bytes = toBytes(env, reinterpret_cast<const char *>(packet), size)) env->CallVoidMethod(peer->owner, peer->onAudio, bytes, jint(sequence));
        });
    },
};

Peer *from(jlong handle) { return reinterpret_cast<Peer *>(handle); }

void release(JNIEnv *env, Peer *peer) {
    env->DeleteGlobalRef(peer->owner);
    if (peer->picture) env->DeleteGlobalRef(peer->picture);
    delete peer;
}

} // namespace

extern "C" {

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *javaVm, void *) {
    vm = javaVm;
    return JNI_VERSION_1_6;
}

JNIEXPORT jlong JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeCreate(JNIEnv *env, jobject self, jbyteArray audio, jbyteArray video,
                                                                                jint bitsPerSecond, jboolean automatic, jboolean visibleOnly,
                                                                                jboolean keyframeAtGap, jint videoQueue, jboolean media) {
    auto type = env->GetObjectClass(self);
    auto peer = std::make_unique<Peer>();
    peer->onState = env->GetMethodID(type, "onState", "(I)V");
    peer->onCandidate = env->GetMethodID(type, "onCandidate", "([B[B)V");
    peer->onChannelOpen = env->GetMethodID(type, "onChannelOpen", "(Ljava/lang/String;)V");
    peer->onChannelText = env->GetMethodID(type, "onChannelText", "(Ljava/lang/String;[B)V");
    peer->onSecond = env->GetMethodID(type, "onSecond", "([J)V");
    peer->onRumble = env->GetMethodID(type, "onRumble", "(IIIIIIII)V");
    peer->onInputRevived = env->GetMethodID(type, "onInputRevived", "()V");
    peer->onPicture = env->GetMethodID(type, "onPicture", "([BI[B[BIIIJJ)Z");
    peer->onAudio = env->GetMethodID(type, "onAudio", "([BI)V");
    if (env->ExceptionCheck()) return 0;
    peer->owner = env->NewGlobalRef(self);
    const std::string audioSection = toString(env, audio), videoSection = toString(env, video);
    const xs_config config = {audioSection.c_str(), videoSection.c_str(), uint32_t(bitsPerSecond), nullptr, media ? &kMedia : nullptr,
                              bool(automatic), bool(visibleOnly), bool(keyframeAtGap), uint32_t(videoQueue)};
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

JNIEXPORT jboolean JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeSend(JNIEnv *env, jobject, jlong handle, jbyteArray label, jbyteArray text) {
    const std::string bytes = toString(env, text);
    return xs_send(from(handle)->transport, toString(env, label).c_str(), bytes.data(), bytes.size(), true);
}

JNIEXPORT jboolean JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeStartInput(JNIEnv *, jobject, jlong handle) {
    return xs_start_input(from(handle)->transport);
}

JNIEXPORT void JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeControllerPresent(JNIEnv *, jobject, jlong handle, jint index,
                                                                                          jboolean present) {
    xs_set_controller_present(from(handle)->transport, index, present);
}

JNIEXPORT void JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeController(JNIEnv *, jobject, jlong handle, jint index, jint buttons,
                                                                                   jint leftTrigger, jint rightTrigger, jint leftX, jint leftY,
                                                                                   jint rightX, jint rightY) {
    const xs_pad pad = {uint16_t(buttons), uint16_t(leftTrigger), uint16_t(rightTrigger), int16_t(leftX), int16_t(leftY), int16_t(rightX), int16_t(rightY)};
    xs_set_controller(from(handle)->transport, index, &pad);
}

JNIEXPORT void JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeDecodeTime(JNIEnv *, jobject, jlong handle, jint ms) {
    xs_set_decode_time(from(handle)->transport, uint32_t(ms));
}

JNIEXPORT jboolean JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeStartMicrophone(JNIEnv *env, jobject, jlong handle, jbyteArray answer, jint ssrc) {
    return xs_start_microphone(from(handle)->transport, toString(env, answer).c_str(), uint32_t(ssrc));
}

JNIEXPORT jboolean JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeMicrophone(JNIEnv *env, jobject, jlong handle, jbyteArray packet, jint samples) {
    uint8_t bytes[512];
    const jsize size = env->GetArrayLength(packet);
    if (size > jsize(sizeof(bytes))) return false;
    env->GetByteArrayRegion(packet, 0, size, reinterpret_cast<jbyte *>(bytes));
    return xs_send_microphone(from(handle)->transport, bytes, size_t(size), uint32_t(samples));
}

JNIEXPORT void JNICALL Java_com_limelight_xbox_NativeXboxTransport_nativeKeepAwake(JNIEnv *, jobject, jlong handle) {
    xs_keep_awake(from(handle)->transport);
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
