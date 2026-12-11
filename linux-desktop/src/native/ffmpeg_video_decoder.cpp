// SPDX-License-Identifier: GPL-3.0-or-later
#include "ffmpeg_video_decoder.h"

#include "Limelight.h"
#include "video_colour.h"
extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/error.h>
#include <libavutil/hwcontext.h>
#include <libavutil/hwcontext_vaapi.h>
#include <libavutil/log.h>
#include <libswscale/swscale.h>
#include <va/va.h>
}

#include <algorithm>
#include <chrono>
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

namespace {
struct FrameMetadata {
    int number;
    int64_t ptsUs;
    bool hdr;
    int colorSpace;
};
}

struct FfmpegVideoDecoder::Impl {
    AVCodecContext* codecContext = nullptr;
    AVBufferRef* hardwareDevice = nullptr;
    AVFrame* decodedFrame = nullptr;
    AVFrame* softwareFrame = nullptr;
    // Converts the rare decoder formats that are neither 4:2:0 planar nor NV12 into 4:2:0 planar (no colour change)
    SwsContext* scaler = nullptr;
    int scalerWidth = 0;
    int scalerHeight = 0;
    int scalerFormat = AV_PIX_FMT_NONE;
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

/** Moonlight's VIDEO_FORMAT_* as FFmpeg's codec; NONE for a format this decoder does not take. */
AVCodecID codecOf(int moonlightVideoFormat) {
    if ((moonlightVideoFormat & VIDEO_FORMAT_MASK_H264) != 0) return AV_CODEC_ID_H264;
    if ((moonlightVideoFormat & VIDEO_FORMAT_MASK_H265) != 0) return AV_CODEC_ID_HEVC;
    if ((moonlightVideoFormat & VIDEO_FORMAT_MASK_AV1) != 0) return AV_CODEC_ID_AV1;
    return AV_CODEC_ID_NONE;
}

/**
 * The decoder of [codecId] for [hardwareType] (NONE: in software). FFmpeg has several AV1 decoders: the hardware one is the one
 * with a configuration for the API (FFmpeg's own "av1", which decodes only through hardware), the software one is dav1d (as in
 * Moonlight Qt); null when the build has none.
 */
const AVCodec* decoderFor(AVCodecID codecId, AVHWDeviceType hardwareType) {
    if (hardwareType == AV_HWDEVICE_TYPE_NONE) {
        return codecId == AV_CODEC_ID_AV1 ? avcodec_find_decoder_by_name("libdav1d") : avcodec_find_decoder(codecId);
    }
    void* iterator = nullptr;
    while (const AVCodec* codec = av_codec_iterate(&iterator)) {
        if (codec->id != codecId || !av_codec_is_decoder(codec)) continue;
        for (int index = 0;; ++index) {
            const AVCodecHWConfig* config = avcodec_get_hw_config(codec, index);
            if (config == nullptr) break;
            if (config->device_type == hardwareType && (config->methods & AV_CODEC_HW_CONFIG_METHOD_HW_DEVICE_CTX)) return codec;
        }
    }
    return nullptr;
}

/**
 * Whether the VA-API [device]'s video engine decodes AV1 (its profile list). FFmpeg's hardware AV1 decoder opens without it and
 * fails only at the first frame, so a GPU without AV1 is passed over at the start and the next decoder takes the stream.
 */
bool vaapiDecodesAv1(AVBufferRef* device) {
    auto* va = static_cast<AVVAAPIDeviceContext*>(reinterpret_cast<AVHWDeviceContext*>(device->data)->hwctx);
    std::vector<VAProfile> profiles(static_cast<size_t>(std::max(vaMaxNumProfiles(va->display), 1)));
    int count = 0;
    if (vaQueryConfigProfiles(va->display, profiles.data(), &count) != VA_STATUS_SUCCESS) return false;
    return std::find(profiles.begin(), profiles.begin() + count, VAProfileAV1Profile0) != profiles.begin() + count;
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
    const AVCodec* codec = decoderFor(state->codecId, hardwareType);
    if (codec == nullptr) return false;
    state->codecContext = avcodec_alloc_context3(codec);
    if (state->codecContext == nullptr) return false;
    state->codecContext->width = state->width;
    state->codecContext->height = state->height;
    // FFmpeg must carry the submitting packet's identity through delayed/reordered output.
    state->codecContext->flags |= AV_CODEC_FLAG_LOW_DELAY | AV_CODEC_FLAG_COPY_OPAQUE;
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
                if (deviceResult == 0 && hardwareType == AV_HWDEVICE_TYPE_VAAPI && state->codecId == AV_CODEC_ID_AV1 && !vaapiDecodesAv1(hardware)) {
                    std::fprintf(stderr, "[DELOS graphics] decoder unavailable: api=vaapi codec=av1 device=%s operation=query-profiles (no AV1 profile)\n",
                        device.empty() ? "default" : device.c_str());
                    av_buffer_unref(&hardware);
                    continue;
                }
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

bool FfmpegVideoDecoder::canDecode(int moonlightVideoFormat) {
    const AVCodecID codecId = codecOf(moonlightVideoFormat);
    if (codecId == AV_CODEC_ID_NONE) return false;
    if (decoderFor(codecId, AV_HWDEVICE_TYPE_NONE) != nullptr) return true;
    // Without a software decoder (AV1 without dav1d) only a GPU whose video engine has the codec decodes it
    if (codecId != AV_CODEC_ID_AV1 || decoderFor(codecId, AV_HWDEVICE_TYPE_VAAPI) == nullptr) return false;
    av_log_set_level(AV_LOG_ERROR);
    for (const auto& device : vaapiDeviceCandidates()) {
        AVBufferRef* hardware = nullptr;
        if (av_hwdevice_ctx_create(&hardware, AV_HWDEVICE_TYPE_VAAPI, device.c_str(), nullptr, 0) != 0) continue;
        const bool decodes = vaapiDecodesAv1(hardware);
        av_buffer_unref(&hardware);
        if (decodes) return true;
    }
    return false;
}

bool FfmpegVideoDecoder::canDecodeMain10InHardware(int moonlightVideoFormat) {
    const AVCodecID codecId = codecOf(moonlightVideoFormat);
    const VAProfile wanted = codecId == AV_CODEC_ID_HEVC ? VAProfileHEVCMain10 : (codecId == AV_CODEC_ID_AV1 ? VAProfileAV1Profile0 : VAProfileNone);
    if (wanted == VAProfileNone || decoderFor(codecId, AV_HWDEVICE_TYPE_VAAPI) == nullptr) return false;
    av_log_set_level(AV_LOG_ERROR);
    for (const auto& device : vaapiDeviceCandidates()) {
        AVBufferRef* hardware = nullptr;
        if (av_hwdevice_ctx_create(&hardware, AV_HWDEVICE_TYPE_VAAPI, device.c_str(), nullptr, 0) != 0) continue;
        auto* va = static_cast<AVVAAPIDeviceContext*>(reinterpret_cast<AVHWDeviceContext*>(hardware->data)->hwctx);
        std::vector<VAProfile> profiles(static_cast<size_t>(std::max(vaMaxNumProfiles(va->display), 1)));
        int count = 0;
        bool decodes = false;
        if (vaQueryConfigProfiles(va->display, profiles.data(), &count) == VA_STATUS_SUCCESS &&
            std::find(profiles.begin(), profiles.begin() + count, wanted) != profiles.begin() + count) {
            std::vector<VAEntrypoint> entrypoints(static_cast<size_t>(std::max(vaMaxNumEntrypoints(va->display), 1)));
            int entrypointCount = 0;
            decodes = vaQueryConfigEntrypoints(va->display, wanted, entrypoints.data(), &entrypointCount) == VA_STATUS_SUCCESS &&
                std::find(entrypoints.begin(), entrypoints.begin() + entrypointCount, VAEntrypointVLD) != entrypoints.begin() + entrypointCount;
        }
        av_buffer_unref(&hardware);
        if (decodes) return true;
    }
    return false;
}

bool FfmpegVideoDecoder::open(int moonlightVideoFormat, int width, int height, bool preferHardware,
                              const std::string& preferredHardwareApi) {
    close();
    if (width < 1 || height < 1 || width > 8192 || height > 8192) return false;
    impl->codecId = codecOf(moonlightVideoFormat);
    if (impl->codecId == AV_CODEC_ID_NONE) return false;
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
            if (decoderFor(impl->codecId, type) == nullptr) continue;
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
/** Copies [rows] rows of [bytes] each; one copy when both sides are packed alike. */
void copyPlane(uint8_t* destination, int destinationStride, const uint8_t* source, int sourceStride, int bytes, int rows) {
    if (destinationStride == sourceStride && sourceStride == bytes) {
        std::memcpy(destination, source, static_cast<size_t>(bytes) * rows);
        return;
    }
    for (int y = 0; y < rows; ++y)
        std::memcpy(destination + static_cast<size_t>(y) * destinationStride, source + static_cast<size_t>(y) * sourceStride, bytes);
}

/** The slot's three planes. */
struct Yuv420Target {
    uint8_t* luma;
    uint8_t* cb;
    uint8_t* cr;
    int lumaStride;
    int chromaStride;
};

/** Writes [source] into the planar 4:2:0 [target]: plane copies for 4:2:0 planar and NV12, swscale for anything else. */
bool copyToYuv420(FfmpegVideoDecoder::Impl* state, const AVFrame* source, const Yuv420Target& target) {
    const int width = source->width;
    const int height = source->height;
    const int chromaWidth = (width + 1) / 2;
    const int chromaHeight = (height + 1) / 2;
    switch (source->format) {
        case AV_PIX_FMT_YUV420P:
        case AV_PIX_FMT_YUVJ420P:
            copyPlane(target.luma, target.lumaStride, source->data[0], source->linesize[0], width, height);
            copyPlane(target.cb, target.chromaStride, source->data[1], source->linesize[1], chromaWidth, chromaHeight);
            copyPlane(target.cr, target.chromaStride, source->data[2], source->linesize[2], chromaWidth, chromaHeight);
            return true;
        case AV_PIX_FMT_NV12:
            copyPlane(target.luma, target.lumaStride, source->data[0], source->linesize[0], width, height);
            for (int y = 0; y < chromaHeight; ++y) {
                const uint8_t* pairs = source->data[1] + static_cast<size_t>(y) * source->linesize[1];
                uint8_t* cb = target.cb + static_cast<size_t>(y) * target.chromaStride;
                uint8_t* cr = target.cr + static_cast<size_t>(y) * target.chromaStride;
                for (int x = 0; x < chromaWidth; ++x) {
                    cb[x] = pairs[2 * x];
                    cr[x] = pairs[2 * x + 1];
                }
            }
            return true;
        default:
            break;
    }
    if (state->scaler == nullptr || width != state->scalerWidth || height != state->scalerHeight || source->format != state->scalerFormat) {
        state->scaler = sws_getCachedContext(state->scaler, width, height, static_cast<AVPixelFormat>(source->format),
            width, height, AV_PIX_FMT_YUV420P, SWS_FAST_BILINEAR, nullptr, nullptr, nullptr);
        if (state->scaler == nullptr) return false;
        state->scalerWidth = width;
        state->scalerHeight = height;
        state->scalerFormat = source->format;
    }
    uint8_t* output[] = {target.luma, target.cb, target.cr, nullptr};
    int strides[] = {target.lumaStride, target.chromaStride, target.chromaStride, 0};
    return sws_scale(state->scaler, source->data, source->linesize, 0, height, output, strides) == height;
}

bool convertDecodedFrame(FfmpegVideoDecoder::Impl* state, const AVFrame* decoded,
                         FfmpegVideoDecoder::SurfaceProvider& surfaceProvider,
                         FfmpegVideoDecoder::FramePresented& framePresented,
                         FfmpegVideoDecoder::DirectFrameSubmit& directFrameSubmit,
                         int frameNumber, int64_t ptsUs, bool hdr, int colorSpace, int& frameSlot,
                         FfmpegVideoDecoder::Diagnostics& stats) {
    AVFrame* source = const_cast<AVFrame*>(decoded);
    // A hardware frame first goes to the GPU presentation as it is (its AVBufferRefs retained there). Only a refused frame takes
    // the CPU mapping/transfer and the NV12 copy below.
    if (state->hardware && decoded->format == state->hardwarePixelFormat && directFrameSubmit &&
        directFrameSubmit(decoded, frameNumber, ptsUs, colorSpace)) {
        ++stats.framesDelivered;
        ++stats.directFramesSubmitted;
        ++state->hardwareFrames;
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
    if (!surfaceProvider(width, height, surface) || surface.lumaRowBytes < width || surface.chromaRowBytes < (width + 1) / 2) {
        ++stats.errors;
        ++stats.droppedFrames;
        return false;
    }
    const int preferred = frameSlot++ % FfmpegVideoSurface::kSlots;
    const int slot = surface.chooseSlot ? surface.chooseSlot(preferred) : preferred;
    if (slot < 0 || slot >= FfmpegVideoSurface::kSlots) {
        ++stats.droppedFrames;
        return true;
    }
    const Yuv420Target target{reinterpret_cast<uint8_t*>(surface.luma[slot]), reinterpret_cast<uint8_t*>(surface.cb[slot]),
        reinterpret_cast<uint8_t*>(surface.cr[slot]), surface.lumaRowBytes, surface.chromaRowBytes};
    if (target.luma == nullptr || target.cb == nullptr || target.cr == nullptr || !copyToYuv420(state, source, target)) {
        ++stats.errors;
        ++stats.droppedFrames;
        return false;
    }
    const VideoColour colour = frameColour(source, colorSpace);
    if (framePresented(slot, width, height, frameNumber, ptsUs, hdr, colour.colorSpace, colour.fullRange)) ++stats.framesDelivered;
    else ++stats.droppedFrames;
    return true;
}

int receiveFrames(FfmpegVideoDecoder::Impl* state, FfmpegVideoDecoder::SurfaceProvider& surfaceProvider,
                  FfmpegVideoDecoder::FramePresented& framePresented,
                  FfmpegVideoDecoder::DirectFrameSubmit& directFrameSubmit, int& frameSlot, int& framesDecoded,
                  FfmpegVideoDecoder::Diagnostics& stats) {
    int result = 0;
    while ((result = avcodec_receive_frame(state->codecContext, state->decodedFrame)) >= 0) {
        ++framesDecoded;
        ++stats.framesDecoded;
        // Missing provenance cannot borrow a newer frame's completion timestamp.
        const FrameMetadata unknown{0, AV_NOPTS_VALUE, state->lastHdr, state->lastColorSpace};
        const auto* buffer = state->decodedFrame->opaque_ref;
        const FrameMetadata& metadata = buffer != nullptr && buffer->size == sizeof(FrameMetadata)
            ? *reinterpret_cast<const FrameMetadata*>(buffer->data) : unknown;
        // Decoding ends here (Moonlight Qt counts up to avcodec_receive_frame too); the hand-off to the window is timed apart
        const auto handOff = std::chrono::steady_clock::now();
        const bool handed = convertDecodedFrame(state, state->decodedFrame, surfaceProvider, framePresented, directFrameSubmit,
                                                metadata.number, metadata.ptsUs, metadata.hdr, metadata.colorSpace, frameSlot, stats);
        stats.handOffNanos += static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now() - handOff).count());
        if (!handed) {
            ++stats.errors;
            av_frame_unref(state->decodedFrame);
            return AVERROR(EIO);
        }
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
    packet.opaque_ref = av_buffer_alloc(sizeof(FrameMetadata));
    if (packet.opaque_ref == nullptr) return AVERROR(ENOMEM);
    *reinterpret_cast<FrameMetadata*>(packet.opaque_ref->data) = {frameNumber, ptsUs, hdr, colorSpace};
    int result = avcodec_send_packet(state->codecContext, &packet);
    if (result == AVERROR(EAGAIN)) {
        result = receiveFrames(state, surfaceProvider, framePresented, directFrameSubmit, frameSlot, framesDecoded, stats);
        if (result == 0) result = avcodec_send_packet(state->codecContext, &packet);
    }
    av_packet_unref(&packet); // the decoder retains its own opaque reference for later output
    if (result < 0) return result;
    return receiveFrames(state, surfaceProvider, framePresented, directFrameSubmit, frameSlot, framesDecoded, stats);
}
} // namespace

int FfmpegVideoDecoder::submit(const uint8_t* data, size_t length, int frameNumber,
                               int frameType, int64_t presentationTimeUs, bool hdr, int colorSpace) {
    (void)frameType;
    if (impl->codecContext == nullptr || data == nullptr || length == 0 || length > static_cast<size_t>(INT_MAX)) return DR_NEED_IDR;
    const int before = framesDecoded;
    ++stats.packetsSubmitted;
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
        result = receiveFrames(impl, provideSurface, presentFrame, submitDirectFrame, impl->frameSlot, framesDecoded, stats);
        if (result == 0) result = avcodec_send_packet(impl->codecContext, nullptr);
    }
    if (result < 0 && result != AVERROR_EOF) return result;
    return receiveFrames(impl, provideSurface, presentFrame, submitDirectFrame, impl->frameSlot, framesDecoded, stats);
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

const char* FfmpegVideoDecoder::codecName() const {
    return impl != nullptr && impl->codecContext != nullptr && impl->codecContext->codec != nullptr
        ? impl->codecContext->codec->name : "unavailable";
}
