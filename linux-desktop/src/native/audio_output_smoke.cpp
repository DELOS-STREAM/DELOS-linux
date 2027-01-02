// SPDX-License-Identifier: GPL-3.0-or-later
// The sound output's waits and recovery (DELOS-STREAM/DELOS-linux#57): LinuxAudioRenderer against a sound server made up here, which can
// stop taking sound, drop its clients and refuse new ones. The program defines the libpulse functions the renderer calls, so it needs
// no sound server and no libpulse. Not part of the user package.
#include "linux_audio_renderer.h"

#include <opus/opus.h>
#include <pulse/pulseaudio.h>
#include <pulse/rtclock.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <future>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

using namespace std::chrono_literals;

// The sound server: what it does now, and what it did
namespace {
struct Server {
    std::atomic_bool accepts{true};
    std::atomic_bool consumes{true};
    std::atomic_bool dropsClients{false};
    std::atomic<int> connections{0};
} server;
} // namespace

struct pa_time_event {
    pa_threaded_mainloop* loop;
    pa_time_event_cb_t callback;
    void* userdata;
    pa_usec_t at;
};

struct pa_threaded_mainloop {
    std::mutex mutex;
    std::condition_variable changed;
    std::thread thread;
    bool quit = false;
    pa_mainloop_api api{};
    std::vector<std::unique_ptr<pa_time_event>> timers;
    pa_context* context = nullptr;
};

struct pa_context {
    pa_threaded_mainloop* loop;
    pa_context_state_t state = PA_CONTEXT_UNCONNECTED;
    pa_context_notify_cb_t changed = nullptr;
    void* userdata = nullptr;
    pa_stream* stream = nullptr;
};

struct pa_stream {
    pa_context* context;
    pa_sample_spec spec;
    pa_stream_state_t state = PA_STREAM_UNCONNECTED;
    pa_stream_notify_cb_t changed = nullptr;
    void* changedData = nullptr;
    pa_stream_request_cb_t writable = nullptr;
    void* writableData = nullptr;
    pa_stream_notify_cb_t underflow = nullptr;
    void* underflowData = nullptr;
    pa_buffer_attr granted{};
    size_t capacity = 0;
    size_t queued = 0;
    bool corked = false;
};

struct pa_operation {};

namespace {
pa_operation operation;

// One turn of the main loop's thread, under its lock
void turn(pa_threaded_mainloop& loop) {
    pa_context* context = loop.context;
    if (context != nullptr && context->state == PA_CONTEXT_CONNECTING) {
        context->state = server.accepts ? PA_CONTEXT_READY : PA_CONTEXT_FAILED;
        if (server.accepts) ++server.connections;
        if (context->changed != nullptr) context->changed(context, context->userdata);
    }
    pa_stream* stream = context == nullptr ? nullptr : context->stream;
    if (stream != nullptr && stream->state == PA_STREAM_CREATING) {
        stream->state = PA_STREAM_READY;
        if (stream->changed != nullptr) stream->changed(stream, stream->changedData);
    }
    if (server.dropsClients && context != nullptr && context->state == PA_CONTEXT_READY) {
        context->state = PA_CONTEXT_FAILED;
        if (stream != nullptr) stream->state = PA_STREAM_FAILED;
        if (stream != nullptr && stream->changed != nullptr) stream->changed(stream, stream->changedData);
        if (context->changed != nullptr) context->changed(context, context->userdata);
    }
    // A millisecond of sound leaves the queue, and the server asks for more; one that stopped asks for nothing
    if (stream != nullptr && stream->state == PA_STREAM_READY && !stream->corked && server.consumes && stream->queued > 0) {
        stream->queued -= std::min(stream->queued, pa_usec_to_bytes(1000, &stream->spec));
        if (stream->queued == 0 && stream->underflow != nullptr) stream->underflow(stream, stream->underflowData);
        if (stream->writable != nullptr) stream->writable(stream, stream->capacity - stream->queued, stream->writableData);
    }
    const pa_usec_t now = pa_rtclock_now();
    for (size_t i = 0; i < loop.timers.size(); ++i) {
        pa_time_event* timer = loop.timers[i].get();
        if (timer->at > now) continue;
        timer->at = PA_USEC_INVALID;
        timer->callback(&loop.api, timer, nullptr, timer->userdata);
    }
}
} // namespace

