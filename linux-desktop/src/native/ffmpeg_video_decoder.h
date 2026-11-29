// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstddef>
#include <cstdint>
#include <functional>
#include <string>

struct AVFrame;

struct FfmpegVideoSurface {
    uintptr_t pixels[3]{};
    int rowBytes = 0;
};

/** H.264/HEVC decode with runtime-discovered VA-API and an automatic software fallback. */
class FfmpegVideoDecoder {
public:
    struct Impl;
    using SurfaceProvider = std::function<bool(int width, int height, FfmpegVideoSurface& surface)>;
    using FramePresented = std::function<bool(int slot, int width, int height, int frameNumber,
                                               int64_t presentationTimeUs, bool hdr, int colorSpace)>;
    using DirectFrameSubmit = std::function<bool(const AVFrame* frame)>;

    struct Diagnostics {
        uint64_t packetsSubmitted = 0;
        uint64_t framesDecoded = 0;
        uint64_t hardwareMapAttempts = 0;
        uint64_t hardwareMaps = 0;
        uint64_t hardwareTransferAttempts = 0;
        uint64_t hardwareTransfers = 0;
        uint64_t errors = 0;
        uint64_t droppedFrames = 0;
        uint64_t framesDelivered = 0;
        uint64_t directFramesSubmitted = 0;
        uint64_t contentSamples = 0;
        uint64_t nonBlackRgbSamples = 0;
        uint64_t contentChecksum = 1469598103934665603ULL;
        uint64_t contentVariationFrames = 0;
    };

    FfmpegVideoDecoder(SurfaceProvider surfaceProvider, FramePresented framePresented,
                       DirectFrameSubmit directFrameSubmit = {});
    ~FfmpegVideoDecoder();
    FfmpegVideoDecoder(const FfmpegVideoDecoder&) = delete;
    FfmpegVideoDecoder& operator=(const FfmpegVideoDecoder&) = delete;

    bool open(int moonlightVideoFormat, int width, int height, bool preferHardware = true,
              const std::string& preferredHardwareApi = {});
    int submit(const uint8_t* data, size_t length, int frameNumber, int frameType,
               int64_t presentationTimeUs, bool hdr, int colorSpace);
    int flush();
    void close();

    bool usingHardware() const;
    const std::string& backendName() const { return backend; }
    int decodedFrameCount() const { return framesDecoded; }
    const Diagnostics& diagnostics() const { return stats; }

private:
    Impl* impl = nullptr;
    SurfaceProvider provideSurface;
    FramePresented presentFrame;
    DirectFrameSubmit submitDirectFrame;
    std::string backend = "uninitialized";
    std::string hardwareApi;
    bool hardwareActive = false;
    bool hardwareRequested = false;
    int framesDecoded = 0;
    Diagnostics stats;
};
