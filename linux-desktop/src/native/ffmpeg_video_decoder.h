// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstddef>
#include <cstdint>
#include <functional>
#include <string>

struct AVFrame;

/**
 * The decoder's CPU output: planar 4:2:0 (a luma plane, then Cb and Cr planes at half size) in one of [kSlots] renderer-owned
 * slots, used in turn. The renderer turns it into colour on the GPU, so the CPU only copies planes.
 */
struct FfmpegVideoSurface {
    static constexpr int kSlots = 4;
    uintptr_t luma[kSlots]{};
    uintptr_t cb[kSlots]{};
    uintptr_t cr[kSlots]{};
    int lumaRowBytes = 0;
    int chromaRowBytes = 0;
    // Optional ownership-aware slot choice; -1 skips the picture without asking for an IDR.
    int (*chooseSlot)(int preferred) = nullptr;
};

/** H.264/HEVC/AV1 decode with runtime-discovered VA-API and an automatic software fallback. */
class FfmpegVideoDecoder {
public:
    struct Impl;
    using SurfaceProvider = std::function<bool(int width, int height, FfmpegVideoSurface& surface)>;
    /** A frame is in [slot]; [colorSpace] is Moonlight's COLORSPACE_* of its pixels and [fullRange] their range. */
    using FramePresented = std::function<bool(int slot, int width, int height, int frameNumber,
                                               int64_t presentationTimeUs, bool hdr, int colorSpace, bool fullRange)>;
    /** Handles a hardware frame without a CPU copy, including an intentional presentation drop; false asks for CPU fallback. */
    using DirectFrameSubmit = std::function<bool(const AVFrame* frame, int frameNumber, int64_t presentationTimeUs, int colorSpace)>;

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
        /** Time from a decoded frame to the window's hand (GPU conversion or CPU plane copy, then the renderer's callback). */
        uint64_t handOffNanos = 0;
    };

    FfmpegVideoDecoder(SurfaceProvider surfaceProvider, FramePresented framePresented,
                       DirectFrameSubmit directFrameSubmit = {});
    ~FfmpegVideoDecoder();
    FfmpegVideoDecoder(const FfmpegVideoDecoder&) = delete;
    FfmpegVideoDecoder& operator=(const FfmpegVideoDecoder&) = delete;

    /** Whether this machine decodes Moonlight's [moonlightVideoFormat] at all: in software, or AV1 on a GPU that has it. */
    static bool canDecode(int moonlightVideoFormat);
    /** Whether a GPU's VA-API video engine decodes Moonlight's [moonlightVideoFormat] in 10 bits (HEVC Main10, AV1 Main), for HDR. */
    static bool canDecodeMain10InHardware(int moonlightVideoFormat);

    bool open(int moonlightVideoFormat, int width, int height, bool preferHardware = true,
              const std::string& preferredHardwareApi = {});
    int submit(const uint8_t* data, size_t length, int frameNumber, int frameType,
               int64_t presentationTimeUs, bool hdr, int colorSpace);
    int flush();
    void close();

    bool usingHardware() const;
    const char* codecName() const;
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
