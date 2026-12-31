// Closes the transport at every moment while everything runs: pictures into a slow decoder, sound, channel texts, rumbles, controllers from other threads. What the
// events were given is freed right after xs_destroy, so that a late one shows (the sanitizers watch). The peer is on 127.0.0.1. tools/xbox/test-transport.sh
#include "../xs_transport.h"

#include <rtc/rtc.hpp>

#include <atomic>
#include <chrono>
#include <cstdio>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

using namespace std::chrono_literals;

static int failures = 0;
#define CHECK(condition) do { if (!(condition)) { printf("FAILED: %s (line %d)\n", #condition, __LINE__); failures++; } } while (0)

struct Owner {
    std::mutex mutex;
    std::vector<std::string> candidates;
    std::atomic<bool> gathered{false};
    std::atomic<int> open{0}, pictures{0};
    std::string touched; // written by every event: one after the end writes into freed memory
    void touch() { std::lock_guard<std::mutex> lock(mutex); touched = std::string(100, 'x'); }
};
static Owner *of(void *user) { return static_cast<Owner *>(user); }

static rtc::binary packet(uint16_t sequence, uint32_t timestamp, bool marker, std::vector<uint8_t> payload, uint8_t type, uint8_t ssrc) {
    std::vector<uint8_t> p = {0x80, uint8_t(type | (marker ? 0x80 : 0)), uint8_t(sequence >> 8), uint8_t(sequence), uint8_t(timestamp >> 24), uint8_t(timestamp >> 16),
                              uint8_t(timestamp >> 8), uint8_t(timestamp), 0, 0, 0, ssrc};
    p.insert(p.end(), payload.begin(), payload.end());
    auto bytes = reinterpret_cast<const std::byte *>(p.data());
    return rtc::binary(bytes, bytes + p.size());
}

