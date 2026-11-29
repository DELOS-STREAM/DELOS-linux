// SPDX-License-Identifier: GPL-3.0-or-later
#include "ffmpeg_video_decoder.h"

#include "Limelight.h"
extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/error.h>
#include <libavutil/hwcontext.h>
#include <libavutil/imgutils.h>
#include <libavutil/log.h>
#include <libswscale/swscale.h>
}

#include <algorithm>
#include <cerrno>
#include <climits>
#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <memory>
#include <string>
#include <thread>
#include <vector>

struct FfmpegVideoDecoder::Impl {
    AVCodecContext* codecContext = nullptr;
    AVBufferRef* hardwareDevice = nullptr;
    AVFrame* decodedFrame = nullptr;
    AVFrame* softwareFrame = nullptr;
    SwsContext* scaler = nullptr;
    AVPixelFormat hardwarePixelFormat = AV_PIX_FMT_NONE;
    std::string hardwareDevicePath;
    bool hardwareFormatSelected = false;
    int hardwareFrames = 0;
    AVCodecID codecId = AV_CODEC_ID_NONE;
    bool hardware = false;
    int width = 0;
    int height = 0;
    int frameSlot = 0;
    int lastFrameNumber = 0;
    int64_t lastPtsUs = 0;
    bool lastHdr = false;
    int lastColorSpace = 0;
};

namespace {
std::vector<std::string> vaapiDeviceCandidates() {
    std::vector<std::string> candidates;
    if (const char* configured = std::getenv("DELOS_VAAPI_DEVICE"); configured != nullptr && configured[0] != '\0') {
        candidates.emplace_back(configured);
    }

    std::error_code error;
    const char* configuredDirectory = std::getenv("DELOS_DRM_DEVICE_DIR");
    const std::filesystem::path drmDirectory = configuredDirectory != nullptr && configuredDirectory[0] != '\0'
        ? configuredDirectory : "/dev/dri";
    if (std::filesystem::exists(drmDirectory, error)) {
        for (const auto& entry : std::filesystem::directory_iterator(drmDirectory, error)) {
            const std::string name = entry.path().filename().string();
            if (name.rfind("renderD", 0) != 0 || name.size() == 7) continue;
            if (!std::all_of(name.begin() + 7, name.end(), [](unsigned char c) { return c >= '0' && c <= '9'; })) continue;
            if (!entry.is_character_file(error)) continue;
            candidates.push_back(entry.path().string());
        }
    }
    std::vector<std::string> unique;
    for (auto& candidate : candidates) {
        if (std::find(unique.begin(), unique.end(), candidate) == unique.end()) unique.push_back(candidate);
    }
    return unique;
}

AVPixelFormat chooseVaapiFormat(AVCodecContext* context, const AVPixelFormat* formats) {
    auto* decoder = static_cast<FfmpegVideoDecoder::Impl*>(context->opaque);
    for (const AVPixelFormat* format = formats; *format != AV_PIX_FMT_NONE; ++format) {
        if (*format == decoder->hardwarePixelFormat) {
            decoder->hardwareFormatSelected = true;
            return *format;
        }
    }
    decoder->hardwareFormatSelected = false;
    return formats[0];
}

std::string ffmpegError(int error) {
    char text[AV_ERROR_MAX_STRING_SIZE]{};
    av_strerror(error, text, sizeof(text));
    return text;
}
} // namespace

FfmpegVideoDecoder::FfmpegVideoDecoder(SurfaceProvider surfaceProvider, FramePresented framePresented)
    : impl(new Impl()), provideSurface(std::move(surfaceProvider)), presentFrame(std::move(framePresented)) {}

FfmpegVideoDecoder::~FfmpegVideoDecoder() {
    close();
    delete impl;
    impl = nullptr;
}

