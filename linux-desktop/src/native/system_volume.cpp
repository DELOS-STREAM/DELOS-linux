// SPDX-License-Identifier: GPL-3.0-or-later
// JNI of com.limelight.desktop.nativeapi.SystemVolume: the system's output volume for the volume dial (DELOS-STREAM/DELOS-linux#8).
// One libpulse connection (PulseAudio, or PipeWire's pulse server) on a threaded main loop of its own follows the default sink: its
// volume, mute and output at the start and at every change, which the Java side waits for (waitReading). setVolume changes them.
// A sound server that goes away (a restart) is connected to again every two seconds.
#include <jni.h>
#include <pulse/pulseaudio.h>

#include <algorithm>
#include <cctype>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>

namespace {
// The reading: ready (a default sink is known), volume in percent of full, muted, bus, active port's type, port named headphones,
// the sink's channel count (what Auto surround asks the PC for, SurroundAuto.kt)
constexpr int kFields = 7;
constexpr int kBusOther = 0;
constexpr int kBusBluetooth = 1;
constexpr int kBusUsb = 2;
constexpr pa_usec_t kReconnectUsec = 2 * PA_USEC_PER_SEC;

struct Monitor {
    pa_threaded_mainloop* loop = nullptr;
    // The main loop's (and setVolume's, under its lock)
    pa_context* context = nullptr;
    pa_time_event* retry = nullptr;
    std::string sink;
    pa_cvolume volume{};
    bool haveVolume = false;
    bool closing = false;
    // What the Java side waits for
    std::mutex mutex;
    std::condition_variable changed;
    int reading[kFields]{};
    int64_t sequence = 0;
    bool closed = false;
};

Monitor* monitor(jlong handle) { return reinterpret_cast<Monitor*>(handle); }

bool mentions(const char* text, const char* word) {
    if (text == nullptr) return false;
    std::string lower(text);
    std::transform(lower.begin(), lower.end(), lower.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return lower.find(word) != std::string::npos;
}

bool saysHeadphones(const char* text) { return mentions(text, "headphone") || mentions(text, "headset"); }

void publish(Monitor* m, const int (&values)[kFields]) {
    std::lock_guard<std::mutex> lock(m->mutex);
    if (m->sequence > 0 && std::equal(values, values + kFields, m->reading)) return;
    std::copy(values, values + kFields, m->reading);
    ++m->sequence;
    m->changed.notify_all();
}

void onSink(pa_context*, const pa_sink_info* info, int eol, void* data) {
    auto* m = static_cast<Monitor*>(data);
    if (eol != 0 || info == nullptr) return;
    m->volume = info->volume;
    m->haveVolume = true;
    const char* bus = pa_proplist_gets(info->proplist, PA_PROP_DEVICE_BUS);
    const pa_sink_port_info* port = info->active_port;
    const bool named = (port != nullptr && (saysHeadphones(port->name) || saysHeadphones(port->description))) ||
        saysHeadphones(pa_proplist_gets(info->proplist, PA_PROP_DEVICE_FORM_FACTOR));
    const int values[kFields] = {
        1,
        static_cast<int>(std::lround(pa_cvolume_max(&info->volume) * 100.0 / PA_VOLUME_NORM)),
        info->mute ? 1 : 0,
        bus != nullptr && std::strcmp(bus, "bluetooth") == 0 ? kBusBluetooth : bus != nullptr && std::strcmp(bus, "usb") == 0 ? kBusUsb : kBusOther,
#if PA_CHECK_VERSION(14, 0, 0)
        port != nullptr ? static_cast<int>(port->type) : 0,
#else
        0,
#endif
        named ? 1 : 0,
        static_cast<int>(info->channel_map.channels),
    };
    publish(m, values);
}

void onServer(pa_context* context, const pa_server_info* info, void* data) {
    auto* m = static_cast<Monitor*>(data);
    if (info == nullptr || info->default_sink_name == nullptr) return;
    if (m->sink != info->default_sink_name) {
        m->sink = info->default_sink_name;
        m->haveVolume = false;
    }
    if (pa_operation* op = pa_context_get_sink_info_by_name(context, m->sink.c_str(), onSink, m)) pa_operation_unref(op);
}

// The default sink can change with any sink or server event (a headset plugged in, the user's choice): read it again
void refresh(Monitor* m) {
    if (pa_operation* op = pa_context_get_server_info(m->context, onServer, m)) pa_operation_unref(op);
}

void onEvent(pa_context*, pa_subscription_event_type_t, uint32_t, void* data) { refresh(static_cast<Monitor*>(data)); }

void connect(Monitor* m);

void onRetry(pa_mainloop_api* api, pa_time_event* event, const struct timeval*, void* data) {
    auto* m = static_cast<Monitor*>(data);
    api->time_free(event);
    m->retry = nullptr;
    if (m->context != nullptr) {
        pa_context_set_state_callback(m->context, nullptr, nullptr);
        pa_context_unref(m->context);
        m->context = nullptr;
    }
    if (!m->closing) connect(m);
}

void retryLater(Monitor* m) {
    if (m->retry != nullptr || m->closing) return;
    pa_mainloop_api* api = pa_threaded_mainloop_get_api(m->loop);
    struct timeval when{};
    pa_gettimeofday(&when);
    pa_timeval_add(&when, kReconnectUsec);
    m->retry = api->time_new(api, &when, onRetry, m);
}

void onState(pa_context* context, void* data) {
    auto* m = static_cast<Monitor*>(data);
    switch (pa_context_get_state(context)) {
    case PA_CONTEXT_READY:
        pa_context_set_subscribe_callback(context, onEvent, m);
        if (pa_operation* op = pa_context_subscribe(context,
                static_cast<pa_subscription_mask_t>(PA_SUBSCRIPTION_MASK_SINK | PA_SUBSCRIPTION_MASK_SERVER), nullptr, nullptr)) {
            pa_operation_unref(op);
        }
        refresh(m);
        break;
    case PA_CONTEXT_FAILED:
    case PA_CONTEXT_TERMINATED: {
        if (m->closing) break;
        // No sound server (yet, or any more): the keys stay the desktop's until it is back
        m->sink.clear();
        m->haveVolume = false;
        const int none[kFields] = {};
        publish(m, none);
        retryLater(m);
        break;
    }
    default:
        break;
    }
}

void connect(Monitor* m) {
    pa_proplist* properties = pa_proplist_new();
    pa_proplist_sets(properties, PA_PROP_APPLICATION_NAME, "DELOS");
    pa_proplist_sets(properties, PA_PROP_APPLICATION_ID, "io.github.meitoncz.delos");
    m->context = pa_context_new_with_proplist(pa_threaded_mainloop_get_api(m->loop), "DELOS volume", properties);
    pa_proplist_free(properties);
    if (m->context == nullptr) {
        retryLater(m);
        return;
    }
    pa_context_set_state_callback(m->context, onState, m);
    // Never start a PulseAudio of its own: PipeWire or the desktop's sound server is the one to follow
    if (pa_context_connect(m->context, nullptr, PA_CONTEXT_NOAUTOSPAWN, nullptr) < 0) retryLater(m);
}
}  // namespace

#define VOLUME(name) Java_com_limelight_desktop_nativeapi_SystemVolume_##name

extern "C" {
JNIEXPORT jlong JNICALL VOLUME(open)(JNIEnv*, jclass) {
    auto* m = new Monitor();
    m->loop = pa_threaded_mainloop_new();
    if (m->loop == nullptr) {
        delete m;
        return 0;
    }
    pa_threaded_mainloop_lock(m->loop);
    connect(m);
    pa_threaded_mainloop_unlock(m->loop);
    if (pa_threaded_mainloop_start(m->loop) < 0) {
        if (m->context != nullptr) pa_context_unref(m->context);
        pa_threaded_mainloop_free(m->loop);
        delete m;
        return 0;
    }
    return reinterpret_cast<jlong>(m);
}

// Waits up to timeoutMs for a reading newer than after: returns its sequence (out holds it), after when none came, -1 once closed
JNIEXPORT jlong JNICALL VOLUME(waitReading)(JNIEnv* env, jclass, jlong handle, jlong after, jint timeoutMs, jintArray out) {
    Monitor* m = monitor(handle);
    int copy[kFields];
    int64_t sequence;
    {
        std::unique_lock<std::mutex> lock(m->mutex);
        m->changed.wait_for(lock, std::chrono::milliseconds(timeoutMs), [&] { return m->closed || m->sequence > after; });
        if (m->closed) return -1;
        sequence = m->sequence;
        std::copy(m->reading, m->reading + kFields, copy);
    }
    if (sequence > after) env->SetIntArrayRegion(out, 0, kFields, copy);
    return sequence;
}

// percent of full and unmuted; 0 mutes and keeps the volume. The channels keep their balance.
JNIEXPORT void JNICALL VOLUME(setVolume)(JNIEnv*, jclass, jlong handle, jint percent) {
    Monitor* m = monitor(handle);
    pa_threaded_mainloop_lock(m->loop);
    if (m->context != nullptr && pa_context_get_state(m->context) == PA_CONTEXT_READY && !m->sink.empty() && m->haveVolume) {
        if (percent > 0) {
            pa_cvolume_scale(&m->volume, static_cast<pa_volume_t>(std::lround(percent * static_cast<double>(PA_VOLUME_NORM) / 100.0)));
            if (pa_operation* op = pa_context_set_sink_volume_by_name(m->context, m->sink.c_str(), &m->volume, nullptr, nullptr)) {
                pa_operation_unref(op);
            }
        }
        if (pa_operation* op = pa_context_set_sink_mute_by_name(m->context, m->sink.c_str(), percent > 0 ? 0 : 1, nullptr, nullptr)) {
            pa_operation_unref(op);
        }
    }
    pa_threaded_mainloop_unlock(m->loop);
}

// Ends the connection and wakes waitReading; the monitor stays until release
JNIEXPORT void JNICALL VOLUME(close)(JNIEnv*, jclass, jlong handle) {
    Monitor* m = monitor(handle);
    {
        std::lock_guard<std::mutex> lock(m->mutex);
        m->closed = true;
        m->changed.notify_all();
    }
    pa_threaded_mainloop_lock(m->loop);
    m->closing = true;
    if (m->retry != nullptr) {
        pa_threaded_mainloop_get_api(m->loop)->time_free(m->retry);
        m->retry = nullptr;
    }
    if (m->context != nullptr) {
        pa_context_set_state_callback(m->context, nullptr, nullptr);
        pa_context_set_subscribe_callback(m->context, nullptr, nullptr);
        pa_context_disconnect(m->context);
        pa_context_unref(m->context);
        m->context = nullptr;
    }
    pa_threaded_mainloop_unlock(m->loop);
    pa_threaded_mainloop_stop(m->loop);
}

JNIEXPORT void JNICALL VOLUME(release)(JNIEnv*, jclass, jlong handle) {
    Monitor* m = monitor(handle);
    pa_threaded_mainloop_free(m->loop);
    delete m;
}
}