extern "C" {
pa_usec_t pa_rtclock_now(void) {
    return static_cast<pa_usec_t>(
        std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count());
}

pa_threaded_mainloop* pa_threaded_mainloop_new(void) {
    auto* loop = new pa_threaded_mainloop();
    loop->api.userdata = loop;
    loop->api.time_free = [](pa_time_event* timer) {
        auto& timers = timer->loop->timers;
        timers.erase(std::find_if(timers.begin(), timers.end(), [&](const auto& other) { return other.get() == timer; }));
    };
    return loop;
}
int pa_threaded_mainloop_start(pa_threaded_mainloop* loop) {
    loop->thread = std::thread([loop] {
        for (;;) {
            {
                std::lock_guard<std::mutex> lock(loop->mutex);
                if (loop->quit) return;
                turn(*loop);
            }
            std::this_thread::sleep_for(1ms);
        }
    });
    return 0;
}
void pa_threaded_mainloop_stop(pa_threaded_mainloop* loop) {
    {
        std::lock_guard<std::mutex> lock(loop->mutex);
        loop->quit = true;
    }
    if (loop->thread.joinable()) loop->thread.join();
}
void pa_threaded_mainloop_free(pa_threaded_mainloop* loop) { delete loop; }
void pa_threaded_mainloop_lock(pa_threaded_mainloop* loop) { loop->mutex.lock(); }
void pa_threaded_mainloop_unlock(pa_threaded_mainloop* loop) { loop->mutex.unlock(); }
void pa_threaded_mainloop_wait(pa_threaded_mainloop* loop) {
    std::unique_lock<std::mutex> held(loop->mutex, std::adopt_lock);
    loop->changed.wait(held);
    held.release();
}
void pa_threaded_mainloop_signal(pa_threaded_mainloop* loop, int) { loop->changed.notify_all(); }
pa_mainloop_api* pa_threaded_mainloop_get_api(pa_threaded_mainloop* loop) { return &loop->api; }

pa_context* pa_context_new(pa_mainloop_api* api, const char*) {
    // Every main loop here has one context
    auto* loop = static_cast<pa_threaded_mainloop*>(api->userdata);
    loop->context = new pa_context{loop};
    return loop->context;
}
int pa_context_connect(pa_context* context, const char*, pa_context_flags_t, const pa_spawn_api*) {
    context->state = PA_CONTEXT_CONNECTING;
    return 0;
}
void pa_context_disconnect(pa_context* context) { context->state = PA_CONTEXT_TERMINATED; }
void pa_context_unref(pa_context* context) {
    context->loop->context = nullptr;
    delete context;
}
pa_context_state_t pa_context_get_state(const pa_context* context) { return context->state; }
void pa_context_set_state_callback(pa_context* context, pa_context_notify_cb_t callback, void* userdata) {
    context->changed = callback;
    context->userdata = userdata;
}
int pa_context_errno(const pa_context* context) {
    return context->state == PA_CONTEXT_FAILED ? PA_ERR_CONNECTIONTERMINATED : PA_OK;
}
const char* pa_context_get_server(const pa_context*) { return "smoke"; }
pa_time_event* pa_context_rttime_new(const pa_context* context, pa_usec_t at, pa_time_event_cb_t callback, void* userdata) {
    context->loop->timers.push_back(std::make_unique<pa_time_event>(pa_time_event{context->loop, callback, userdata, at}));
    return context->loop->timers.back().get();
}
void pa_context_rttime_restart(const pa_context*, pa_time_event* timer, pa_usec_t at) { timer->at = at; }

pa_operation* pa_context_get_sink_info_by_name(pa_context* context, const char*, pa_sink_info_cb_t callback, void* userdata) {
    pa_sink_info info{};
    info.channel_map.channels = 2;
    callback(context, &info, 0, userdata);
    callback(context, nullptr, 1, userdata);
    return &operation;
}
pa_operation* pa_context_get_sink_info_list(pa_context* context, pa_sink_info_cb_t callback, void* userdata) {
    pa_sink_info info{};
    info.name = "dualsense";
    info.description = "DualSense";
    info.channel_map.channels = 4;
    callback(context, &info, 0, userdata);
    callback(context, nullptr, 1, userdata);
    return &operation;
}
void pa_operation_unref(pa_operation*) {}

pa_stream* pa_stream_new(pa_context* context, const char*, const pa_sample_spec* spec, const pa_channel_map*) {
    context->stream = new pa_stream{context, *spec};
    return context->stream;
}
int pa_stream_connect_playback(pa_stream* stream, const char*, const pa_buffer_attr* attributes, pa_stream_flags_t flags, const pa_cvolume*,
                               pa_stream*) {
    stream->state = PA_STREAM_CREATING;
    stream->granted = *attributes;
    stream->capacity = attributes->tlength;
    stream->corked = (flags & PA_STREAM_START_CORKED) != 0;
    return 0;
}
int pa_stream_disconnect(pa_stream* stream) {
    stream->state = PA_STREAM_TERMINATED;
    return 0;
}
void pa_stream_unref(pa_stream* stream) {
    stream->context->stream = nullptr;
    delete stream;
}
pa_stream_state_t pa_stream_get_state(const pa_stream* stream) { return stream->state; }
const pa_sample_spec* pa_stream_get_sample_spec(pa_stream* stream) { return &stream->spec; }
void pa_stream_set_state_callback(pa_stream* stream, pa_stream_notify_cb_t callback, void* userdata) {
    stream->changed = callback;
    stream->changedData = userdata;
}
void pa_stream_set_write_callback(pa_stream* stream, pa_stream_request_cb_t callback, void* userdata) {
    stream->writable = callback;
    stream->writableData = userdata;
}
void pa_stream_set_underflow_callback(pa_stream* stream, pa_stream_notify_cb_t callback, void* userdata) {
    stream->underflow = callback;
    stream->underflowData = userdata;
}
const pa_buffer_attr* pa_stream_get_buffer_attr(pa_stream* stream) { return &stream->granted; }
void pa_stream_set_moved_callback(pa_stream*, pa_stream_notify_cb_t, void*) {}
pa_operation* pa_stream_cork(pa_stream* stream, int cork, pa_stream_success_cb_t, void*) {
    stream->corked = cork != 0;
    return &operation;
}
pa_operation* pa_stream_flush(pa_stream* stream, pa_stream_success_cb_t, void*) {
    stream->queued = 0;
    return &operation;
}
size_t pa_stream_writable_size(const pa_stream* stream) { return stream->capacity - stream->queued; }
int pa_stream_write(pa_stream* stream, const void*, size_t bytes, pa_free_cb_t, int64_t, pa_seek_mode_t) {
    stream->queued += bytes;
    return 0;
}

size_t pa_usec_to_bytes(pa_usec_t usec, const pa_sample_spec* spec) {
    return static_cast<size_t>(usec * spec->rate / PA_USEC_PER_SEC) * spec->channels * sizeof(std::int16_t);
}
int pa_sample_spec_valid(const pa_sample_spec*) { return 1; }
pa_channel_map* pa_channel_map_init(pa_channel_map* map) {
    *map = {};
    return map;
}
pa_channel_map* pa_channel_map_init_auto(pa_channel_map* map, unsigned channels, pa_channel_map_def_t) {
    *map = {};
    map->channels = static_cast<std::uint8_t>(channels);
    return map;
}
int pa_channel_map_valid(const pa_channel_map*) { return 1; }
}

