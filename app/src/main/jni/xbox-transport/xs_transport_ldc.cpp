// xs_transport on libdatachannel. The library does ICE, DTLS, SRTP and SCTP; packets are taken before its tracks (setMediaHandler on
// the connection), because its tracks only get SSRCs the answer names, and a console's answer may leave them out.
#include "xs_transport.h"

#include <rtc/rtc.hpp>

#include <array>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <map>
#include <mutex>
#include <set>
#include <string>
#include <thread>
#include <vector>

namespace {

using Lock = std::lock_guard<std::mutex>;

int64_t nowMs() {
    using namespace std::chrono;
    return duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count();
}

struct ChannelKind { const char *label; const char *protocol; };
constexpr std::array<ChannelKind, 4> kChannels{{{"message", "messageV1"}, {"control", "controlV1"}, {"input", "1.0"}, {"chat", "chatV1"}}};

constexpr auto kTick = std::chrono::milliseconds(20);
constexpr int64_t kKeyframeEveryMs = 1000;
constexpr size_t kMaxSources = 8;
constexpr size_t kMaxRtcp = 1100;

size_t copyText(const std::string &text, char *out, size_t capacity) {
    if (text.size() >= capacity) return 0;
    std::memcpy(out, text.c_str(), text.size() + 1);
    return text.size();
}

// Counts the received media and answers it with RTCP. Every member is guarded by [mutex]; packets are built under it and sent outside.
class Receiver final : public rtc::MediaHandler {
public:
    explicit Receiver(uint32_t bitsPerSecond) : bitsPerSecond(bitsPerSecond) { xs_video_init(&video); }

    void setAnswer(const rtc::Description &answer) {
        Lock lock(mutex);
        for (int i = 0; i < answer.mediaCount(); i++) {
            auto entry = answer.media(i);
            auto media = std::get_if<const rtc::Description::Media *>(&entry);
            if (!media) continue;
            const bool isVideo = (*media)->type() == "video";
            for (int type : (*media)->payloadTypes()) {
                if (!(*media)->hasPayloadType(type)) continue;
                auto map = (*media)->rtpMap(type);
                if (map->format == "rtx" || map->format == "RTX") {
                    for (const auto &format : map->fmtps) {
                        if (format.rfind("apt=", 0) == 0) retransmitted[uint8_t(type)] = uint8_t(std::atoi(format.c_str() + 4));
                    }
                } else if (isVideo) {
                    if (map->format == "H264") videoTypes.insert(uint8_t(type));
                } else {
                    audioTypes.insert(uint8_t(type));
                }
            }
        }
    }

    void setSender(std::shared_ptr<rtc::Track> newTrack) {
        Lock lock(mutex);
        track = std::move(newTrack);
    }

    void incoming(rtc::message_vector &messages, const rtc::message_callback &) override {
        const int64_t now = nowMs();
        rtc::binary answer;
        {
            Lock lock(mutex);
            for (const auto &message : messages) {
                auto data = reinterpret_cast<const uint8_t *>(message->data());
                if (message->type == rtc::Message::Control) rtcp(data, message->size(), now);
                else rtp(data, message->size(), now);
            }
            answer = feedback(now);
        }
        messages.clear(); // nothing goes on to the tracks
        send(answer);
    }

    void tick() {
        const int64_t now = nowMs();
        rtc::binary answer;
        {
            Lock lock(mutex);
            xs_video_tick(&video, now);
            answer = feedback(now);
        }
        send(answer);
    }

