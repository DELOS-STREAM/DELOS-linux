// The transport against a second peer of the same library on this computer (127.0.0.1 only), which plays the console: it answers the offer
// as the passive DTLS side, sends H.264 packets with some left out, repeats what is asked for on the retransmission payload, and checks the
// four channels and the RTCP it receives. tools/xbox/test-transport.sh
#include "../xs_transport.h"

#include <rtc/rtc.hpp>

#include <atomic>
#include <chrono>
#include <cstdio>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

using namespace std::chrono_literals;

static std::atomic<int> failures{0};
#define CHECK(condition) do { if (!(condition)) { printf("FAILED: %s (line %d)\n", #condition, __LINE__); failures++; } } while (0)

template <typename Condition> static bool until(Condition condition, std::chrono::milliseconds limit) {
    for (auto end = std::chrono::steady_clock::now() + limit; std::chrono::steady_clock::now() < end; std::this_thread::sleep_for(5ms)) {
        if (condition()) return true;
    }
    return condition();
}

struct Client {
    std::mutex mutex;
    std::vector<std::string> candidates, open, texts;
    std::vector<int> states;
    std::vector<xs_second> seconds;
    std::atomic<bool> gathered{false};
    bool has(int state) { std::lock_guard<std::mutex> lock(mutex); for (int s : states) if (s == state) return true; return false; }
};

// The console's side of the media: counts RTCP and answers retransmission requests. Packets come from the library's thread
struct Feedback : rtc::MediaHandler {
    std::atomic<int> reports{0}, bitrate{0}, keyframes{0}, repeated{0};
    std::shared_ptr<rtc::Track> track;
    void incoming(rtc::message_vector &messages, const rtc::message_callback &send) override;
};

static rtc::binary videoPacket(uint16_t sequence, uint32_t timestamp, bool marker, const std::vector<uint8_t> &payload, uint8_t type, uint32_t ssrc) {
    std::vector<uint8_t> p = {0x80, uint8_t(type | (marker ? 0x80 : 0)), uint8_t(sequence >> 8), uint8_t(sequence), uint8_t(timestamp >> 24), uint8_t(timestamp >> 16),
                              uint8_t(timestamp >> 8), uint8_t(timestamp), uint8_t(ssrc >> 24), uint8_t(ssrc >> 16), uint8_t(ssrc >> 8), uint8_t(ssrc)};
    p.insert(p.end(), payload.begin(), payload.end());
    auto bytes = reinterpret_cast<const std::byte *>(p.data());
    return rtc::binary(bytes, bytes + p.size());
}

void Feedback::incoming(rtc::message_vector &messages, const rtc::message_callback &) {
    static std::atomic<uint16_t> rtxSequence{0};
    for (const auto &message : messages) {
        if (message->type != rtc::Message::Control) continue;
        auto data = reinterpret_cast<const uint8_t *>(message->data());
        for (size_t at = 0; at + 4 <= message->size();) {
            const size_t length = 4 * (size_t(data[at + 2] << 8 | data[at + 3]) + 1);
            const int kind = data[at] & 0x1F, type = data[at + 1];
            if (type == 201 && kind > 0) reports++;
            if (type == 206 && kind == 15) bitrate = int((uint32_t(data[at + 17] & 3) << 16 | data[at + 18] << 8 | data[at + 19]) << (data[at + 17] >> 2));
            if (type == 206 && kind == 1) keyframes++;
            if (type == 205 && kind == 1) {
                for (size_t f = at + 12; f + 4 <= at + length; f += 4) {
                    const uint16_t first = uint16_t(data[f] << 8 | data[f + 1]), mask = uint16_t(data[f + 2] << 8 | data[f + 3]);
                    for (int i = 0; i <= 16; i++) {
                        if (i > 0 && !(mask >> (i - 1) & 1)) continue;
                        const uint16_t wanted = uint16_t(first + i);
                        // Packet n belongs to frame n / 4 (see main); its original number leads the payload (RFC 4588)
                        auto packet = videoPacket(rtxSequence++, uint32_t(wanted / 4) * 1500, wanted % 4 == 3,
                                                  {uint8_t(wanted >> 8), uint8_t(wanted), 0x41, 1}, 125, 43);
                        track->send(packet); // [send] would put it on the data path of a connection-wide handler
                        repeated++;
                    }
                }
            }
            at += length;
        }
    }
    messages.clear();
}

