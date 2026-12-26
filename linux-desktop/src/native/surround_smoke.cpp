// SPDX-License-Identifier: GPL-3.0-or-later
// Surround sound check (DELOS-STREAM/DELOS-android#176). Without arguments: the 5.1 and 7.1 channel maps and the stereo fold, no sound
// server. With --sink NAME --sink-channels N: a 5.1 and a 7.1 test signal (one tone per speaker) encoded as Sunshine's Opus
// multistream, played through LinuxAudioRenderer into the sink (a null sink) and recorded from its monitor, so each speaker's tone
// must come out on that speaker; a stereo sink must get DELOS's own fold. Not part of the user package.
#include "linux_audio_renderer.h"
#include "surround_layout.h"

#include <opus/opus_multistream.h>
#include <pulse/simple.h>

#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <thread>
#include <vector>

namespace {
int failures = 0;

void expect(bool condition, const std::string& what) {
    std::printf("[surround smoke] %s: %s\n", condition ? "ok" : "FAILED", what.c_str());
    if (!condition) ++failures;
}

std::string mapText(int channels) {
    pa_channel_map map;
    if (!surround::channelMap(channels, map)) return "none";
    char text[PA_CHANNEL_MAP_SNPRINT_MAX];
    return pa_channel_map_snprint(text, sizeof(text), &map);
}

void layoutChecks() {
    expect(mapText(2) == "front-left,front-right", "stereo map " + mapText(2));
    expect(mapText(4) == "front-left,front-right,rear-left,rear-right", "quad map " + mapText(4));
    expect(mapText(6) == "front-left,front-right,front-center,lfe,rear-left,rear-right", "5.1 map " + mapText(6));
    expect(mapText(8) == "front-left,front-right,front-center,lfe,rear-left,rear-right,side-left,side-right", "7.1 map " + mapText(8));
    expect(mapText(3) == "none" && mapText(7) == "none", "3 and 7 channels refused, as Android refuses them");

    // One speaker at a time through the fold: the left speakers reach only the left, the centre and LFE both at -3 dB
    constexpr std::int16_t loud = 10000;
    const auto fold = [](int channels, int speaker) {
        std::vector<std::int16_t> in(static_cast<size_t>(channels), 0), out(2);
        in[static_cast<size_t>(speaker)] = loud;
        surround::downmixToStereo(in.data(), 1, channels, out.data());
        return std::make_pair(static_cast<int>(out[0]), static_cast<int>(out[1]));
    };
    const int third = static_cast<int>(std::lround(loud * surround::kMinus3Db));
    expect(fold(8, 0) == std::make_pair(10000, 0) && fold(8, 1) == std::make_pair(0, 10000), "fronts stay on their side");
    expect(fold(6, 2) == std::make_pair(third, third) && fold(6, 3) == std::make_pair(third, third), "centre and LFE on both sides at -3 dB");
    expect(fold(8, 4) == std::make_pair(third, 0) && fold(8, 6) == std::make_pair(third, 0), "rear and side left fold to the left");
    expect(fold(8, 5) == std::make_pair(0, third) && fold(8, 7) == std::make_pair(0, third), "rear and side right fold to the right");
    std::vector<std::int16_t> full(8, 32767), folded(2);
    surround::downmixToStereo(full.data(), 1, 8, folded.data());
    expect(folded[0] == 32767 && folded[1] == 32767, "a full-scale frame clamps instead of wrapping");
    expect(surround::foldsToStereo(6, 2) && surround::foldsToStereo(8, 1) && !surround::foldsToStereo(8, 8) &&
           !surround::foldsToStereo(6, 8) && !surround::foldsToStereo(2, 2) && !surround::foldsToStereo(6, 0),
           "only a surround stream on a stereo or mono sink folds");
}

// One tone per speaker in WAVE order; LFE low
constexpr double kTone[8] = {440, 660, 880, 110, 1100, 1320, 1540, 1760};
constexpr int kRate = 48000;
/** How much louder (power, 10 dB) a tone must be where it belongs than where it does not: Opus coding noise stays well below it,
 * a wrong route (the same tone at 0 or -3 dB) far above. */
constexpr double kSeparation = 10;

double goertzel(const std::vector<std::int16_t>& pcm, int channels, int channel, double frequency) {
    const double coefficient = 2 * std::cos(2 * M_PI * frequency / kRate);
    double s1 = 0, s2 = 0;
    for (size_t i = static_cast<size_t>(channel); i < pcm.size(); i += static_cast<size_t>(channels)) {
        const double s0 = pcm[i] + coefficient * s1 - s2;
        s2 = s1;
        s1 = s0;
    }
    return s1 * s1 + s2 * s2 - coefficient * s1 * s2;
}

/** Plays a [channels] test signal into [sink] and returns what its monitor recorded, [sinkChannels] in surround::channelMap order. */
std::vector<std::int16_t> playAndRecord(int channels, const std::string& sink, int sinkChannels, std::string& backend) {
    // Sunshine's multistream layouts (moonlight-common-c hands the renderer the host's): 5.1 and 7.1
    const unsigned char mapping51[]{0, 1, 4, 5, 2, 3};
    const unsigned char mapping71[]{0, 1, 4, 5, 6, 7, 2, 3};
    const int streams = channels == 6 ? 4 : 5, coupled = channels == 6 ? 2 : 3;
    const unsigned char* mapping = channels == 6 ? mapping51 : mapping71;
    int error = OPUS_OK;
    OpusMSEncoder* encoder = opus_multistream_encoder_create(kRate, channels, streams, coupled, mapping, OPUS_APPLICATION_AUDIO, &error);
    if (encoder == nullptr || error != OPUS_OK) return {};
    opus_multistream_encoder_ctl(encoder, OPUS_SET_BITRATE(96000 * streams));

    pa_sample_spec spec{PA_SAMPLE_S16LE, kRate, static_cast<std::uint8_t>(sinkChannels)};
    pa_channel_map recordMap;
    if (!surround::channelMap(sinkChannels, recordMap)) pa_channel_map_init_auto(&recordMap, sinkChannels, PA_CHANNEL_MAP_DEFAULT);
    const std::string monitor = sink + ".monitor";
    pa_simple* recorder = pa_simple_new(nullptr, "DELOS surround smoke", PA_STREAM_RECORD, monitor.c_str(), "monitor", &spec, &recordMap,
                                        nullptr, &error);
    if (recorder == nullptr) { opus_multistream_encoder_destroy(encoder); return {}; }

    setenv("PULSE_SINK", sink.c_str(), 1);
    LinuxAudioRenderer renderer;
    std::vector<std::int16_t> recorded;
    if (renderer.initialize(kRate, channels, streams, coupled, mapping, channels, kRate / 100) && renderer.start()) {
        backend = renderer.backendName();
        std::atomic_bool playing{true};
        std::thread player([&] {
            constexpr int frame = 480; // 10 ms
            std::vector<std::int16_t> pcm(static_cast<size_t>(frame * channels));
            std::vector<unsigned char> packet(4000);
            const auto begin = std::chrono::steady_clock::now();
            for (int index = 0; playing && index < 200; ++index) {
                for (int f = 0; f < frame; ++f) {
                    const double t = static_cast<double>(index * frame + f) / kRate;
                    for (int c = 0; c < channels; ++c) pcm[static_cast<size_t>(f * channels + c)] = static_cast<std::int16_t>(6000 * std::sin(2 * M_PI * kTone[c] * t));
                }
                const int length = opus_multistream_encode(encoder, pcm.data(), frame, packet.data(), static_cast<opus_int32>(packet.size()));
                if (length > 0) renderer.submit(packet.data(), length);
                std::this_thread::sleep_until(begin + std::chrono::milliseconds(10 * (index + 1)));
            }
        });
        // Skip the first half second (start-up), then keep one second
        std::vector<std::int16_t> chunk(static_cast<size_t>(kRate / 2 * sinkChannels));
        pa_simple_read(recorder, chunk.data(), chunk.size() * sizeof(std::int16_t), &error);
        recorded.resize(static_cast<size_t>(kRate * sinkChannels));
        if (pa_simple_read(recorder, recorded.data(), recorded.size() * sizeof(std::int16_t), &error) < 0) recorded.clear();
        playing = false;
        player.join();
        renderer.cleanup();
    }
    unsetenv("PULSE_SINK");
    pa_simple_free(recorder);
    opus_multistream_encoder_destroy(encoder);
    return recorded;
}

void sinkChecks(const std::string& sink, int sinkChannels) {
    for (const int channels : {6, 8}) {
        const std::string name = channels == 6 ? "5.1" : "7.1";
        std::string backend;
        const auto recorded = playAndRecord(channels, sink, sinkChannels, backend);
        expect(!recorded.empty(), name + " played into " + sink + " (" + backend + ") and recorded from its monitor");
        if (recorded.empty()) continue;
        const bool folds = surround::foldsToStereo(channels, sinkChannels);
        expect(folds == (backend.find(" downmix=") != std::string::npos), name + (folds ? " folds to stereo in DELOS" : " plays unfolded"));
        if (folds) {
            // The front left tone only on the left, the front right only on the right, the centre on both
            const double leftOnLeft = goertzel(recorded, 2, 0, kTone[0]), leftOnRight = goertzel(recorded, 2, 1, kTone[0]);
            const double rightOnRight = goertzel(recorded, 2, 1, kTone[1]), rightOnLeft = goertzel(recorded, 2, 0, kTone[1]);
            const double centreLeft = goertzel(recorded, 2, 0, kTone[2]), centreRight = goertzel(recorded, 2, 1, kTone[2]);
            const double rearLeft = goertzel(recorded, 2, 0, kTone[4]), rearLeftOnRight = goertzel(recorded, 2, 1, kTone[4]);
            char ratios[200];
            std::snprintf(ratios, sizeof(ratios), " (left %.1f, right %.1f, centre left/right %.2f, rear left %.1f)", leftOnLeft / std::max(leftOnRight, 1.0),
                          rightOnRight / std::max(rightOnLeft, 1.0), centreLeft / std::max(centreRight, 1.0), rearLeft / std::max(rearLeftOnRight, 1.0));
            expect(leftOnLeft > kSeparation * leftOnRight && rightOnRight > kSeparation * rightOnLeft, name + " fronts keep their side" + ratios);
            expect(centreLeft > 0.5 * centreRight && centreRight > 0.5 * centreLeft, name + " centre on both sides" + ratios);
            expect(rearLeft > kSeparation * rearLeftOnRight, name + " rear left folds to the left" + ratios);
            continue;
        }
        // Each speaker carries its own tone, louder than every other speaker's tone there
        for (int c = 0; c < channels && c < sinkChannels; ++c) {
            const double own = goertzel(recorded, sinkChannels, c, kTone[c]);
            double strongestOther = 0;
            for (int other = 0; other < channels; ++other) {
                if (other != c) strongestOther = std::max(strongestOther, goertzel(recorded, sinkChannels, c, kTone[other]));
            }
            char line[160];
            std::snprintf(line, sizeof(line), "%s speaker %d (%s) carries its %.0f Hz tone (own/strongest other %.1f)",
                          name.c_str(), c, pa_channel_position_to_string(surround::kWaveOrder[c]), kTone[c], own / std::max(strongestOther, 1.0));
            expect(own > kSeparation * strongestOther, line);
        }
    }
}
} // namespace

int main(int argc, char** argv) {
    layoutChecks();
    std::string sink;
    int sinkChannels = 0;
    for (int i = 1; i + 1 < argc; i += 2) {
        if (std::strcmp(argv[i], "--sink") == 0) sink = argv[i + 1];
        else if (std::strcmp(argv[i], "--sink-channels") == 0) sinkChannels = std::atoi(argv[i + 1]);
    }
    if (!sink.empty() && sinkChannels > 0) sinkChecks(sink, sinkChannels);
    std::printf("[surround smoke] %s\n", failures == 0 ? "PASSED" : "FAILED");
    return failures == 0 ? 0 : 1;
}