    // The once-a-second report and bitrate request; fills [out] with what this second brought
    void second(xs_second &out) {
        const int64_t now = nowMs();
        rtc::binary packet(kMaxRtcp);
        {
            Lock lock(mutex);
            auto bytes = reinterpret_cast<uint8_t *>(packet.data());
            size_t size = xs_rtcp_receiver_report(bytes, packet.size(), sources.data(), sourceCount, now);
            size += xs_rtcp_sdes(bytes + size, packet.size() - size, "delos");
            if (videoSsrc != 0) size += xs_rtcp_remb(bytes + size, packet.size() - size, videoSsrc, bitsPerSecond);
            packet.resize(size);

            const xs_video_totals &totals = video.totals;
            out = {};
            out.second = ++seconds;
            out.duration_ms = lastSecondMs == 0 ? 1000 : uint32_t(now - lastSecondMs);
            out.frames = uint32_t(totals.frames - lastTotals.frames);
            out.video_bytes = uint32_t(totals.bytes - lastTotals.bytes);
            out.packets_lost = uint32_t(totals.packets_lost - lastTotals.packets_lost);
            out.audio_packets = uint32_t(audioPackets - lastAudioPackets);
            out.audio_packets_total = audioPackets;
            out.unknown_packets_total = unknownPackets;
            out.keyframe_requests_total = keyframeRequests;
            out.nacks_total = nacks;
            out.video = totals;
            lastTotals = totals;
            lastAudioPackets = audioPackets;
            lastSecondMs = now;
        }
        send(packet);
    }

private:
    void rtp(const uint8_t *data, size_t size, int64_t now) {
        xs_rtp_packet packet;
        if (!xs_rtp_parse(data, size, &packet)) return;
        const bool isVideo = videoTypes.count(packet.payload_type) != 0;
        const auto original = retransmitted.find(packet.payload_type);
        if (isVideo && packet.ssrc != videoSsrc) {
            if (videoSsrc != 0) xs_video_restart(&video);
            videoSsrc = packet.ssrc;
        }
        if (auto source = sourceOf(packet.ssrc, audioTypes.count(packet.payload_type) ? 48000 : 90000)) xs_source_packet(source, &packet, now);
        if (isVideo) {
            xs_video_packet(&video, &packet, size, now);
        } else if (original != retransmitted.end()) {
            if (videoSsrc != 0 && videoTypes.count(original->second) && xs_rtx_unwrap(&packet, original->second)) {
                xs_video_packet(&video, &packet, size, now);
            }
        } else if (audioTypes.count(packet.payload_type)) {
            audioPackets++;
        } else {
            unknownPackets++;
        }
    }

    void rtcp(const uint8_t *data, size_t size, int64_t now) {
        while (size >= 8) { // a compound of packets, each with its length in 32-bit words less one
            const size_t length = 4 * (size_t(data[2] << 8 | data[3]) + 1);
            if (length > size) return;
            if (data[1] == 200 && length >= 28) {
                auto word = [&](size_t at) { return uint32_t(data[at]) << 24 | uint32_t(data[at + 1]) << 16 | uint32_t(data[at + 2]) << 8 | data[at + 3]; };
                for (size_t i = 0; i < sourceCount; i++) {
                    if (sources[i].ssrc == word(4)) xs_source_sender_report(&sources[i], word(8), word(12), now);
                }
            }
            data += length;
            size -= length;
        }
    }

    xs_source *sourceOf(uint32_t ssrc, uint32_t clockRate) {
        for (size_t i = 0; i < sourceCount; i++) if (sources[i].ssrc == ssrc) return &sources[i];
        if (sourceCount == sources.size()) return nullptr;
        auto source = &sources[sourceCount++];
        *source = {};
        source->ssrc = ssrc;
        source->clock_rate = clockRate;
        return source;
    }

    // Requests for missing packets and for a keyframe, when one is due
    rtc::binary feedback(int64_t now) {
        if (videoSsrc == 0) return {};
        std::array<uint16_t, 128> missing;
        const size_t count = xs_video_nacks(&video, missing.data(), missing.size(), now);
        const bool keyframe = video.wants_keyframe && now - lastKeyframeMs >= kKeyframeEveryMs;
        if (count == 0 && !keyframe) return {};
        rtc::binary packet(kMaxRtcp);
        auto bytes = reinterpret_cast<uint8_t *>(packet.data());
        size_t size = xs_rtcp_receiver_report(bytes, packet.size(), nullptr, 0, now); // a compound starts with a report
        size += xs_rtcp_nack(bytes + size, packet.size() - size, videoSsrc, missing.data(), count);
        nacks += uint32_t(count);
        if (keyframe) {
            size += xs_rtcp_pli(bytes + size, packet.size() - size, videoSsrc);
            size += xs_rtcp_fir(bytes + size, packet.size() - size, videoSsrc, uint8_t(keyframeRequests));
            keyframeRequests++;
            lastKeyframeMs = now;
        }
        packet.resize(size);
        return packet;
    }

