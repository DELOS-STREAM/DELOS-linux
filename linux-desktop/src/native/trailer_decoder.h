// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <atomic>
#include <climits>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

struct AVPacket;

/**
 * A Steam trailer through the system FFmpeg: one progressive file or HLS media playlist, or a video and a sound playlist (the
 * shell picks the variant of an HLS master playlist itself), demuxed over HTTPS and decoded in software. The JVM side
 * (shell-desktop's TrailerEngine) calls the demuxer, video and sound parts from three threads of its own, one thread per part.
 */
class TrailerDecoder {
public:
    struct Info {
        int width = 0;
        int height = 0;
        double pixelAspect = 1.0;
        int64_t durationUs = 0;
        int audioRate = 0;
        int audioChannels = 0;
    };

    static constexpr int64_t kNeedInput = INT64_MIN;
    static constexpr int64_t kEnd = INT64_MIN + 1;

    TrailerDecoder();
    ~TrailerDecoder();
    TrailerDecoder(const TrailerDecoder&) = delete;
    TrailerDecoder& operator=(const TrailerDecoder&) = delete;

    /** Opens [urls] (HTTPS only) and their decoders; false with [error] set when it cannot. */
    bool open(const std::vector<std::string>& urls, std::string& error);
    const Info& info() const { return info_; }

    // Demuxer thread
    /** 1: [packet] holds the next packet of whichever input is behind; 0: every input ended; <0: an FFmpeg error. */
    int read(AVPacket** packet, bool& video, int64_t& ptsUs);
    bool seek(int64_t us);
    /** Any thread: blocked network reads return and later ones fail. */
    void abort() { aborted_.store(true); }

    // Video thread
    /** Sends [packet] (nullptr: the end) to the decoder, which frees it; <0: an FFmpeg error other than bad data. */
    int sendVideo(AVPacket* packet);
    /** The time of the next picture, kNeedInput, kEnd, or another negative FFmpeg error below kEnd + 1. */
    int64_t receiveVideo(int& error);
    /** The picture receiveVideo gave, as BGRA at the trailer's size. */
    bool copyVideo(uint8_t* destination, int rowBytes);
    void flushVideo();

    // Sound thread
    int sendAudio(AVPacket* packet);
    int64_t receiveAudio(int& error);
    /** The block receiveAudio gave as interleaved 16-bit samples at the trailer's rate and channels; its length in bytes. */
    int copyAudio(uint8_t* destination, int capacity);
    void flushAudio();

    static void freePacket(AVPacket* packet);
    static std::string describe(int error);

    struct Impl;

private:
    std::unique_ptr<Impl> impl_;
    Info info_;
    std::atomic<bool> aborted_{false};
};
