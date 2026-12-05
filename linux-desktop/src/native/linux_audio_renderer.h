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
    /**
     * PCM playback without the Opus decoder (a PlayStation stream decodes its own audio; a DualSense's voice coils): 16-bit
     * [channels] at [sampleRate] on the default sink, or on the sink whose name or description contains [sinkMatch] and that has
     * exactly [channels] channels (its own channel map).
     */
    bool initializePcm(int sampleRate, int channels, const std::string& sinkMatch);
    /** Plays [frames] interleaved frames; [blocking] waits for room (as Android's AudioTrack write), else drops them. Whether written. */
    bool submitPcm(const std::int16_t* pcm, int frames, bool blocking);

    /** Host-independent generated-sample exercise of the real Opus decoder. */
    static bool decoderSmoke(int& decodedFrames, int& concealedFrames, std::uint64_t& checksum);

private:
    std::unique_ptr<Impl> impl;
};