    void send(const rtc::binary &packet) {
        if (packet.empty()) return;
        std::shared_ptr<rtc::Track> sender;
        {
            Lock lock(mutex);
            sender = track;
        }
        try {
            if (sender && sender->isOpen()) sender->send(packet.data(), packet.size());
        } catch (const std::exception &) {
            // The connection is going down; its state event tells
        }
    }

    std::mutex mutex;
    const uint32_t bitsPerSecond;
    std::shared_ptr<rtc::Track> track;
    std::set<uint8_t> videoTypes, audioTypes;
    std::map<uint8_t, uint8_t> retransmitted; // RTX payload type → the one it repeats
    xs_video video;
    uint32_t videoSsrc = 0;
    std::array<xs_source, kMaxSources> sources{};
    size_t sourceCount = 0;
    uint64_t audioPackets = 0, lastAudioPackets = 0, unknownPackets = 0;
    uint32_t keyframeRequests = 0, nacks = 0, seconds = 0;
    int64_t lastKeyframeMs = INT64_MIN / 2, lastSecondMs = 0;
    xs_video_totals lastTotals{};
};

// Hands events to the owner one at a time, and none after [stop]
class Events {
public:
    Events(const xs_events &events, void *user) : events(events), user(user) {}

    template <typename Call> void with(Call call) {
        Lock lock(mutex);
        if (!stopped) call(events, user);
    }

    void stop() {
        Lock lock(mutex);
        stopped = true;
    }

private:
    std::mutex mutex;
    bool stopped = false;
    const xs_events events;
    void *const user;
};

} // namespace

struct xs_transport {
    std::shared_ptr<Events> events;
    std::shared_ptr<Receiver> receiver;
    std::shared_ptr<rtc::PeerConnection> peer;
    std::shared_ptr<rtc::Track> audio, video;
    std::map<std::string, std::shared_ptr<rtc::DataChannel>> channels;

    std::mutex timerMutex;
    std::condition_variable timerWake;
    bool timerStop = false;
    std::thread timer;

    void runTimer() {
        auto next = std::chrono::steady_clock::now() + std::chrono::seconds(1);
        std::unique_lock<std::mutex> lock(timerMutex);
        while (!timerWake.wait_for(lock, kTick, [this] { return timerStop; })) {
            lock.unlock();
            if (video->isOpen()) {
                receiver->tick();
                if (std::chrono::steady_clock::now() >= next) {
                    next += std::chrono::seconds(1);
                    xs_second second;
                    receiver->second(second);
                    events->with([&](const xs_events &e, void *user) { e.second(user, &second); });
                }
            } else {
                next = std::chrono::steady_clock::now() + std::chrono::seconds(1);
            }
            lock.lock();
        }
    }

    ~xs_transport() {
        events->stop();
        {
            Lock lock(timerMutex);
            timerStop = true;
        }
        timerWake.notify_all();
        if (timer.joinable()) timer.join();
        receiver->setSender(nullptr);
        for (auto &[label, channel] : channels) channel->resetCallbacks();
        if (video) video->resetCallbacks();
        if (peer) {
            peer->resetCallbacks();
            peer->close();
        }
    }
};

