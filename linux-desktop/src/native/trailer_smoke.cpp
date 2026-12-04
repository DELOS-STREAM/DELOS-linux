// SPDX-License-Identifier: GPL-3.0-or-later
// Native trailer smoke: delos-trailer-smoke SECONDS URL [SOUND_URL]. Decodes SECONDS of a real trailer (an HLS media playlist or
// a progressive file, plus an optional sound playlist) with the decoder the shell uses, converts every picture to BGRA and every
// block of sound to 16-bit samples, then seeks to the middle and decodes one picture there. Not part of the user package.
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <vector>

#include "trailer_decoder.h"

int main(int argc, char** argv) {
    if (argc < 3 || argc > 4) {
        std::fprintf(stderr, "Usage: %s SECONDS URL [SOUND_URL]\n", argv[0]);
        return 2;
    }
    const int64_t limitUs = static_cast<int64_t>(std::atof(argv[1]) * 1'000'000);
    std::vector<std::string> urls{argv[2]};
    if (argc == 4) urls.emplace_back(argv[3]);
    const auto started = std::chrono::steady_clock::now();
    TrailerDecoder decoder;
    std::string error;
    if (!decoder.open(urls, error)) {
        std::fprintf(stderr, "FAIL: open: %s\n", error.c_str());
        return 1;
    }
    const auto& info = decoder.info();
    const auto opened = std::chrono::steady_clock::now();
    std::vector<uint8_t> picture(static_cast<size_t>(info.width) * info.height * 4);
    std::vector<uint8_t> sound(64 * 1024);
    long frames = 0, samples = 0, lit = 0;
    int64_t lastVideoUs = -1, lastAudioUs = -1;
    auto drain = [&](bool video) -> bool {
        while (true) {
            int failure = 0;
            const int64_t pts = video ? decoder.receiveVideo(failure) : decoder.receiveAudio(failure);
            if (failure != 0) {
                std::fprintf(stderr, "FAIL: decode: %s\n", TrailerDecoder::describe(failure).c_str());
                return false;
            }
            if (pts == TrailerDecoder::kNeedInput || pts == TrailerDecoder::kEnd) return true;
            if (video) {
                if (!decoder.copyVideo(picture.data(), info.width * 4)) {
                    std::fprintf(stderr, "FAIL: picture conversion\n");
                    return false;
                }
                // A picture counts as lit when its centre pixel is not black
                const size_t centre = (static_cast<size_t>(info.height / 2) * info.width + info.width / 2) * 4;
                if (picture[centre] + picture[centre + 1] + picture[centre + 2] > 30) ++lit;
                ++frames;
                lastVideoUs = pts;
            } else {
                samples += decoder.copyAudio(sound.data(), static_cast<int>(sound.size())) / (2 * info.audioChannels);
                lastAudioUs = pts;
            }
        }
    };
    AVPacket* packet = nullptr;
    bool video = false;
    int64_t pts = 0;
    while (lastVideoUs < limitUs || (info.audioRate > 0 && lastAudioUs < limitUs)) {
        const int result = decoder.read(&packet, video, pts);
        if (result < 0) {
            std::fprintf(stderr, "FAIL: read: %s\n", TrailerDecoder::describe(result).c_str());
            return 1;
        }
        if (result == 0) break;
        const int sent = video ? decoder.sendVideo(packet) : decoder.sendAudio(packet);
        if (sent < 0 || !drain(video)) return 1;
    }
    const auto decoded = std::chrono::steady_clock::now();
    const int64_t middle = info.durationUs / 2;
    if (!decoder.seek(middle)) {
        std::fprintf(stderr, "FAIL: seek\n");
        return 1;
    }
    decoder.flushVideo();
    decoder.flushAudio();
    int64_t afterSeekUs = -1;
    while (afterSeekUs < 0) {
        const int result = decoder.read(&packet, video, pts);
        if (result <= 0) break;
        if (!video) {
            TrailerDecoder::freePacket(packet);
            continue;
        }
        if (decoder.sendVideo(packet) < 0) return 1;
        int failure = 0;
        const int64_t got = decoder.receiveVideo(failure);
        if (failure != 0) return 1;
        if (got != TrailerDecoder::kNeedInput && got != TrailerDecoder::kEnd) afterSeekUs = got;
    }
    using ms = std::chrono::milliseconds;
    std::printf("trailer %dx%d pixelAspect=%.3f duration=%.1fs sound=%dHz/%dch\n", info.width, info.height, info.pixelAspect,
                info.durationUs / 1e6, info.audioRate, info.audioChannels);
    std::printf("decoded %ld pictures (%ld lit, last at %.2fs) and %ld sample frames (last block at %.2fs)\n", frames, lit,
                lastVideoUs / 1e6, samples, lastAudioUs / 1e6);
    std::printf("open %ldms, decode %ldms; seek to %.1fs gave a picture at %.2fs\n",
                static_cast<long>(std::chrono::duration_cast<ms>(opened - started).count()),
                static_cast<long>(std::chrono::duration_cast<ms>(decoded - opened).count()), middle / 1e6, afterSeekUs / 1e6);
    const bool ok = frames > 0 && lit > 0 && (info.audioRate == 0 || samples > 0) && afterSeekUs >= 0;
    std::printf("%s\n", ok ? "PASS" : "FAIL");
    return ok ? 0 : 1;
}
