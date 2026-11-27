// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstdint>
#include <memory>
#include <string>

/** Opus multistream decoder and low-latency PulseAudio-protocol playback sink.
 * PipeWire-Pulse is supported through the standard libpulse client protocol.
 */
class LinuxAudioRenderer {
public:
    struct Impl;
    LinuxAudioRenderer();
    ~LinuxAudioRenderer();
    LinuxAudioRenderer(const LinuxAudioRenderer&) = delete;
    LinuxAudioRenderer& operator=(const LinuxAudioRenderer&) = delete;

    bool initialize(int sampleRate, int channels, int streams, int coupledStreams,
                    const unsigned char* mapping, int mappingLength);
    bool start();
    void stop();
    void cleanup();
    void submit(const unsigned char* packet, int length);
    std::string backendName() const;

    /** Host-independent generated-sample exercise of the real Opus decoder. */
    static bool decoderSmoke(int& decodedFrames, int& concealedFrames, std::uint64_t& checksum);

private:
    std::unique_ptr<Impl> impl;
};
