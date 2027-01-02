// SPDX-License-Identifier: GPL-3.0-or-later
#include "linux_audio_renderer.h"
#include "surround_layout.h"

#include <opus/opus.h>
#include <opus/opus_multistream.h>
#include <pulse/error.h>
#include <pulse/pulseaudio.h>
#include <pulse/rtclock.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cctype>
#include <chrono>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <optional>
#include <vector>

struct LinuxAudioRenderer::Impl {
    OpusMSDecoder* decoder = nullptr;
    pa_threaded_mainloop* mainloop = nullptr;
    pa_context* context = nullptr;
    pa_stream* stream = nullptr;
    /** Ends a write's wait for room when the server asks for nothing (writePlayback). */
    pa_time_event* roomTimer = nullptr;
    bool mainloopStarted = false;
    /** How long the server may take to answer while the output opens. */
    pa_usec_t replyTimeoutUsec = 0;
    // The output as it was asked for (openPlayback): it may open again during the stream (outputReady)
    std::string sinkMatch;
    std::string streamName;
    bool foldable = false;
    std::atomic<int> sampleRate{0};
    /** The sound server's channels, and the decoder's: more when a surround stream folds to stereo for a stereo output. */
    std::atomic<int> channels{0};
    std::atomic<int> sourceChannels{0};
    /** The sample frames of one packet of the stream. */
    int samplesPerFrame = 0;
    std::vector<std::int16_t> folded;
    std::string backend = "closed";
    std::mutex submitMutex;
    std::vector<std::int16_t> pcm;
    std::atomic_bool ready{false};
    std::atomic_bool streamFailed{false};
    std::atomic_bool started{false};
    /** The output is open; false before that and from the moment it is lost until it is open again. */
    std::atomic_bool open{false};
    /** Since when blocking writes have found no room, none written in between. The playing thread's. */
    std::optional<std::chrono::steady_clock::time_point> refusedSince;
    /** The earliest time of the next attempt to open a lost output. The playing thread's. */
    std::chrono::steady_clock::time_point reopenAt{};
    std::atomic<std::uint64_t> underruns{0};
    /** [underruns] as the last packet saw them. The playing thread's. */
    std::uint64_t underrunsSeen = 0;
    std::atomic<std::uint64_t> deviceMoves{0};
    // Written to the open output so far, in bytes: it plays once the server's prebuf is there (queueOf)
    size_t writtenBytes = 0;
    std::atomic<std::uint64_t> losses{0};
    std::atomic<std::uint64_t> reopens{0};
    std::atomic<int> lossReason{0};
    // LinuxAudioRenderer::Stats: what playback did, and the loudest sample since the last takeStats
    std::atomic<std::uint64_t> packets{0};
    std::atomic<std::uint64_t> decodeFailures{0};
    std::atomic<std::uint64_t> framesWritten{0};
    std::atomic<std::uint64_t> framesDropped{0};
    std::atomic<int> peak{0};
};

