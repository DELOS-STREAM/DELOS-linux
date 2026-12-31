// libFuzzer: the console's answer (whole, or one line in one that is otherwise right) and its candidates, as the transport reads them. The first byte says
// which. Nothing goes on the network. tools/xbox/fuzz-transport.sh
#include "../xs_transport_ldc.cpp"
#include "fuzz_answer.h"

static void description(std::string text) {
    try {
        rtc::Description answer(text, rtc::Description::Type::Answer);
        const xs_config config = {"", "", 20000000, nullptr, nullptr, true, true, false, 0};
        Receiver(config, nullptr).setAnswer(answer);
        for (int i = 0; i < answer.mediaCount(); i++) {
            auto entry = answer.media(i);
            auto section = std::get_if<rtc::Description::Media *>(&entry);
            if (!section) continue;
            for (int type : (*section)->payloadTypes()) (*section)->rtpMap(type);
        }
    } catch (const std::exception &) {
    }
}

extern "C" int LLVMFuzzerTestOneInput(const uint8_t *data, size_t size) {
    if (size < 2) return 0;
    const std::string text(reinterpret_cast<const char *>(data + 1), size - 1);
    if (data[0] < 192) description(text);
    else if (data[0] < 224) {
        std::string answer = kAnswer;
        const size_t at = answer.find("m=video");
        description(answer.insert(answer.find("\r\n", at) + 2, text + "\r\n"));
    } else {
        try {
            rtc::Candidate candidate(text, "0");
            candidate.candidate();
        } catch (const std::exception &) {
        }
    }
    return 0;
}
