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
#include <cstring>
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
    int scalerWidth = 0;
    int scalerHeight = 0;
    int scalerFormat = AV_PIX_FMT_NONE;
    int scalerMatrix = -1;
    int scalerFullRange = -1;
    AVPixelFormat hardwarePixelFormat = AV_PIX_FMT_NONE;
    std::string hardwareDevicePath;
    std::string hardwareApi;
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
    const auto overrideCount = candidates.size();
    const std::filesystem::directory_iterator end;
    for (std::filesystem::directory_iterator it(drmDirectory, error); !error && it != end; it.increment(error)) {
        const auto& entry = *it;
        const std::string name = entry.path().filename().string();
        if (name.rfind("renderD", 0) != 0 || name.size() == 7) continue;
        if (!std::all_of(name.begin() + 7, name.end(), [](unsigned char c) { return c >= '0' && c <= '9'; })) continue;
        std::error_code statusError;
        if (!entry.is_character_file(statusError)) continue;
        auto candidate = entry.path().string();
        if (overrideCount == 0 || candidates.front() != candidate) candidates.push_back(std::move(candidate));
    }
    // Keep an explicit device ahead of the stable automatic order.
    std::sort(candidates.begin() + overrideCount, candidates.end());
    return candidates;
}

AVPixelFormat chooseHardwareFormat(AVCodecContext* context, const AVPixelFormat* formats) {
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

FfmpegVideoDecoder::FfmpegVideoDecoder(SurfaceProvider surfaceProvider, FramePresented framePresented,
                                       DirectFrameSubmit directFrameSubmit)
    : impl(new Impl()), provideSurface(std::move(surfaceProvider)), presentFrame(std::move(framePresented)),
      submitDirectFrame(std::move(directFrameSubmit)) {}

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
    state->hardwareApi.clear();
}

bool openCodec(FfmpegVideoDecoder::Impl* state, AVHWDeviceType hardwareType) {
    const bool preferHardware = hardwareType != AV_HWDEVICE_TYPE_NONE;
    const AVCodec* codec = avcodec_find_decoder(state->codecId);
    if (codec == nullptr) return false;
    state->codecContext = avcodec_alloc_context3(codec);
    if (state->codecContext == nullptr) return false;
    state->codecContext->width = state->width;
    state->codecContext->height = state->height;
    state->codecContext->flags |= AV_CODEC_FLAG_LOW_DELAY;
    state->codecContext->thread_type = FF_THREAD_SLICE;
    state->codecContext->thread_count = preferHardware ? 1 : std::clamp(static_cast<int>(std::thread::hardware_concurrency()), 1, 4);
    state->codecContext->opaque = state;

    if (preferHardware) {
        bool matchingConfiguration = false;
        for (int index = 0;; ++index) {
            const AVCodecHWConfig* config = avcodec_get_hw_config(codec, index);
            if (config == nullptr) break;
            if (config->device_type != hardwareType ||
                !(config->methods & AV_CODEC_HW_CONFIG_METHOD_HW_DEVICE_CTX)) continue;
            matchingConfiguration = true;
            state->hardwarePixelFormat = config->pix_fmt;
            std::vector<std::string> devices = hardwareType == AV_HWDEVICE_TYPE_VAAPI
                ? vaapiDeviceCandidates() : std::vector<std::string>{""};
            for (const auto& device : devices) {
                AVBufferRef* hardware = nullptr;
                const char* deviceName = device.empty() ? nullptr : device.c_str();
                const int deviceResult = av_hwdevice_ctx_create(&hardware, hardwareType, deviceName, nullptr, 0);
                if (deviceResult == 0) {
                    state->hardwareDevice = hardware;
                    state->hardwareDevicePath = device;
                    break;
                }
                std::fprintf(stderr, "[DELOS graphics] decoder init failed: api=%s operation=create-device device=%s error=%s\n",
                    av_hwdevice_get_type_name(hardwareType), device.empty() ? "default" : device.c_str(), ffmpegError(deviceResult).c_str());
            }
            if (state->hardwareDevice != nullptr) break;
        }
        if (state->hardwareDevice == nullptr) {
            if (!matchingConfiguration) std::fprintf(stderr, "[DELOS graphics] decoder unavailable: api=%s codec=%s operation=find-hardware-config\n",
                av_hwdevice_get_type_name(hardwareType), codec->name);
            closeCodec(state);
            return false;
        }
        state->hardwareApi = av_hwdevice_get_type_name(hardwareType);
        state->codecContext->get_format = chooseHardwareFormat;
        state->codecContext->hw_device_ctx = av_buffer_ref(state->hardwareDevice);
        if (state->codecContext->hw_device_ctx == nullptr) {
            closeCodec(state);
            return false;
        }
    }

    const int openResult = avcodec_open2(state->codecContext, codec, nullptr);
    if (openResult < 0) {
        std::fprintf(stderr, "[DELOS graphics] decoder init failed: api=%s operation=open-codec codec=%s error=%s\n",
            state->hardwareApi.empty() ? "software" : state->hardwareApi.c_str(), codec->name, ffmpegError(openResult).c_str());
        closeCodec(state);
        return false;
    }
    state->decodedFrame = av_frame_alloc();
    state->softwareFrame = av_frame_alloc();
    if (state->decodedFrame == nullptr || state->softwareFrame == nullptr) {
        closeCodec(state);
        return false;
    }
    state->hardware = preferHardware;
    state->hardwareFormatSelected = false;
    return true;
}
} // namespace