int main() {
    const xs_events events = {
        [](void *u, xs_state s) { auto c = static_cast<Client *>(u); std::lock_guard<std::mutex> l(c->mutex); c->states.push_back(s); },
        [](void *u, const char *candidate, const char *) {
            auto c = static_cast<Client *>(u);
            if (!candidate) { c->gathered = true; return; }
            std::lock_guard<std::mutex> l(c->mutex); c->candidates.push_back(candidate);
        },
        [](void *u, const char *label) { auto c = static_cast<Client *>(u); std::lock_guard<std::mutex> l(c->mutex); c->open.push_back(label); },
        [](void *u, const char *label, const char *text, size_t size) {
            auto c = static_cast<Client *>(u); std::lock_guard<std::mutex> l(c->mutex); c->texts.push_back(std::string(label) + ":" + std::string(text, size)); },
        [](void *u, const xs_second *s) { auto c = static_cast<Client *>(u); std::lock_guard<std::mutex> l(c->mutex); c->seconds.push_back(*s); },
    };
    const xs_config config = {
        "m=audio 9 UDP/TLS/RTP/SAVPF 111\r\nc=IN IP4 0.0.0.0\r\na=mid:0\r\na=recvonly\r\na=rtcp-mux\r\na=rtpmap:111 opus/48000/2\r\n",
        "m=video 9 UDP/TLS/RTP/SAVPF 127 125\r\nc=IN IP4 0.0.0.0\r\nb=AS:20000\r\na=mid:1\r\na=recvonly\r\na=rtcp-mux\r\na=rtpmap:127 H264/90000\r\n"
        "a=rtcp-fb:127 nack\r\na=fmtp:127 packetization-mode=1;profile-level-id=4d001f\r\na=rtpmap:125 rtx/90000\r\na=fmtp:125 apt=127\r\n",
        20000000, "127.0.0.1"};
    Client client;
    xs_transport *transport = xs_create(&config, &events, &client);
    CHECK(transport != nullptr);
    if (!transport) return 1;

    char text[16384];
    CHECK(xs_offer(transport, text, sizeof(text)) > 0);
    std::string offer = text;
    // As XboxOffer does: we take the active DTLS side
    for (size_t at; (at = offer.find("a=setup:actpass")) != std::string::npos;) offer.replace(at, 15, "a=setup:active");
    CHECK(!xs_send(transport, "message", "x", 1, true)); // nothing is open yet
    CHECK(!xs_set_answer(transport, "nonsense"));

    // The console
    rtc::Configuration settings;
    settings.bindAddress = "127.0.0.1";
    settings.disableAutoNegotiation = true;
    auto console = std::make_shared<rtc::PeerConnection>(settings);
    auto feedback = std::make_shared<Feedback>();
    std::mutex consoleMutex;
    std::vector<std::shared_ptr<rtc::DataChannel>> channels;
    std::vector<std::string> received;
    console->onDataChannel([&](std::shared_ptr<rtc::DataChannel> channel) {
        std::lock_guard<std::mutex> lock(consoleMutex);
        channels.push_back(channel);
        auto raw = channel.get();
        channel->onMessage([&, raw](rtc::binary data) { std::lock_guard<std::mutex> l(consoleMutex); received.push_back(raw->label() + ":bytes " + std::to_string(data.size())); },
            [&, raw](std::string data) {
                { std::lock_guard<std::mutex> l(consoleMutex); received.push_back(raw->label() + ":" + data); }
                if (data == "handshake") raw->send(std::string("ack \xC5\x99"));
            });
    });
    rtc::Description::Video video("1", rtc::Description::Direction::SendOnly);
    video.addH264Codec(127);
    video.addRtxCodec(125, 127, 90000);
    video.addSSRC(42, "console");
    rtc::Description::Audio audio("0", rtc::Description::Direction::SendOnly);
    audio.addOpusCodec(111);
    auto audioTrack = console->addTrack(audio);
    auto videoTrack = console->addTrack(video);
    feedback->track = videoTrack;
    console->setMediaHandler(feedback);
    console->setRemoteDescription(rtc::Description(offer, "offer"));
    console->setLocalDescription(rtc::Description::Type::Answer);
    until([&] { return console->gatheringState() == rtc::PeerConnection::GatheringState::Complete && client.gathered; }, 5000ms);

    // The answer without SSRCs: ours must not need them
    std::string answer, line;
    for (char c : std::string(*console->localDescription())) {
        line += c;
        if (c != '\n') continue;
        if (line.rfind("a=ssrc", 0) != 0 && line.rfind("a=candidate", 0) != 0) answer += line;
        line.clear();
    }
    CHECK(answer.find("a=setup:passive") != std::string::npos);
    CHECK(xs_set_answer(transport, answer.c_str()));
    for (const auto &candidate : console->localDescription()->candidates()) CHECK(xs_add_remote_candidate(transport, candidate.candidate().c_str(), "0"));
    for (const auto &candidate : client.candidates) console->addRemoteCandidate(rtc::Candidate(candidate, "0"));

    CHECK(until([&] { std::lock_guard<std::mutex> l(client.mutex); return client.open.size() == 4; }, 10000ms));
    CHECK(client.has(XS_PATH_FOUND) && client.has(XS_SECURED) && client.has(XS_CONNECTED));
    char ours[512], theirs[512];
    CHECK(xs_selected_path(transport, ours, sizeof(ours), theirs, sizeof(theirs)) && std::string(theirs).find("127.0.0.1") != std::string::npos);
    CHECK(xs_send(transport, "message", "handshake", 9, true));
    CHECK(xs_send(transport, "input", "\x08\0\0", 3, false));
    CHECK(until([&] { std::lock_guard<std::mutex> l(client.mutex); return client.texts.size() == 1 && client.texts[0] == "message:ack \xC5\x99"; }, 3000ms));
    {
        std::lock_guard<std::mutex> lock(consoleMutex);
        const char *labels[] = {"message", "control", "input", "chat"};
        const char *protocols[] = {"messageV1", "controlV1", "1.0", "chatV1"};
        CHECK(channels.size() == 4);
        for (const auto &channel : channels) {
            const int stream = channel->stream().value_or(99); // even ids in the order they were made
            CHECK(stream % 2 == 0 && stream < 8 && channel->label() == labels[stream / 2] && channel->protocol() == protocols[stream / 2]);
        }
    }
    CHECK(until([&] { std::lock_guard<std::mutex> l(consoleMutex); return received.size() == 2; }, 3000ms));

    // Four packets a frame, 300 frames at 125 a second; every 50th packet is left out, which only a retransmission repairs
    const std::vector<uint8_t> sps = {0x67, 0x64, 0x00, 0x28, 0xac, 0xd9, 0x40, 0x78, 0x02, 0x27, 0xe5, 0xc0, 0x44, 0x00, 0x00, 0x03, 0x00, 0x04, 0x00, 0x00, 0x03, 0x00, 0xf0, 0x3c, 0x60, 0xc6, 0x58};
    std::vector<uint8_t> slice(1000, 1);
    int leftOut = 0;
    CHECK(until([&] { return videoTrack->isOpen(); }, 3000ms));
    for (int n = 0; n < 1200; n++) {
        if (n % 50 == 49 && n < 1150) { leftOut++; continue; }
        slice[0] = n % 4 == 1 && n < 4 ? 0x65 : 0x41;
        auto packet = videoPacket(uint16_t(n), uint32_t(n / 4) * 1500, n % 4 == 3, n == 0 ? sps : slice, 127, 42);
        videoTrack->send(packet);
        if (n % 4 == 3) std::this_thread::sleep_for(8ms);
    }
    CHECK(until([&] { std::lock_guard<std::mutex> l(client.mutex); return !client.seconds.empty() && client.seconds.back().video.frames == 300; }, 3000ms));
    {
        std::lock_guard<std::mutex> lock(client.mutex);
        const xs_second last = client.seconds.empty() ? xs_second{} : client.seconds.back();
        printf("loop_test: %llu frames, %llu damaged, %llu lost, %llu repaired of %d left out, %d x %d\n", (unsigned long long)last.video.frames,
               (unsigned long long)last.video.frames_damaged, (unsigned long long)last.video.packets_lost, (unsigned long long)last.video.packets_recovered,
               leftOut, last.video.sps.width, last.video.sps.height);
        CHECK(last.video.packets_recovered >= uint64_t(leftOut) && last.video.packets_lost == 0 && last.video.frames_damaged == 0);
        CHECK(last.video.sps.width == 1920 && last.video.sps.height == 1080 && last.video.keyframes == 1);
        uint64_t frames = 0, bytes = 0;
        for (const auto &second : client.seconds) { frames += second.frames; bytes += second.video_bytes; }
        CHECK(frames == last.video.frames && bytes == last.video.bytes);
    }
    CHECK(feedback->reports >= 2);
    CHECK(feedback->bitrate == 20000000);
    CHECK(feedback->repeated >= leftOut);

    // The console goes away; closing ends all events
    console->close();
    CHECK(until([&] { return client.has(XS_DISCONNECTED) || client.has(XS_CLOSED); }, 5000ms));
    xs_destroy(transport);
    const size_t before = client.states.size() + client.seconds.size();
    std::this_thread::sleep_for(1200ms);
    CHECK(client.states.size() + client.seconds.size() == before);

    // Closed at every early moment as well
    for (int stage = 0; stage < 2; stage++) {
        Client other;
        xs_transport *early = xs_create(&config, &events, &other);
        if (stage == 1) xs_offer(early, text, sizeof(text));
        xs_destroy(early);
    }
    printf(failures == 0 ? "loop_test: all passed\n" : "loop_test: %d failed\n", failures.load());
    return failures != 0;
}