namespace {
int failures = 0;

void expect(bool condition, const std::string& what) {
    std::printf("[audio output smoke] %s: %s\n", condition ? "ok" : "FAILED", what.c_str());
    if (!condition) ++failures;
}

// Runs [call] on a thread of its own, as the stream core's audio thread; one that does not return within [limit] ends the program,
// since its thread is lost
template<typename Call>
std::chrono::milliseconds timed(const std::string& what, std::chrono::milliseconds limit, Call call) {
    const auto began = std::chrono::steady_clock::now();
    std::promise<void> done;
    auto finished = done.get_future();
    std::thread thread([&] { call(); done.set_value(); });
    if (finished.wait_for(limit) != std::future_status::ready) {
        std::printf("[audio output smoke] FAILED: %s did not return within %lld ms\n", what.c_str(), static_cast<long long>(limit.count()));
        std::fflush(stdout);
        std::_Exit(1);
    }
    thread.join();
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - began);
}

// An Opus packet of [frames] sample frames: 240 (5 ms) as the PC sends them, 480 at low bitrates
std::vector<unsigned char> packet(int frames) {
    int error = OPUS_OK;
    OpusEncoder* encoder = opus_encoder_create(48000, 2, OPUS_APPLICATION_AUDIO, &error);
    std::vector<std::int16_t> tone(static_cast<size_t>(frames) * 2);
    for (size_t i = 0; i < tone.size(); ++i) tone[i] = i % 32 < 16 ? 4000 : -4000;
    std::vector<unsigned char> bytes(1000);
    bytes.resize(static_cast<size_t>(opus_encode(encoder, tone.data(), frames, bytes.data(), static_cast<opus_int32>(bytes.size()))));
    opus_encoder_destroy(encoder);
    return bytes;
}