namespace {
void closeCodec(FfmpegVideoDecoder::Impl* state) {
    if (state->scaler != nullptr) sws_freeContext(state->scaler);
    state->scaler = nullptr;
    if (state->decodedFrame != nullptr) av_frame_free(&state->decodedFrame);
    if (state->softwareFrame != nullptr) av_frame_free(&state->softwareFrame);
    if (state->codecContext != nullptr) avcodec_free_context(&state->codecContext);
    if (state->hardwareDevice != nullptr) av_buffer_unref(&state->hardwareDevice);
    state->hardwarePixelFormat = AV_PIX_FMT_NONE;
    state->hardwareFormatSelected = false;
    state->hardwareFrames = 0;
    state->hardware = false;
    state->hardwareDevicePath.clear();
}

bool openCodec(FfmpegVideoDecoder::Impl* state, bool preferVaapi) {
    const AVCodec* codec = avcodec_find_decoder(state->codecId);
    if (codec == nullptr) return false;
    state->codecContext = avcodec_alloc_context3(codec);
    if (state->codecContext == nullptr) return false;
    state->codecContext->width = state->width;
    state->codecContext->height = state->height;
    state->codecContext->flags |= AV_CODEC_FLAG_LOW_DELAY;
    state->codecContext->thread_type = FF_THREAD_SLICE;
    state->codecContext->thread_count = preferVaapi ? 1 : std::clamp(static_cast<int>(std::thread::hardware_concurrency()), 1, 4);
    state->codecContext->opaque = state;

    if (preferVaapi) {
        for (int index = 0;; ++index) {
            const AVCodecHWConfig* config = avcodec_get_hw_config(codec, index);
            if (config == nullptr) break;
            if (config->device_type != AV_HWDEVICE_TYPE_VAAPI ||
                !(config->methods & AV_CODEC_HW_CONFIG_METHOD_HW_DEVICE_CTX)) continue;
            state->hardwarePixelFormat = config->pix_fmt;
            for (const auto& device : vaapiDeviceCandidates()) {
                AVBufferRef* hardware = nullptr;
                if (av_hwdevice_ctx_create(&hardware, AV_HWDEVICE_TYPE_VAAPI, device.c_str(), nullptr, 0) == 0) {
                    state->hardwareDevice = hardware;
                    state->hardwareDevicePath = device;
                    break;
                }
            }
            if (state->hardwareDevice != nullptr) break;
        }
        if (state->hardwareDevice == nullptr) {
            closeCodec(state);
            return false;
        }
        state->codecContext->get_format = chooseVaapiFormat;
        state->codecContext->hw_device_ctx = av_buffer_ref(state->hardwareDevice);
        if (state->codecContext->hw_device_ctx == nullptr) {
            closeCodec(state);
            return false;
        }
    }

    if (avcodec_open2(state->codecContext, codec, nullptr) < 0) {
        closeCodec(state);
        return false;
    }
    state->decodedFrame = av_frame_alloc();
    state->softwareFrame = av_frame_alloc();
    if (state->decodedFrame == nullptr || state->softwareFrame == nullptr) {
        closeCodec(state);
        return false;
    }
    state->hardware = preferVaapi;
    state->hardwareFormatSelected = false;
    return true;
}
} // namespace

bool FfmpegVideoDecoder::open(int moonlightVideoFormat, int width, int height, bool preferVaapi) {
    close();
    if (width < 1 || height < 1 || width > 8192 || height > 8192) return false;
    if ((moonlightVideoFormat & VIDEO_FORMAT_MASK_H264) != 0) impl->codecId = AV_CODEC_ID_H264;
    else if ((moonlightVideoFormat & VIDEO_FORMAT_MASK_H265) != 0) impl->codecId = AV_CODEC_ID_HEVC;
    else return false;
    impl->width = width;
    impl->height = height;

    av_log_set_level(AV_LOG_ERROR);
    hardwareRequested = preferVaapi;
    if (preferVaapi && openCodec(impl, true)) {
        hardwareActive = true;
        backend = "requested=vaapi active=pending device=" + impl->hardwareDevicePath;
    } else if (openCodec(impl, false)) {
        hardwareActive = false;
        backend = preferVaapi ? "requested=vaapi active=software fallback=no-compatible-runtime-device" : "requested=software active=software";
    } else {
        backend = "unavailable";
        return false;
    }
    framesDecoded = 0;
    impl->frameSlot = 0;
    return true;
}