namespace {
constexpr int kMaximumOpusFrames = 5760; // 120 ms at 48 kHz
// The server's queue for the stream: 40 ms, at most 120 ms; a write waits at most that long for room (writePlayback)
constexpr std::uint32_t kTargetBufferUsec = 40000;
constexpr std::uint32_t kMaximumBufferUsec = 120000;
// Playback starts, and after the queue ran dry starts again, only once this much audio is queued (prebuf). Without it the queue
// held only the last 5 ms packet: each packet arriving a little late was a gap, about 7 a second in gamescope (Steam Deck Game
// Mode), heard as crackling although every sample arrived. 20 ms of cushion absorbs the arrival jitter.
constexpr std::uint32_t kStartBufferUsec = 20000;
constexpr pa_usec_t kConnectTimeoutUsec = 5 * PA_USEC_PER_SEC;
// A lost output (outputReady): how long a server that takes nothing keeps the stream, how often DELOS opens a new one, and how long
// the server may take to answer then (the playing thread waits for it, and the end of the stream for that thread)
constexpr std::chrono::seconds kStallTime{2};
constexpr std::chrono::seconds kReopenInterval{2};
constexpr pa_usec_t kReopenTimeoutUsec = PA_USEC_PER_SEC;

void signalMainloop(pa_context*, void* userdata) {
    auto* state = static_cast<LinuxAudioRenderer::Impl*>(userdata);
    if (state->mainloop != nullptr) pa_threaded_mainloop_signal(state->mainloop, 0);
}

void contextStateChanged(pa_context* context, void* userdata) {
    auto* state = static_cast<LinuxAudioRenderer::Impl*>(userdata);
    if (pa_context_get_state(context) == PA_CONTEXT_FAILED || pa_context_get_state(context) == PA_CONTEXT_TERMINATED) {
        state->streamFailed = true;
    }
    signalMainloop(context, userdata);
}

void streamStateChanged(pa_stream* stream, void* userdata) {
    auto* state = static_cast<LinuxAudioRenderer::Impl*>(userdata);
    const auto streamState = pa_stream_get_state(stream);
    if (streamState == PA_STREAM_FAILED || streamState == PA_STREAM_TERMINATED) state->streamFailed = true;
    if (streamState == PA_STREAM_READY) state->ready = true;
    signalMainloop(nullptr, userdata);
}

void streamUnderflow(pa_stream*, void* userdata) {
    auto* state = static_cast<LinuxAudioRenderer::Impl*>(userdata);
    ++state->underruns;
}

void streamMoved(pa_stream*, void* userdata) {
    auto* state = static_cast<LinuxAudioRenderer::Impl*>(userdata);
    ++state->deviceMoves;
}

struct PulseDeadline {
    pa_threaded_mainloop* mainloop;
    bool expired = false;
};

void pulseDeadlineReached(pa_mainloop_api*, pa_time_event*, const timeval*, void* userdata) {
    auto& deadline = *static_cast<PulseDeadline*>(userdata);
    deadline.expired = true;
    pa_threaded_mainloop_signal(deadline.mainloop, 0);
}

template<typename Pending, typename Ready>
bool waitForPulse(LinuxAudioRenderer::Impl* state, Pending pending, Ready ready) {
    if (!pending()) return ready();
    PulseDeadline deadline{state->mainloop};
    auto* timer = pa_context_rttime_new(state->context, pa_rtclock_now() + state->replyTimeoutUsec, pulseDeadlineReached, &deadline);
    if (timer == nullptr) return false;
    while (!deadline.expired && pending()) pa_threaded_mainloop_wait(state->mainloop);
    pa_threaded_mainloop_get_api(state->mainloop)->time_free(timer);
    return !deadline.expired && ready();
}

bool waitForContext(LinuxAudioRenderer::Impl* state) {
    return waitForPulse(state, [&] {
        const auto status = pa_context_get_state(state->context);
        return status != PA_CONTEXT_READY && PA_CONTEXT_IS_GOOD(status);
    }, [&] { return pa_context_get_state(state->context) == PA_CONTEXT_READY; });
}

bool waitForStream(LinuxAudioRenderer::Impl* state) {
    return waitForPulse(state, [&] {
        return !state->ready && !state->streamFailed && PA_STREAM_IS_GOOD(pa_stream_get_state(state->stream));
    }, [&] { return state->ready && !state->streamFailed; });
}

/** Decodes [packet], or with [length] 0 conceals a lost one: Opus fills all the room it is given then, so that is one packet's. */
bool decodeOpus(OpusMSDecoder* decoder, int channels, int samplesPerFrame, const unsigned char* packet, int length,
                std::vector<std::int16_t>& pcm, int& frames) {
    if (decoder == nullptr || channels < 1 || channels > 8 || length < 0 || (length > 0 && packet == nullptr)) return false;
    const int room = length == 0 ? samplesPerFrame : kMaximumOpusFrames;
    pcm.resize(static_cast<size_t>(room) * static_cast<size_t>(channels));
    frames = opus_multistream_decode(decoder, packet, length, pcm.data(), room, 0);
    if (frames < 0) return false;
    pcm.resize(static_cast<size_t>(frames) * static_cast<size_t>(channels));
    return true;
}

/** Looks for a sink whose name or description contains [match] (any case) and that has [channels] channels, and takes its channel map. */
struct SinkSearch {
    LinuxAudioRenderer::Impl* state;
    std::string match;
    int channels;
    std::string found;
    pa_channel_map map{};
    bool done = false;
};

bool containsIgnoringCase(const char* text, const std::string& part) {
    if (text == nullptr) return false;
    std::string lower(text);
    std::string wanted(part);
    std::transform(lower.begin(), lower.end(), lower.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    std::transform(wanted.begin(), wanted.end(), wanted.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return lower.find(wanted) != std::string::npos;
}

void sinkListed(pa_context*, const pa_sink_info* info, int eol, void* userdata) {
    auto& search = *static_cast<SinkSearch*>(userdata);
    if (eol != 0 || info == nullptr) {
        search.done = true;
        pa_threaded_mainloop_signal(search.state->mainloop, 0);
        return;
    }
    if (search.found.empty() && info->channel_map.channels == search.channels &&
        (containsIgnoringCase(info->description, search.match) || containsIgnoringCase(info->name, search.match))) {
        search.found = info->name;
        search.map = info->channel_map;
    }
}

/** The channel count of the default sink (0: unknown), so a surround stream for a stereo output folds to stereo in DELOS. */
struct SinkChannels {
    LinuxAudioRenderer::Impl* state;
    int channels = 0;
    bool done = false;
};

void defaultSinkListed(pa_context*, const pa_sink_info* info, int eol, void* userdata) {
    auto& query = *static_cast<SinkChannels*>(userdata);
    if (eol != 0 || info == nullptr) {
        query.done = true;
        pa_threaded_mainloop_signal(query.state->mainloop, 0);
        return;
    }
    query.channels = info->channel_map.channels;
}

int defaultSinkChannels(LinuxAudioRenderer::Impl* impl) {
    SinkChannels query{impl};
    // libpulse plays a stream without a device on $PULSE_SINK when it is set, else on the server's default
    const char* chosen = std::getenv("PULSE_SINK");
    pa_operation* operation = pa_context_get_sink_info_by_name(impl->context, chosen != nullptr && *chosen != 0 ? chosen : "@DEFAULT_SINK@",
                                                               defaultSinkListed, &query);
    if (operation == nullptr) return 0;
    waitForPulse(impl, [&] { return !query.done; }, [] { return true; });
    pa_operation_unref(operation);
    return query.channels;
}

void streamWritable(pa_stream*, size_t, void* userdata) {
    auto* state = static_cast<LinuxAudioRenderer::Impl*>(userdata);
    if (state->mainloop != nullptr) pa_threaded_mainloop_signal(state->mainloop, 0);
}

void roomTimerFired(pa_mainloop_api*, pa_time_event*, const timeval*, void* userdata) { signalMainloop(nullptr, userdata); }

/**
 * Connects to the PulseAudio-protocol server and opens a corked playback stream of 16-bit sourceChannels at sampleRate on the default
 * sink, or on the sink sinkMatch names (empty: the default). foldable: a surround stream that the default sink cannot play
 * (stereo or mono) opens as stereo and [LinuxAudioRenderer::submit] folds it, as Android's audio framework downmixes. The caller
 * holds the renderer's lifecycle lock and closes it on false.
 */
bool openPlayback(LinuxAudioRenderer::Impl* impl, pa_usec_t replyTimeoutUsec) {
    impl->replyTimeoutUsec = replyTimeoutUsec;
    impl->writtenBytes = 0;
    const std::string& sinkMatch = impl->sinkMatch;
    int channels = impl->sourceChannels;
    impl->channels = channels;
    impl->mainloop = pa_threaded_mainloop_new();
    if (impl->mainloop == nullptr) return false;
    impl->context = pa_context_new(pa_threaded_mainloop_get_api(impl->mainloop), "DELOS Linux");
    if (impl->context == nullptr) return false;
    pa_context_set_state_callback(impl->context, contextStateChanged, impl);
    if (pa_threaded_mainloop_start(impl->mainloop) < 0) return false;
    impl->mainloopStarted = true;
    pa_threaded_mainloop_lock(impl->mainloop);
    bool ok = pa_context_connect(impl->context, nullptr, PA_CONTEXT_NOFLAGS, nullptr) >= 0 && waitForContext(impl);
    std::string device;
    if (ok && impl->foldable && sinkMatch.empty()) {
        const int sinkChannels = defaultSinkChannels(impl);
        if (surround::foldsToStereo(channels, sinkChannels)) channels = impl->channels = 2;
    }
    pa_channel_map map;
    if (!surround::channelMap(channels, map)) pa_channel_map_init_auto(&map, channels, PA_CHANNEL_MAP_DEFAULT);
    if (ok && !sinkMatch.empty()) {
        SinkSearch search{impl, sinkMatch, channels};
        pa_operation* listing = pa_context_get_sink_info_list(impl->context, sinkListed, &search);
        ok = listing != nullptr && waitForPulse(impl, [&] { return !search.done; }, [&] { return !search.found.empty(); });
        if (listing != nullptr) pa_operation_unref(listing);
        device = search.found;
        // The device's own channels in its order (a DualSense: speaker left and right, then its two actuators), so nothing is remixed
        map = search.map;
    }
    if (ok) {
        pa_sample_spec spec{PA_SAMPLE_S16LE, static_cast<std::uint32_t>(impl->sampleRate.load()), static_cast<std::uint8_t>(channels)};
        if (!pa_sample_spec_valid(&spec)) ok = false;
        else {
            impl->stream = pa_stream_new(impl->context, impl->streamName.c_str(), &spec, pa_channel_map_valid(&map) ? &map : nullptr);
            if (impl->stream == nullptr) ok = false;
        }
    }
    if (ok) {
        pa_stream_set_state_callback(impl->stream, streamStateChanged, impl);
        pa_stream_set_underflow_callback(impl->stream, streamUnderflow, impl);
        pa_stream_set_moved_callback(impl->stream, streamMoved, impl);
        pa_stream_set_write_callback(impl->stream, streamWritable, impl);
        const pa_buffer_attr attributes{
            .maxlength = static_cast<std::uint32_t>(pa_usec_to_bytes(kMaximumBufferUsec, pa_stream_get_sample_spec(impl->stream))),
            .tlength = static_cast<std::uint32_t>(pa_usec_to_bytes(kTargetBufferUsec, pa_stream_get_sample_spec(impl->stream))),
            .prebuf = static_cast<std::uint32_t>(pa_usec_to_bytes(kStartBufferUsec, pa_stream_get_sample_spec(impl->stream))),
            .minreq = static_cast<std::uint32_t>(pa_usec_to_bytes(5000, pa_stream_get_sample_spec(impl->stream))),
            .fragsize = static_cast<std::uint32_t>(-1),
        };
        // A named device's stream stays on it (no move to the default sink when it goes away)
        const auto flags = static_cast<pa_stream_flags_t>(PA_STREAM_ADJUST_LATENCY | PA_STREAM_AUTO_TIMING_UPDATE | PA_STREAM_START_CORKED |
            (device.empty() ? 0 : PA_STREAM_DONT_MOVE));
        ok = pa_stream_connect_playback(impl->stream, device.empty() ? nullptr : device.c_str(), &attributes, flags, nullptr, nullptr) >= 0 &&
            waitForStream(impl);
    }
    if (ok) {
        impl->roomTimer = pa_context_rttime_new(impl->context, PA_USEC_INVALID, roomTimerFired, impl);
        ok = impl->roomTimer != nullptr;
    }
    if (ok) {
        const char* server = pa_context_get_server(impl->context);
        impl->backend = std::string("pulse-protocol:") + (server == nullptr ? "default" : server) + (device.empty() ? "" : " sink=" + device) +
            (impl->sourceChannels != impl->channels ? " downmix=" + std::to_string(impl->sourceChannels) + "to" + std::to_string(impl->channels) : "");
    }
    pa_threaded_mainloop_unlock(impl->mainloop);
    impl->open = ok;
    return ok;
}

/** Closes the output, open or not; the decoder and the numbers stay. The caller holds the renderer's lifecycle lock. */
void closePlayback(LinuxAudioRenderer::Impl* impl) {
    impl->open = false;
    if (impl->mainloop != nullptr && impl->mainloopStarted) pa_threaded_mainloop_lock(impl->mainloop);
    if (impl->roomTimer != nullptr) {
        pa_threaded_mainloop_get_api(impl->mainloop)->time_free(impl->roomTimer);
        impl->roomTimer = nullptr;
    }
    if (impl->stream != nullptr) {
        pa_stream_set_state_callback(impl->stream, nullptr, nullptr);
        pa_stream_set_underflow_callback(impl->stream, nullptr, nullptr);
        pa_stream_set_moved_callback(impl->stream, nullptr, nullptr);
        pa_stream_disconnect(impl->stream);
        pa_stream_unref(impl->stream);
        impl->stream = nullptr;
    }
    if (impl->context != nullptr) {
        pa_context_set_state_callback(impl->context, nullptr, nullptr);
        pa_context_disconnect(impl->context);
        pa_context_unref(impl->context);
        impl->context = nullptr;
    }
    if (impl->mainloop != nullptr && impl->mainloopStarted) {
        pa_threaded_mainloop_unlock(impl->mainloop);
        pa_threaded_mainloop_stop(impl->mainloop);
        impl->mainloopStarted = false;
    }
    if (impl->mainloop != nullptr) {
        pa_threaded_mainloop_free(impl->mainloop);
        impl->mainloop = nullptr;
    }
    impl->ready = false;
    impl->streamFailed = false;
    impl->backend = "closed";
}

/** Starts the open stream's playback; whether the request went out. The caller holds the renderer's lifecycle lock. */
bool uncork(LinuxAudioRenderer::Impl* impl) {
    impl->refusedSince.reset();
    pa_threaded_mainloop_lock(impl->mainloop);
    pa_operation* operation = pa_stream_cork(impl->stream, 0, nullptr, nullptr);
    if (operation != nullptr) pa_operation_unref(operation);
    pa_threaded_mainloop_unlock(impl->mainloop);
    return operation != nullptr;
}

/**
 * Whether the output can take sound. One on the default sink that the sound server ended (it restarted, or dropped the stream) or that
 * took nothing for [kStallTime] (its sink stopped) is lost for good: it is closed and a new one opened, every [kReopenInterval] until
 * one is, so the sound comes back during the stream (DELOS-STREAM/DELOS-linux#57). A named device's output stays lost: its owner opens the
 * device again once it is back (PadVoiceCoils). The caller holds the renderer's lifecycle lock.
 */
bool outputReady(LinuxAudioRenderer::Impl* impl) {
    if (!impl->sinkMatch.empty()) return !impl->streamFailed;
    const auto now = std::chrono::steady_clock::now();
    if (impl->open) {
        const bool stalled = impl->refusedSince && now - *impl->refusedSince >= kStallTime;
        if (!impl->streamFailed && !stalled) return true;
        int reason = LinuxAudioRenderer::Stats::kStalled;
        if (impl->streamFailed) {
            pa_threaded_mainloop_lock(impl->mainloop);
            reason = pa_context_errno(impl->context);
            pa_threaded_mainloop_unlock(impl->mainloop);
        }
        impl->lossReason = reason;
        ++impl->losses;
        closePlayback(impl);
    }
    if (now < impl->reopenAt) return false;
    impl->reopenAt = now + kReopenInterval;
    if (!openPlayback(impl, kReopenTimeoutUsec) || !uncork(impl)) {
        closePlayback(impl);
        return false;
    }
    ++impl->reopens;
    return true;
}

/**
 * The sound the server holds for the stream. Between two writes it only falls, so just before a write it is the least since the last
 * one, as Android's takeLowestAAudio; unknown until the first sound plays, for the queue is only filling then. The server asks for more
 * in steps of minreq, its block. The caller holds the renderer's lifecycle
 * lock and an output that is ready.
 */
LinuxAudioRenderer::Queue queueOf(LinuxAudioRenderer::Impl* impl) {
    pa_threaded_mainloop_lock(impl->mainloop);
    const size_t writable = pa_stream_writable_size(impl->stream);
    const pa_buffer_attr* granted = pa_stream_get_buffer_attr(impl->stream);
    const size_t target = granted == nullptr ? 0 : granted->tlength;
    // A block that fills most of the queue could never wait in it beside the next one
    const size_t block = granted == nullptr ? 0 : std::min<size_t>(granted->minreq, target / 2);
    const bool plays = granted != nullptr && impl->writtenBytes >= granted->prebuf;
    pa_threaded_mainloop_unlock(impl->mainloop);
    if (writable == static_cast<size_t>(-1) || target == 0 || !plays) return {};
    const size_t queued = target - std::min(writable, target);
    const float bytesPerMs = static_cast<float>(impl->sampleRate * impl->channels * static_cast<int>(sizeof(std::int16_t))) / 1000.0f;
    return {static_cast<float>(queued) / bytesPerMs, static_cast<float>(block) / bytesPerMs};
}

/**
 * Writes [frames] interleaved frames once the server has room for them; whether it did. [blocking] waits for it, as Android's
 * AudioTrack write does, at most [kMaximumBufferUsec]: the server's request for more ends the wait, and roomTimer does when none
 * comes. Without the timer a server that stopped asking kept the writing thread here for ever. The caller holds the renderer's
 * lifecycle lock and an output that is ready.
 */
bool writePlayback(LinuxAudioRenderer::Impl* impl, const std::int16_t* pcm, int frames, bool blocking) {
    const size_t bytes = static_cast<size_t>(frames) * static_cast<size_t>(impl->channels) * sizeof(std::int16_t);
    bool written = false;
    pa_threaded_mainloop_lock(impl->mainloop);
    const pa_usec_t giveUp = pa_rtclock_now() + kMaximumBufferUsec;
    while (impl->started && !impl->streamFailed && pa_stream_get_state(impl->stream) == PA_STREAM_READY) {
        const size_t writable = pa_stream_writable_size(impl->stream);
        if (writable != static_cast<size_t>(-1) && writable >= bytes) {
            written = pa_stream_write(impl->stream, pcm, bytes, nullptr, 0, PA_SEEK_RELATIVE) == 0;
            break;
        }
        if (!blocking || pa_rtclock_now() >= giveUp) break;
        pa_context_rttime_restart(impl->context, impl->roomTimer, giveUp);
        pa_threaded_mainloop_wait(impl->mainloop);
    }
    pa_threaded_mainloop_unlock(impl->mainloop);
    if (written) {
        impl->refusedSince.reset();
        impl->writtenBytes += bytes;
    }
    else if (blocking && !impl->refusedSince) impl->refusedSince = std::chrono::steady_clock::now();
    return written;
}
} // namespace

LinuxAudioRenderer::LinuxAudioRenderer() : impl(std::make_unique<Impl>()) {}
LinuxAudioRenderer::~LinuxAudioRenderer() { cleanup(); }

bool LinuxAudioRenderer::initialize(int sampleRate, int channels, int streams, int coupledStreams,
                                    const unsigned char* mapping, int mappingLength, int samplesPerFrame) {
    cleanup();
    std::unique_lock<std::mutex> lifecycle(impl->submitMutex);
    if (sampleRate < 8000 || sampleRate > 192000 || channels < 1 || channels > 8 || mapping == nullptr ||
        mappingLength != channels || streams < 1 || coupledStreams < 0 || coupledStreams > streams ||
        streams + coupledStreams > channels || samplesPerFrame < 1 || samplesPerFrame > kMaximumOpusFrames) return false;

    int opusError = OPUS_OK;
    impl->decoder = opus_multistream_decoder_create(sampleRate, channels, streams, coupledStreams, mapping, &opusError);
    impl->sampleRate = sampleRate;
    impl->sourceChannels = channels;
    impl->samplesPerFrame = samplesPerFrame;
    impl->sinkMatch.clear();
    impl->streamName = "DELOS GameStream";
    impl->foldable = true;
    if (opusError != OPUS_OK || impl->decoder == nullptr || !openPlayback(impl.get(), kConnectTimeoutUsec)) {
        lifecycle.unlock();
        cleanup();
        return false;
    }
    return true;
}

bool LinuxAudioRenderer::initializePcm(int sampleRate, int channels, const std::string& sinkMatch) {
    cleanup();
    std::unique_lock<std::mutex> lifecycle(impl->submitMutex);
    if (sampleRate < 8000 || sampleRate > 192000 || channels < 1 || channels > 8) return false;
    impl->sampleRate = sampleRate;
    impl->sourceChannels = channels;
    impl->sinkMatch = sinkMatch;
    impl->streamName = sinkMatch.empty() ? "DELOS PlayStation" : "DELOS DualSense haptics";
    impl->foldable = false;
    if (!openPlayback(impl.get(), kConnectTimeoutUsec)) {
        lifecycle.unlock();
        cleanup();
        return false;
    }
    return true;
}

bool LinuxAudioRenderer::start() {
    std::lock_guard<std::mutex> lifecycle(impl->submitMutex);
    if (!impl->open || impl->streamFailed) return false;
    impl->started = uncork(impl.get());
    return impl->started;
}

void LinuxAudioRenderer::stop() {
    if (impl == nullptr) return;
    // Before the lock: the playing thread takes it packet after packet, and starts no other one from here on
    impl->started = false;
    std::lock_guard<std::mutex> lifecycle(impl->submitMutex);
    if (!impl->open) return;
    pa_threaded_mainloop_lock(impl->mainloop);
    if (pa_operation* operation = pa_stream_cork(impl->stream, 1, nullptr, nullptr)) pa_operation_unref(operation);
    if (pa_operation* operation = pa_stream_flush(impl->stream, nullptr, nullptr)) pa_operation_unref(operation);
    pa_threaded_mainloop_unlock(impl->mainloop);
}

void LinuxAudioRenderer::cleanup() {
    if (impl == nullptr) return;
    impl->started = false;
    std::lock_guard<std::mutex> lifecycle(impl->submitMutex);
    closePlayback(impl.get());
    if (impl->decoder != nullptr) opus_multistream_decoder_destroy(impl->decoder);
    impl->decoder = nullptr;
    impl->sampleRate = 0;
    impl->channels = 0;
    impl->sourceChannels = 0;
    impl->reopenAt = {};
    for (auto* count : {&impl->packets, &impl->decodeFailures, &impl->framesWritten, &impl->framesDropped, &impl->underruns,
                        &impl->deviceMoves, &impl->losses, &impl->reopens}) count->store(0, std::memory_order_relaxed);
    impl->underrunsSeen = 0;
    impl->lossReason = 0;
    impl->peak = 0;
}

void LinuxAudioRenderer::submit(const unsigned char* packet, int length, const BeforePlay& beforePlay) {
    if (impl == nullptr || !impl->started || length < 0 || (length > 0 && packet == nullptr) || length > 65536) return;
    std::lock_guard<std::mutex> guard(impl->submitMutex);
    if (!impl->started) return;
    impl->packets.fetch_add(1, std::memory_order_relaxed);
    auto& pcm = impl->pcm;
    int frames = 0;
    if (!decodeOpus(impl->decoder, impl->sourceChannels, impl->samplesPerFrame, packet, length, pcm, frames)) {
        impl->decodeFailures.fetch_add(1, std::memory_order_relaxed);
        return;
    }
    if (frames == 0) return;
    int loudest = 0;
    for (const std::int16_t sample : pcm) loudest = std::max(loudest, std::abs(static_cast<int>(sample)));
    if (loudest > impl->peak.load(std::memory_order_relaxed)) impl->peak.store(loudest, std::memory_order_relaxed);
    bool written = false;
    if (outputReady(impl.get())) {
        if (beforePlay) {
            const std::uint64_t underruns = impl->underruns.load(std::memory_order_relaxed);
            beforePlay(pcm, queueOf(impl.get()), underruns != impl->underrunsSeen);
            impl->underrunsSeen = underruns;
            frames = static_cast<int>(pcm.size()) / impl->sourceChannels;
        }
        const std::int16_t* out = pcm.data();
        if (impl->sourceChannels != impl->channels) {
            impl->folded.resize(static_cast<size_t>(frames) * 2);
            surround::downmixToStereo(pcm.data(), frames, impl->sourceChannels, impl->folded.data());
            out = impl->folded.data();
        }
        // Waits for room as Android's AudioTrack write blocks (AndroidAudioRenderer.playDecodedAudio): the server's queue stays full
        // and the backlog waits in the stream core's queue, which cbAudioSubmit bounds as Android does (AudioBacklog). Dropping a packet
        // whenever the queue was full cut the sound in a steady pattern.
        written = writePlayback(impl.get(), out, frames, true);
    }
    (written ? impl->framesWritten : impl->framesDropped).fetch_add(static_cast<std::uint64_t>(frames), std::memory_order_relaxed);
}

LinuxAudioRenderer::Stats LinuxAudioRenderer::takeStats() {
    Stats stats;
    if (impl == nullptr) return stats;
    stats.sampleRate = impl->sampleRate;
    stats.channels = impl->channels;
    stats.packets = impl->packets.load(std::memory_order_relaxed);
    stats.decodeFailures = impl->decodeFailures.load(std::memory_order_relaxed);
    stats.framesWritten = impl->framesWritten.load(std::memory_order_relaxed);
    stats.framesDropped = impl->framesDropped.load(std::memory_order_relaxed);
    stats.underruns = impl->underruns.load(std::memory_order_relaxed);
    stats.peak = impl->peak.exchange(0, std::memory_order_relaxed);
    stats.deviceMoves = impl->deviceMoves.load(std::memory_order_relaxed);
    stats.losses = impl->losses.load(std::memory_order_relaxed);
    stats.reopens = impl->reopens.load(std::memory_order_relaxed);
    stats.lossReason = impl->lossReason;
    stats.open = impl->open;
    return stats;
}

bool LinuxAudioRenderer::submitPcm(const std::int16_t* pcm, int frames, bool blocking) {
    if (impl == nullptr || pcm == nullptr || frames <= 0 || !impl->started) return false;
    std::lock_guard<std::mutex> guard(impl->submitMutex);
    if (!impl->started || impl->decoder != nullptr || !outputReady(impl.get())) return false;
    // Blocking, the caller's playback loop is paced by the device; what finds no room in time is dropped rather than stall the caller
    return writePlayback(impl.get(), pcm, frames, blocking);
}

LinuxAudioRenderer::Queue LinuxAudioRenderer::pcmQueue() {
    std::lock_guard<std::mutex> guard(impl->submitMutex);
    return impl->started && impl->open && !impl->streamFailed ? queueOf(impl.get()) : Queue{};
}

std::string LinuxAudioRenderer::backendName() const {
    if (impl == nullptr) return "closed";
    std::lock_guard<std::mutex> lifecycle(impl->submitMutex);
    return impl->backend;
}

int LinuxAudioRenderer::streamChannels() const {
    return impl != nullptr && impl->open ? impl->sourceChannels.load() : 0;
}

bool LinuxAudioRenderer::decoderSmoke(int& decodedFrames, int& concealedFrames, std::uint64_t& checksum) {
    constexpr int sampleRate = 48000;
    constexpr int channels = 2;
    constexpr int frameSize = 960;
    constexpr int packets = 8;
    const unsigned char mapping[]{0, 1};
    int encoderError = OPUS_OK;
    OpusEncoder* encoder = opus_encoder_create(sampleRate, channels, OPUS_APPLICATION_AUDIO, &encoderError);
    if (encoderError != OPUS_OK || encoder == nullptr) return false;
    int decoderError = OPUS_OK;
    OpusMSDecoder* decoder = opus_multistream_decoder_create(sampleRate, channels, 1, 1, mapping, &decoderError);
    if (decoderError != OPUS_OK || decoder == nullptr) { opus_encoder_destroy(encoder); return false; }
    decodedFrames = 0;
    concealedFrames = 0;
    checksum = 1469598103934665603ULL;
    std::array<std::int16_t, frameSize * channels> input{};
    std::array<std::int16_t, frameSize * channels> output{};
    std::array<unsigned char, 4096> packet{};
    for (int index = 0; index < packets; ++index) {
        for (int frame = 0; frame < frameSize; ++frame) {
            const double phase = 2.0 * 3.141592653589793 * 440.0 * (index * frameSize + frame) / sampleRate;
            const auto value = static_cast<std::int16_t>(std::sin(phase) * 8000.0);
            input[frame * 2] = value;
            input[frame * 2 + 1] = value;
        }
        const int packetLength = opus_encode(encoder, input.data(), frameSize, packet.data(), static_cast<opus_int32>(packet.size()));
        if (packetLength < 0) { opus_multistream_decoder_destroy(decoder); opus_encoder_destroy(encoder); return false; }
        const int frames = opus_multistream_decode(decoder, packet.data(), packetLength, output.data(), frameSize, 0);
        if (frames <= 0) { opus_multistream_decoder_destroy(decoder); opus_encoder_destroy(encoder); return false; }
        ++decodedFrames;
        for (int sample = 0; sample < frames * channels; sample += 17) {
            const auto value = static_cast<std::uint16_t>(output[sample]);
            checksum = (checksum ^ value) * 1099511628211ULL;
        }
        if (index == 3) {
            const int concealed = opus_multistream_decode(decoder, nullptr, 0, output.data(), frameSize, 0);
            if (concealed <= 0) { opus_multistream_decoder_destroy(decoder); opus_encoder_destroy(encoder); return false; }
            ++concealedFrames;
            for (int sample = 0; sample < concealed * channels; sample += 17) {
                const auto value = static_cast<std::uint16_t>(output[sample]);
                checksum = (checksum ^ value) * 1099511628211ULL;
            }
        }
    }
    opus_multistream_decoder_destroy(decoder);
    opus_encoder_destroy(encoder);
    return decodedFrames == packets && concealedFrames == 1 && checksum != 1469598103934665603ULL;
}
