// libFuzzer: RTP and RTCP into the transport's real Receiver, with the picture thread behind it. The input is packets, each with two bytes before it:
// what it is, what the timer does after it, and its length. tools/xbox/fuzz-transport.sh
#include "../xs_transport_ldc.cpp"
#include "fuzz_answer.h"

static volatile uint32_t seen; // so that the reads below stay

static const xs_media kMedia = {
    [](void *, const xs_picture *p) {
        // Read as the decoder does
        uint32_t sum = 0;
        for (size_t i = 0; i < p->size; i++) sum += p->data[i];
        for (size_t i = 0; p->sps && i < p->sps_size; i++) sum += p->sps[i];
        for (size_t i = 0; p->pps && i < p->pps_size; i++) sum += p->pps[i];
        seen = sum;
        return sum % 7 != 3;
    },
    [](void *, const uint8_t *packet, size_t size, uint16_t) { seen = packet[0] + packet[size - 1]; }};

extern "C" int LLVMFuzzerTestOneInput(const uint8_t *data, size_t size) {
    static const rtc::Description answer(kAnswer, rtc::Description::Type::Answer);
    const xs_config config = {"", "", 20000000, nullptr, &kMedia, true, true, bool(size & 1), 0};
    auto receiver = std::make_shared<Receiver>(config, nullptr);
    receiver->setAnswer(answer);
    while (size > 2) {
        const bool control = data[0] & 0x80;
        const size_t length = std::min(size - 2, size_t((data[0] & 7) << 8 | data[1]));
        rtc::message_vector messages;
        auto bytes = reinterpret_cast<const std::byte *>(data + 2);
        messages.push_back(rtc::make_message(bytes, bytes + length, control ? rtc::Message::Control : rtc::Message::Binary));
        receiver->incoming(messages, nullptr);
        if (data[0] & 0x40) receiver->tick();
        if (data[0] & 0x20) { xs_second second; receiver->second(second); xs_picture_times times; receiver->takeTimes(times); }
        data += 2 + length;
        size -= 2 + length;
    }
    receiver->stop();
    return 0;
}