namespace {
bool convertDecodedFrame(FfmpegVideoDecoder::Impl* state, const AVFrame* decoded,
                         FfmpegVideoDecoder::SurfaceProvider& surfaceProvider,
                         FfmpegVideoDecoder::FramePresented& framePresented,
                         int frameNumber, int64_t ptsUs, bool hdr, int colorSpace, int& frameSlot,
                         FfmpegVideoDecoder::Diagnostics& stats) {
    AVFrame* source = const_cast<AVFrame*>(decoded);
    if (decoded->format == state->hardwarePixelFormat && state->hardware) {
        state->hardwareFormatSelected = true;
        av_frame_unref(state->softwareFrame);
        ++stats.hardwareMapAttempts;
        const int mapResult = av_hwframe_map(state->softwareFrame, decoded, AV_HWFRAME_MAP_READ);
        if (mapResult >= 0) {
            ++stats.hardwareMaps;
            ++state->hardwareFrames;
        } else {
            // Match Moonlight Qt's Linux mapper: attempt a read mapping first,
            // then transfer into a ref-counted software AVFrame when the driver
            // does not expose a CPU-readable mapping.
            ++stats.hardwareTransferAttempts;
            const int transferResult = av_hwframe_transfer_data(state->softwareFrame, decoded, 0);
            if (transferResult < 0) {
                ++stats.errors;
                ++stats.droppedFrames;
                std::fprintf(stderr, "[DELOS video] VA-API map failed (%s); frame transfer failed (%s)\n",
                             ffmpegError(mapResult).c_str(), ffmpegError(transferResult).c_str());
                return false;
            }
            ++stats.hardwareTransfers;
            ++state->hardwareFrames;
            const int propsResult = av_frame_copy_props(state->softwareFrame, decoded);
            if (propsResult < 0) {
                ++stats.errors;
                ++stats.droppedFrames;
                return false;
            }
        }
        source = state->softwareFrame;
    }

    const int width = source->width;
    const int height = source->height;
    FfmpegVideoSurface surface;
    if (!surfaceProvider(width, height, surface) || surface.rowBytes < width * 4) {
        ++stats.errors;
        ++stats.droppedFrames;
        return false;
    }
    state->scaler = sws_getCachedContext(state->scaler, width, height,
        static_cast<AVPixelFormat>(source->format), width, height, AV_PIX_FMT_BGRA,
        SWS_FAST_BILINEAR | SWS_BITEXACT, nullptr, nullptr, nullptr);
    if (state->scaler == nullptr) {
        ++stats.errors;
        ++stats.droppedFrames;
        return false;
    }

    const int slot = frameSlot++ % 3;
    uint8_t* output[] = {reinterpret_cast<uint8_t*>(surface.pixels[slot]), nullptr, nullptr, nullptr};
    int strides[] = {surface.rowBytes, 0, 0, 0};
    if (output[0] == nullptr || sws_scale(state->scaler, source->data, source->linesize, 0, height, output, strides) != height) {
        ++stats.errors;
        ++stats.droppedFrames;
        return false;
    }
    // Validate actual converted RGB content, excluding alpha (opaque black
    // pixels have alpha=255 and must not look like visible picture content).
    uint64_t frameSignature = 1469598103934665603ULL;
    const int sampleColumns = std::min(width, 8);
    const int sampleRows = std::min(height, 8);
    for (int y = 0; y < sampleRows; ++y) {
        const int py = (y * height) / sampleRows;
        const auto* row = output[0] + static_cast<size_t>(py) * surface.rowBytes;
        for (int x = 0; x < sampleColumns; ++x) {
            const int px = (x * width) / sampleColumns;
            const auto* pixel = row + static_cast<size_t>(px) * 4;
            bool nonBlack = false;
            for (int channel = 0; channel < 3; ++channel) {
                const uint8_t value = pixel[channel];
                stats.contentChecksum = (stats.contentChecksum ^ value) * 1099511628211ULL;
                frameSignature = (frameSignature ^ value) * 1099511628211ULL;
                nonBlack |= value > 16;
                ++stats.contentSamples;
            }
            if (nonBlack) ++stats.nonBlackRgbSamples;
        }
    }
    static thread_local uint64_t previousFrameSignature = 0;
    if (stats.contentVariationFrames == 0 || frameSignature != previousFrameSignature) ++stats.contentVariationFrames;
    previousFrameSignature = frameSignature;
    if (framePresented(slot, width, height, frameNumber, ptsUs, hdr, colorSpace)) ++stats.framesDelivered;
    else ++stats.droppedFrames;
    return true;
}

int receiveFrames(FfmpegVideoDecoder::Impl* state, FfmpegVideoDecoder::SurfaceProvider& surfaceProvider,
                  FfmpegVideoDecoder::FramePresented& framePresented, int frameNumber,
                  int64_t ptsUs, bool hdr, int colorSpace, int& frameSlot, int& framesDecoded,
                  FfmpegVideoDecoder::Diagnostics& stats) {
    int result = 0;
    while ((result = avcodec_receive_frame(state->codecContext, state->decodedFrame)) >= 0) {
        if (!convertDecodedFrame(state, state->decodedFrame, surfaceProvider, framePresented,
                                 frameNumber, ptsUs, hdr, colorSpace, frameSlot, stats)) {
            ++stats.errors;
            av_frame_unref(state->decodedFrame);
            return AVERROR(EIO);
        }
        ++framesDecoded;
        ++stats.framesDecoded;
        av_frame_unref(state->decodedFrame);
    }
    return result == AVERROR(EAGAIN) || result == AVERROR_EOF ? 0 : result;
}

int submitPacket(FfmpegVideoDecoder::Impl* state, const uint8_t* data, int length,
                 FfmpegVideoDecoder::SurfaceProvider& surfaceProvider,
                 FfmpegVideoDecoder::FramePresented& framePresented,
                 int frameNumber, int64_t ptsUs, bool hdr, int colorSpace, int& frameSlot, int& framesDecoded,
                 FfmpegVideoDecoder::Diagnostics& stats) {
    AVPacket packet{};
    packet.data = const_cast<uint8_t*>(data);
    packet.size = length;
    packet.pts = ptsUs;
    int result = avcodec_send_packet(state->codecContext, &packet);
    if (result == AVERROR(EAGAIN)) {
        result = receiveFrames(state, surfaceProvider, framePresented, frameNumber, ptsUs, hdr, colorSpace, frameSlot, framesDecoded, stats);
        if (result == 0) result = avcodec_send_packet(state->codecContext, &packet);
    }
    if (result < 0) return result;
    return receiveFrames(state, surfaceProvider, framePresented, frameNumber, ptsUs, hdr, colorSpace, frameSlot, framesDecoded, stats);
}
} // namespace

