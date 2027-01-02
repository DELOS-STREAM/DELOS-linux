// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstdint>
#include <functional>
#include <memory>
#include <string>
#include <vector>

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

    /** [samplesPerFrame]: the sample frames of one packet (OPUS_MULTISTREAM_CONFIGURATION's), which a lost one is concealed with. */
    bool initialize(int sampleRate, int channels, int streams, int coupledStreams,
                    const unsigned char* mapping, int mappingLength, int samplesPerFrame);
    bool start();
    void stop();
    void cleanup();
    /** The sound the server holds for the stream, the least since the last write (negative: unknown), and what it takes at once. */
    struct Queue {
        float queuedMs = -1;
        float blockMs = 0;
    };
    /**
     * What may shorten or lengthen a decoded packet [pcm] (interleaved, the stream's channels) before it plays: [queue] as it is then,
     * [ranDry] whether the server ran out of sound since the last packet. The playing thread's.
     */
    using BeforePlay = std::function<void(std::vector<std::int16_t>& pcm, const Queue& queue, bool ranDry)>;
    /** Decodes and plays a packet; length 0 is a lost one, which Opus conceals. */
    void submit(const unsigned char* packet, int length, const BeforePlay& beforePlay = {});
    std::string backendName() const;
    /** The stream's channels as it plays them (before a fold to stereo for a stereo output); 0 while no output is open. Never waits. */
    int streamChannels() const;
    /**
     * PCM playback without the Opus decoder (a PlayStation stream decodes its own audio; a DualSense's voice coils): 16-bit
     * [channels] at [sampleRate] on the default sink, or on the sink whose name or description contains [sinkMatch] and that has
     * exactly [channels] channels (its own channel map).
     */
    bool initializePcm(int sampleRate, int channels, const std::string& sinkMatch);
    /** Plays [frames] interleaved frames; [blocking] waits for room (as Android's AudioTrack write), else drops them. Whether written. */
    bool submitPcm(const std::int16_t* pcm, int frames, bool blocking);
    /** What waits in front of the next [submitPcm]. */
    Queue pcmQueue();

    /**
     * What playback did so far, for the stream's diagnostic log: the packets handed to [submit], those Opus refused, the sample frames
     * written to the sound server and those dropped (no room, or no output), and the loudest sample since the last call (0: silence).
     */
    struct Stats {
        /** [lossReason] of an output that took nothing for two seconds. */
        static constexpr int kStalled = -1;
        int sampleRate = 0;
        int channels = 0;
        std::uint64_t packets = 0;
        std::uint64_t decodeFailures = 0;
        std::uint64_t framesWritten = 0;
        std::uint64_t framesDropped = 0;
        /** Times the sound server ran out of samples to play (a gap: a crackle). */
        std::uint64_t underruns = 0;
        int peak = 0;
        /** Times the sound server moved the stream to another output. */
        std::uint64_t deviceMoves = 0;
        /** Times the output was lost during the stream, why the last time (PulseAudio's error code, or [kStalled]), and opened again. */
        std::uint64_t losses = 0;
        int lossReason = 0;
        std::uint64_t reopens = 0;
        bool open = false;
    };
    /** Never waits, whatever the output does: the UI thread asks. */
    Stats takeStats();

    /** Host-independent generated-sample exercise of the real Opus decoder. */
    static bool decoderSmoke(int& decodedFrames, int& concealedFrames, std::uint64_t& checksum);

private:
    std::unique_ptr<Impl> impl;
};