// One connection, closed [wait] after it was made; [connected]: only once its channels are open
static bool round(bool connected, std::chrono::microseconds wait) {
    const xs_events events = {
        [](void *u, xs_state) { of(u)->touch(); },
        [](void *u, const char *candidate, const char *) {
            of(u)->touch();
            if (!candidate) { of(u)->gathered = true; return; }
            std::lock_guard<std::mutex> lock(of(u)->mutex);
            of(u)->candidates.push_back(candidate);
        },
        [](void *u, const char *) { of(u)->touch(); of(u)->open++; },
        [](void *u, const char *, const char *, size_t) { of(u)->touch(); },
        [](void *u, const xs_second *) { of(u)->touch(); },
        [](void *u, const xs_input_feedback *) { of(u)->touch(); },
        [](void *u) { of(u)->touch(); },
    };
    const xs_media media = {
        [](void *u, const xs_picture *) { of(u)->touch(); std::this_thread::sleep_for(8ms); of(u)->touch(); return ++of(u)->pictures % 50 != 0; },
        [](void *u, const uint8_t *, size_t, uint16_t) { of(u)->touch(); }};
    const xs_config config = {
        "m=audio 9 UDP/TLS/RTP/SAVPF 111\r\nc=IN IP4 0.0.0.0\r\na=mid:0\r\na=recvonly\r\na=rtcp-mux\r\na=rtpmap:111 opus/48000/2\r\n",
        "m=video 9 UDP/TLS/RTP/SAVPF 127\r\nc=IN IP4 0.0.0.0\r\na=mid:1\r\na=recvonly\r\na=rtcp-mux\r\na=rtpmap:127 H264/90000\r\na=fmtp:127 packetization-mode=1;profile-level-id=4d001f\r\n",
        20000000, "127.0.0.1", &media, true, true, true, 0};
    auto owner = std::make_unique<Owner>();
    xs_transport *transport = xs_create(&config, &events, owner.get());
    char text[16384];
    if (!transport || xs_offer(transport, text, sizeof(text)) <= 0) return false;
    std::string offer = text;
    for (size_t at; (at = offer.find("a=setup:actpass")) != std::string::npos;) offer.replace(at, 15, "a=setup:active");

    rtc::Configuration settings;
    settings.bindAddress = "127.0.0.1";
    settings.disableAutoNegotiation = true;
    rtc::PeerConnection console(settings);
    std::mutex channelsMutex;
    std::vector<std::shared_ptr<rtc::DataChannel>> channels;
    console.onDataChannel([&](std::shared_ptr<rtc::DataChannel> channel) { std::lock_guard<std::mutex> lock(channelsMutex); channels.push_back(channel); });
    rtc::Description::Video video("1", rtc::Description::Direction::SendOnly);
    video.addH264Codec(127);
    video.addSSRC(42, "console");
    rtc::Description::Audio audio("0", rtc::Description::Direction::SendOnly);
    audio.addOpusCodec(111);
    audio.addSSRC(43, "console");
    auto sound = console.addTrack(audio), picture = console.addTrack(video);
    console.setRemoteDescription(rtc::Description(offer, "offer"));
    console.setLocalDescription(rtc::Description::Type::Answer);
    for (int i = 0; i < 400 && !(owner->gathered && console.gatheringState() == rtc::PeerConnection::GatheringState::Complete); i++) std::this_thread::sleep_for(5ms);
    CHECK(xs_set_answer(transport, std::string(*console.localDescription()).c_str()));
    {
        std::lock_guard<std::mutex> lock(owner->mutex);
        for (const auto &candidate : owner->candidates) console.addRemoteCandidate(rtc::Candidate(candidate, "0"));
    }

    std::atomic<bool> running{true};
    std::thread sender([&] {
        const std::vector<uint8_t> parameters = {24, 0, 13, 0x67, 0x42, 0x80, 0x1f, 0xda, 0x01, 0x40, 0x16, 0xe8, 0x06, 0xd0, 0xa1, 0x35, 0, 4, 0x68, 0xce, 0x3c, 0x80};
        const uint8_t rumble[] = {0x80, 0, 0, 0, 80, 40, 20, 10, 100, 0, 0, 0, 0};
        uint16_t number = 0;
        for (uint32_t frame = 0; running; frame++) {
            try {
                if (picture->isOpen()) {
                    const bool key = frame % 20 == 0;
                    if (key) picture->send(packet(number++, frame * 1500, false, parameters, 127, 42));
                    picture->send(packet(number++, frame * 1500, false, std::vector<uint8_t>(900, key ? 0x65 : 0x41), 127, 42));
                    if (frame % 37 == 5) number++; // lost
                    picture->send(packet(number++, frame * 1500, true, std::vector<uint8_t>(900, key ? 0x65 : 0x41), 127, 42));
                    sound->send(packet(uint16_t(frame), frame * 960, false, {0xFC, 1, 2}, 111, 43));
                }
                std::lock_guard<std::mutex> lock(channelsMutex);
                for (const auto &channel : channels) if (channel->isOpen()) {
                    if (channel->label() == "input") channel->send(reinterpret_cast<const std::byte *>(rumble), sizeof(rumble));
                    if (channel->label() == "message") channel->send(std::string("text"));
                }
            } catch (const std::exception &) {} // the other side is closing
            std::this_thread::sleep_for(1ms);
        }
    });
    bool reached = !connected;
    for (int i = 0; connected && i < 2000 && !(reached = owner->open == 4 && owner->pictures > 0); i++) std::this_thread::sleep_for(5ms);
    std::thread calls([&, transport] {
        // Every call the app makes from its other threads; it stops them before the end, as NativeXboxTransport's lock does
        xs_set_controller_present(transport, 0, true);
        xs_start_input(transport);
        const auto until = std::chrono::steady_clock::now() + wait;
        for (int i = 0; std::chrono::steady_clock::now() < until; i++) {
            const xs_pad pad = {uint16_t(i % 2 ? 0x10 : 0), 0, 0, int16_t(i), 0, 0, 0};
            xs_set_controller(transport, 0, &pad);
            xs_set_decode_time(transport, uint32_t(i % 20));
            xs_keep_awake(transport);
            xs_send(transport, "message", "hello", 5, true);
            char ours[512], theirs[512];
            xs_selected_path(transport, ours, sizeof(ours), theirs, sizeof(theirs));
            std::this_thread::sleep_for(300us);
        }
    });
    calls.join();
    xs_destroy(transport);
    owner.reset(); // at once: whatever comes now writes into freed memory
    std::this_thread::sleep_for(30ms); // the peer still sends
    running = false;
    sender.join();
    console.close();
    return reached;
}

int main() {
    int connected = 0;
    // From the first check of the network to a stream that runs
    for (int i = 0; i < 12; i++) round(false, std::chrono::microseconds(i * i * 700));
    for (int i = 0; i < 12; i++) connected += round(true, std::chrono::microseconds(i * 3100));
    CHECK(connected == 12);
    printf(failures == 0 ? "close_test: all passed\n" : "close_test: %d failed\n", failures);
    return failures != 0;
}