int FfmpegVideoDecoder::submit(const uint8_t* data, size_t length, int frameNumber,
                               int frameType, int64_t presentationTimeUs, bool hdr, int colorSpace) {
    (void)frameType;
    if (impl->codecContext == nullptr || data == nullptr || length == 0 || length > static_cast<size_t>(INT_MAX)) return DR_NEED_IDR;
    const int before = framesDecoded;
    ++stats.packetsSubmitted;
    impl->lastFrameNumber = frameNumber;
    impl->lastPtsUs = presentationTimeUs;
    impl->lastHdr = hdr;
    impl->lastColorSpace = colorSpace;
    int result = submitPacket(impl, data, static_cast<int>(length), provideSurface, presentFrame,
                              frameNumber, presentationTimeUs, hdr, colorSpace, impl->frameSlot, framesDecoded, stats);
    if (result < 0 && hardwareActive) {
        // A replacement decoder has no reference history. Do not feed it the
        // same possibly non-IDR unit; ask Moonlight for a clean recovery frame.
        closeCodec(impl);
        if (openCodec(impl, false)) {
            hardwareActive = false;
            backend = "requested=vaapi active=software-fallback";
            ++stats.errors;
            return DR_NEED_IDR;
        }
    }
    if (hardwareRequested) {
        backend = backend == "requested=vaapi active=software-fallback" ? backend
            : hardwareActive && impl->hardwareFrames > 0
                ? "requested=vaapi active=vaapi device=" + impl->hardwareDevicePath + " decoded-frames=" + std::to_string(impl->hardwareFrames)
                : "requested=vaapi active=software fallback=hardware-frames-not-produced";
    } else {
        backend = "requested=software active=software";
    }
    if (result < 0) {
        ++stats.errors;
        if (framesDecoded == before) ++stats.droppedFrames;
    }
    if (result < 0) return DR_NEED_IDR;
    return DR_OK;
}

int FfmpegVideoDecoder::flush() {
    if (impl->codecContext == nullptr) return 0;
    int result = avcodec_send_packet(impl->codecContext, nullptr);
    if (result == AVERROR(EAGAIN)) {
        result = receiveFrames(impl, provideSurface, presentFrame, impl->lastFrameNumber,
            impl->lastPtsUs, impl->lastHdr, impl->lastColorSpace, impl->frameSlot, framesDecoded, stats);
        if (result == 0) result = avcodec_send_packet(impl->codecContext, nullptr);
    }
    if (result < 0 && result != AVERROR_EOF) return result;
    return receiveFrames(impl, provideSurface, presentFrame, impl->lastFrameNumber,
        impl->lastPtsUs, impl->lastHdr, impl->lastColorSpace, impl->frameSlot, framesDecoded, stats);
}

bool FfmpegVideoDecoder::usingHardware() const {
    return hardwareActive && impl != nullptr && impl->hardwareFrames > 0;
}

void FfmpegVideoDecoder::close() {
    if (impl == nullptr) return;
    closeCodec(impl);
    impl->codecId = AV_CODEC_ID_NONE;
    impl->frameSlot = 0;
    hardwareActive = false;
    hardwareRequested = false;
    backend = "closed";
    stats = {};
}