const std::vector<unsigned char> kPacket = packet(240);

void play(LinuxAudioRenderer& renderer, int packets) {
    for (int i = 0; i < packets; ++i) renderer.submit(kPacket.data(), static_cast<int>(kPacket.size()));
}

void open(LinuxAudioRenderer& renderer, int samplesPerFrame = 240) {
    server.accepts = server.consumes = true;
    server.dropsClients = false;
    const unsigned char mapping[]{0, 1};
    expect(renderer.initialize(48000, 2, 1, 1, mapping, 2, samplesPerFrame) && renderer.start(), "the output opens");
    timed("20 packets", 2s, [&] { play(renderer, 20); });
    expect(renderer.takeStats().framesWritten == 20 * 240, "every packet plays");
}

// The server stops asking for sound (its sink stopped): what hung the audio thread and, through its lock, the UI thread
void stalledServer() {
    LinuxAudioRenderer renderer;
    open(renderer);
    server.consumes = false;
    timed("filling the stopped server's queue", 2s, [&] { play(renderer, 9); });
    const auto waited = timed("a packet a stopped server has no room for", 2s, [&] { play(renderer, 1); });
    expect(waited >= 100ms, "a packet waits for room (" + std::to_string(waited.count()) + " ms)");

    // The UI thread's questions while the audio thread waits for room
    std::atomic_bool waiting{true};
    std::thread audio([&] { while (waiting) play(renderer, 1); });
    std::this_thread::sleep_for(30ms);
    const auto asked = timed("the numbers during a wait", 2s, [&] { renderer.takeStats(); renderer.streamChannels(); });
    expect(asked < 60ms, "the numbers do not wait for the audio thread (" + std::to_string(asked.count()) + " ms)");
    expect(renderer.streamChannels() == 2, "the stream's channels are known during a wait");

    // The sink stays stopped for the old stream; a new one plays
    const auto lost = std::chrono::steady_clock::now();
    while (renderer.takeStats().losses == 0 && std::chrono::steady_clock::now() - lost < 5s) std::this_thread::sleep_for(5ms);
    server.consumes = true;
    std::this_thread::sleep_for(200ms);
    waiting = false;
    audio.join();
    const auto stats = renderer.takeStats();
    expect(stats.losses == 1 && stats.lossReason == LinuxAudioRenderer::Stats::kStalled && stats.reopens == 1 && stats.open,
           "an output that takes nothing for two seconds is opened again");
    timed("packets after the output came back", 2s, [&] { play(renderer, 20); });
    expect(renderer.takeStats().framesWritten >= stats.framesWritten + 20 * 240, "the sound plays again");
}

// The sound server goes away and comes back (a restart)
void restartedServer() {
    LinuxAudioRenderer renderer;
    open(renderer);
    const int connections = server.connections;
    server.accepts = false;
    server.dropsClients = true;
    std::this_thread::sleep_for(20ms);
    timed("packets without a sound server", 2s, [&] { play(renderer, 20); });
    auto stats = renderer.takeStats();
    expect(stats.losses == 1 && stats.lossReason == PA_ERR_CONNECTIONTERMINATED && !stats.open && renderer.streamChannels() == 0,
           "a lost server is noticed, with its error");
    server.dropsClients = false;
    server.accepts = true;
    const auto back = std::chrono::steady_clock::now();
    while (!renderer.takeStats().open && std::chrono::steady_clock::now() - back < 5s) {
        play(renderer, 1);
        std::this_thread::sleep_for(5ms);
    }
    stats = renderer.takeStats();
    timed("packets on the new server", 2s, [&] { play(renderer, 20); });
    expect(stats.reopens == 1 && server.connections == connections + 1 && renderer.takeStats().framesWritten >= stats.framesWritten + 20 * 240,
           "the sound plays on the server that came back");
}

// The stream ends while a packet waits for room
void endDuringWait() {
    LinuxAudioRenderer renderer;
    open(renderer);
    server.consumes = false;
    std::atomic_bool running{true};
    std::thread audio([&] { while (running) play(renderer, 1); });
    std::this_thread::sleep_for(100ms);
    const auto stopped = timed("the end of the stream", 2s, [&] { renderer.stop(); });
    expect(stopped < 500ms, "the end of the stream does not wait for the sound server (" + std::to_string(stopped.count()) + " ms)");
    running = false;
    audio.join();
    renderer.cleanup();
    expect(renderer.takeStats().sampleRate == 0 && renderer.takeStats().packets == 0, "nothing is left of the ended stream");
}