static void connectEvents(xs_transport &t) {
    using Peer = rtc::PeerConnection;
    auto events = t.events;
    auto state = [events](xs_state value) { events->with([&](const xs_events &e, void *user) { e.state(user, value); }); };

    t.peer->onIceStateChange([state](Peer::IceState ice) {
        if (ice == Peer::IceState::Checking) state(XS_CHECKING);
        else if (ice == Peer::IceState::Connected) state(XS_PATH_FOUND);
    });
    t.peer->onStateChange([state](Peer::State value) {
        switch (value) {
            case Peer::State::Connected: state(XS_CONNECTED); break;
            case Peer::State::Disconnected: state(XS_DISCONNECTED); break;
            case Peer::State::Failed: state(XS_FAILED); break;
            case Peer::State::Closed: state(XS_CLOSED); break;
            default: break;
        }
    });
    t.peer->onLocalCandidate([events](rtc::Candidate candidate) {
        const std::string text = candidate.candidate(), mid = candidate.mid();
        events->with([&](const xs_events &e, void *user) { e.local_candidate(user, text.c_str(), mid.c_str()); });
    });
    t.peer->onGatheringStateChange([events](Peer::GatheringState value) {
        if (value != Peer::GatheringState::Complete) return;
        events->with([](const xs_events &e, void *user) { e.local_candidate(user, nullptr, nullptr); });
    });
    t.video->onOpen([state] { state(XS_SECURED); });
    for (auto &[label, channel] : t.channels) {
        channel->onOpen([events, label = label] {
            events->with([&](const xs_events &e, void *user) { e.channel_open(user, label.c_str()); });
        });
        channel->onMessage([](rtc::binary) {}, [events, label = label](std::string text) {
            events->with([&](const xs_events &e, void *user) { e.channel_text(user, label.c_str(), text.data(), text.size()); });
        });
    }
}

xs_transport *xs_create(const xs_config *config, const xs_events *events, void *user) try {
    auto t = std::make_unique<xs_transport>();
    t->events = std::make_shared<Events>(*events, user);
    t->receiver = std::make_shared<Receiver>(config->bits_per_second);

    rtc::Configuration settings; // no STUN or TURN server: host candidates only
    settings.disableAutoNegotiation = true;
    if (config->bind_address) settings.bindAddress = config->bind_address;
    t->peer = std::make_shared<rtc::PeerConnection>(settings);
    t->peer->setMediaHandler(t->receiver);
    t->audio = t->peer->addTrack(rtc::Description::Media(std::string(config->audio_section)));
    t->video = t->peer->addTrack(rtc::Description::Media(std::string(config->video_section)));
    t->receiver->setSender(t->video);
    for (const auto &kind : kChannels) {
        rtc::DataChannelInit init; // ordered and reliable; the stream ids follow from this order and the DTLS role
        init.protocol = kind.protocol;
        t->channels[kind.label] = t->peer->createDataChannel(kind.label, init);
    }
    connectEvents(*t);
    t->timer = std::thread([raw = t.get()] { raw->runTimer(); });
    return t.release();
} catch (const std::exception &) {
    return nullptr;
}

int xs_offer(xs_transport *t, char *out, size_t capacity) try {
    t->peer->setLocalDescription(rtc::Description::Type::Offer);
    auto offer = t->peer->localDescription();
    if (!offer) return -1;
    const size_t size = copyText(std::string(*offer), out, capacity);
    return size == 0 ? -1 : int(size);
} catch (const std::exception &) {
    return -1;
}

bool xs_set_answer(xs_transport *t, const char *sdp) try {
    rtc::Description answer(sdp, rtc::Description::Type::Answer);
    t->receiver->setAnswer(answer);
    t->peer->setRemoteDescription(std::move(answer));
    return true;
} catch (const std::exception &) {
    return false;
}

bool xs_add_remote_candidate(xs_transport *t, const char *candidate, const char *mid) try {
    t->peer->addRemoteCandidate(rtc::Candidate(candidate, mid));
    return true;
} catch (const std::exception &) {
    return false;
}

bool xs_send(xs_transport *t, const char *label, const void *data, size_t size, bool text) try {
    const auto found = t->channels.find(label);
    if (found == t->channels.end() || !found->second->isOpen()) return false;
    auto bytes = static_cast<const std::byte *>(data);
    // False only says that the message waits in the library's queue
    if (text) found->second->send(std::string(static_cast<const char *>(data), size));
    else found->second->send(bytes, size);
    return true;
} catch (const std::exception &) {
    return false;
}

bool xs_selected_path(xs_transport *t, char *local, size_t localSize, char *remote, size_t remoteSize) try {
    rtc::Candidate ours, theirs;
    if (!t->peer->getSelectedCandidatePair(&ours, &theirs)) return false;
    return copyText(ours.candidate(), local, localSize) != 0 && copyText(theirs.candidate(), remote, remoteSize) != 0;
} catch (const std::exception &) {
    return false;
}

void xs_destroy(xs_transport *t) { delete t; }