bool FfmpegVideoDecoder::open(int moonlightVideoFormat, int width, int height, bool preferHardware,
                              const std::string& preferredHardwareApi) {
    close();
    if (width < 1 || height < 1 || width > 8192 || height > 8192) return false;
    if ((moonlightVideoFormat & VIDEO_FORMAT_MASK_H264) != 0) impl->codecId = AV_CODEC_ID_H264;
    else if ((moonlightVideoFormat & VIDEO_FORMAT_MASK_H265) != 0) impl->codecId = AV_CODEC_ID_HEVC;
    else return false;
    impl->width = width;
    impl->height = height;

    av_log_set_level(AV_LOG_ERROR);
    hardwareRequested = preferHardware;
    hardwareApi.clear();
    bool openedHardware = false;
    if (preferHardware) {
        // Candidates are discovered from each codec's FFmpeg HW configurations.
        // This is an extensible fallback order, not a GPU-manufacturer guess;
        // Vulkan receives no automatic score bonus over other APIs.
        std::vector<AVHWDeviceType> availableTypes;
        for (AVHWDeviceType type = av_hwdevice_iterate_types(AV_HWDEVICE_TYPE_NONE);
             type != AV_HWDEVICE_TYPE_NONE; type = av_hwdevice_iterate_types(type)) {
            availableTypes.push_back(type);
        }
        std::vector<AVHWDeviceType> preferredTypes;
        for (const char* preferredName : {"vaapi", "cuda", "vulkan", "drm", "vdpau"}) {
            const auto candidate = std::find_if(availableTypes.begin(), availableTypes.end(), [preferredName](AVHWDeviceType type) {
                const char* name = av_hwdevice_get_type_name(type);
                return name != nullptr && std::strcmp(name, preferredName) == 0;
            });
            if (candidate != availableTypes.end()) preferredTypes.push_back(*candidate);
        }
        for (const AVHWDeviceType type : availableTypes)
            if (std::find(preferredTypes.begin(), preferredTypes.end(), type) == preferredTypes.end()) preferredTypes.push_back(type);
        if (!preferredHardwareApi.empty()) {
            const auto selected = std::find_if(preferredTypes.begin(), preferredTypes.end(), [&preferredHardwareApi](AVHWDeviceType type) {
                const char* name = av_hwdevice_get_type_name(type);
                return name != nullptr && preferredHardwareApi == name;
            });
            if (selected != preferredTypes.end()) std::rotate(preferredTypes.begin(), selected, selected + 1);
            else std::fprintf(stderr, "[DELOS graphics] selected decoder backend '%s' is unavailable in this FFmpeg build; continuing AUTO fallbacks\n", preferredHardwareApi.c_str());
        }
        for (const AVHWDeviceType type : preferredTypes) {
            bool codecSupportsType = false;
            const AVCodec* codec = avcodec_find_decoder(impl->codecId);
            for (int index = 0; codec != nullptr; ++index) {
                const AVCodecHWConfig* config = avcodec_get_hw_config(codec, index);
                if (config == nullptr) break;
                codecSupportsType |= config->device_type == type && (config->methods & AV_CODEC_HW_CONFIG_METHOD_HW_DEVICE_CTX);
            }
            if (!codecSupportsType) continue;
            if (openCodec(impl, type)) { openedHardware = true; break; }
        }
    }
    if (openedHardware) {
        hardwareActive = true;
        hardwareApi = impl->hardwareApi;
        backend = "requested=auto active=" + impl->hardwareApi + " device=" + (impl->hardwareDevicePath.empty() ? "default" : impl->hardwareDevicePath);
    } else if (openCodec(impl, AV_HWDEVICE_TYPE_NONE)) {
        hardwareActive = false;
        backend = preferHardware ? "requested=auto active=software fallback=all-runtime-hardware-candidates-failed" : "requested=software active=software";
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
                         FfmpegVideoDecoder::DirectFrameSubmit& directFrameSubmit,
                         int frameNumber, int64_t ptsUs, bool hdr, int colorSpace, int& frameSlot,
                         FfmpegVideoDecoder::Diagnostics& stats) {
    AVFrame* source = const_cast<AVFrame*>(decoded);
    // The direct VA-API path retains the AVFrame's AVBufferRefs and hands the
    // hardware surface to EGL/DMA-BUF. Only failed or unsupported imports use
    // the CPU mapping/transfer and BGRA compatibility path below.
    if (state->hardware && decoded->format == state->hardwarePixelFormat && directFrameSubmit &&
        directFrameSubmit(decoded)) {
        ++stats.framesDelivered;
        ++stats.directFramesSubmitted;
        return true;
    }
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
    // When the bitstream omits its matrix, use the stream's negotiated Rec.709 default.
    const auto space = source->colorspace == AVCOL_SPC_UNSPECIFIED
        ? state->codecContext->colorspace : source->colorspace;
    const int matrix = space == AVCOL_SPC_BT2020_NCL || space == AVCOL_SPC_BT2020_CL
        ? SWS_CS_BT2020 : (space == AVCOL_SPC_BT470BG || space == AVCOL_SPC_SMPTE170M
            ? SWS_CS_ITU601 : (space == AVCOL_SPC_SMPTE240M ? SWS_CS_SMPTE240M : SWS_CS_ITU709));
    const int fullRange = (source->color_range == AVCOL_RANGE_UNSPECIFIED
        ? state->codecContext->color_range : source->color_range) == AVCOL_RANGE_JPEG;
    if (state->scaler == nullptr || width != state->scalerWidth || height != state->scalerHeight ||
        source->format != state->scalerFormat || matrix != state->scalerMatrix || fullRange != state->scalerFullRange) {
        state->scaler = sws_getCachedContext(state->scaler, width, height,
            static_cast<AVPixelFormat>(source->format), width, height, AV_PIX_FMT_BGRA,
            SWS_FAST_BILINEAR | SWS_BITEXACT, nullptr, nullptr, nullptr);
        const int* coefficients = sws_getCoefficients(matrix);
        if (state->scaler == nullptr || sws_setColorspaceDetails(state->scaler, coefficients, fullRange, coefficients, 1, 0, 1 << 16, 1 << 16) < 0) {
            sws_freeContext(state->scaler);
            state->scaler = nullptr;
            ++stats.errors;
            ++stats.droppedFrames;
            return false;
        }
        state->scalerWidth = width;
        state->scalerHeight = height;
        state->scalerFormat = source->format;
        state->scalerMatrix = matrix;
        state->scalerFullRange = fullRange;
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
                  FfmpegVideoDecoder::FramePresented& framePresented,
                  FfmpegVideoDecoder::DirectFrameSubmit& directFrameSubmit, int frameNumber,
                  int64_t ptsUs, bool hdr, int colorSpace, int& frameSlot, int& framesDecoded,
                  FfmpegVideoDecoder::Diagnostics& stats) {
    int result = 0;
    while ((result = avcodec_receive_frame(state->codecContext, state->decodedFrame)) >= 0) {
        if (!convertDecodedFrame(state, state->decodedFrame, surfaceProvider, framePresented, directFrameSubmit,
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
                 FfmpegVideoDecoder::DirectFrameSubmit& directFrameSubmit,
                 int frameNumber, int64_t ptsUs, bool hdr, int colorSpace, int& frameSlot, int& framesDecoded,
                 FfmpegVideoDecoder::Diagnostics& stats) {
    AVPacket packet{};
    packet.data = const_cast<uint8_t*>(data);
    packet.size = length;
    packet.pts = ptsUs;
    int result = avcodec_send_packet(state->codecContext, &packet);
    if (result == AVERROR(EAGAIN)) {
        result = receiveFrames(state, surfaceProvider, framePresented, directFrameSubmit, frameNumber, ptsUs, hdr, colorSpace, frameSlot, framesDecoded, stats);
        if (result == 0) result = avcodec_send_packet(state->codecContext, &packet);
    }
    if (result < 0) return result;
    return receiveFrames(state, surfaceProvider, framePresented, directFrameSubmit, frameNumber, ptsUs, hdr, colorSpace, frameSlot, framesDecoded, stats);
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
    int result = submitPacket(impl, data, static_cast<int>(length), provideSurface, presentFrame, submitDirectFrame,
                              frameNumber, presentationTimeUs, hdr, colorSpace, impl->frameSlot, framesDecoded, stats);
    if (result < 0 && hardwareActive) {
        // A replacement decoder has no reference history. Do not feed it the
        // same possibly non-IDR unit; ask Moonlight for a clean recovery frame.
        const std::string failedApi = hardwareApi;
        closeCodec(impl);
        if (openCodec(impl, AV_HWDEVICE_TYPE_NONE)) {
            hardwareActive = false;
            hardwareApi.clear();
            backend = "requested=auto active=software fallback=decode-error-" + failedApi;
            ++stats.errors;
            return DR_NEED_IDR;
        }
    }
    if (hardwareRequested) {
        backend = !hardwareActive ? backend
            : impl->hardwareFrames > 0
                ? "requested=auto active=" + impl->hardwareApi + " device=" + (impl->hardwareDevicePath.empty() ? "default" : impl->hardwareDevicePath) + " hardware-frames=" + std::to_string(impl->hardwareFrames)
                : "requested=auto active=hardware-initialized awaiting-hardware-frame api=" + impl->hardwareApi;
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
        result = receiveFrames(impl, provideSurface, presentFrame, submitDirectFrame, impl->lastFrameNumber,
            impl->lastPtsUs, impl->lastHdr, impl->lastColorSpace, impl->frameSlot, framesDecoded, stats);
        if (result == 0) result = avcodec_send_packet(impl->codecContext, nullptr);
    }
    if (result < 0 && result != AVERROR_EOF) return result;
    return receiveFrames(impl, provideSurface, presentFrame, submitDirectFrame, impl->lastFrameNumber,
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