// A lost packet is concealed with one packet's length of sound, which plays like any other, and so does the packet behind it
void lostPacket(int samplesPerFrame) {
    LinuxAudioRenderer renderer;
    open(renderer, samplesPerFrame);
    std::this_thread::sleep_for(150ms);
    const std::string length = std::to_string(samplesPerFrame) + " frames a packet: ";
    const auto next = packet(samplesPerFrame);
    const auto before = renderer.takeStats();
    const auto lost = timed("a lost packet", 2s, [&] { renderer.submit(nullptr, 0); });
    const auto concealed = renderer.takeStats();
    expect(concealed.framesWritten == before.framesWritten + static_cast<std::uint64_t>(samplesPerFrame),
           length + "a lost packet plays one packet's length (" + std::to_string(concealed.framesWritten - before.framesWritten) + ")");
    expect(concealed.framesDropped == 0 && concealed.decodeFailures == 0, length + "nothing of it is dropped");
    expect(lost < 60ms, length + "it does not wait for room (" + std::to_string(lost.count()) + " ms)");
    renderer.submit(next.data(), static_cast<int>(next.size()));
    expect(renderer.takeStats().framesWritten == concealed.framesWritten + static_cast<std::uint64_t>(samplesPerFrame),
           length + "the packet behind it plays");
}

// What changes a packet's length hears how much sound waits, what the server takes at once and whether it ran out, and its packet plays
void adjustedPackets() {
    LinuxAudioRenderer renderer;
    open(renderer);
    const auto asked = std::chrono::steady_clock::now();
    while (renderer.takeStats().underruns == 0 && std::chrono::steady_clock::now() - asked < 2s) std::this_thread::sleep_for(5ms);
    server.consumes = false;
    const auto before = renderer.takeStats().framesWritten;
    std::vector<float> queued;
    std::vector<bool> dry;
    const auto shorten = [&](std::vector<std::int16_t>& pcm, const LinuxAudioRenderer::Queue& queue, bool ranDry) {
        queued.push_back(queue.queuedMs);
        expect(queue.blockMs == 5, "what the server takes at once is known");
        dry.push_back(ranDry);
        pcm.resize(144 * 2); // 3 ms of the packet's 5
    };
    timed("shortened packets", 2s, [&] {
        for (int i = 0; i < 3; ++i) renderer.submit(kPacket.data(), static_cast<int>(kPacket.size()), shorten);
    });
    expect(queued == std::vector<float>({0, 3, 6}), "the sound waiting in the server's queue is known");
    expect(dry == std::vector<bool>({true, false, false}), "sound that ran out is told once");
    expect(renderer.takeStats().framesWritten == before + 3 * 144, "the shortened packets play");
    timed("a longer packet", 2s, [&] {
        renderer.submit(kPacket.data(), static_cast<int>(kPacket.size()),
                        [](std::vector<std::int16_t>& pcm, const LinuxAudioRenderer::Queue&, bool) { pcm.resize(480 * 2); });
    });
    expect(renderer.takeStats().framesWritten == before + 3 * 144 + 480, "a longer packet plays whole");
}

// A DualSense's own output is not opened again: the controller may be gone, and its owner opens the next one
void namedDevice() {
    server.accepts = server.consumes = true;
    server.dropsClients = false;
    LinuxAudioRenderer renderer;
    expect(renderer.initializePcm(48000, 4, "DualSense") && renderer.start(), "a named device opens");
    const std::vector<std::int16_t> frame(240 * 4);
    expect(renderer.submitPcm(frame.data(), 240, false), "a named device plays");
    expect(renderer.pcmQueue().queuedMs < 0, "no sound waits that is not played yet");
    for (int i = 0; i < 3; ++i) renderer.submitPcm(frame.data(), 240, true);
    expect(renderer.pcmQueue().queuedMs >= 0 && renderer.pcmQueue().blockMs == 5, "once it plays, what waits is known");
    const int connections = server.connections;
    server.dropsClients = true;
    std::this_thread::sleep_for(20ms);
    server.dropsClients = false;
    expect(!renderer.submitPcm(frame.data(), 240, false) && server.connections == connections, "a lost named device stays closed");
}
} // namespace

int main() {
    stalledServer();
    restartedServer();
    endDuringWait();
    lostPacket(240);
    lostPacket(480);
    adjustedPackets();
    namedDevice();
    std::printf("[audio output smoke] %s\n", failures == 0 ? "PASSED" : "FAILED");
    return failures == 0 ? 0 : 1;
}
