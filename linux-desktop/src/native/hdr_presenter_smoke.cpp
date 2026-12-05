// SPDX-License-Identifier: GPL-3.0-or-later
// delos-hdr-smoke [--window | --probe]: the HDR presenter's check, not part of the user package. A P010 BT.2020 PQ test picture goes
// through the presenter's mapping and renderer without a window (as uploaded planes and, where VA-API has P010 surfaces, through a
// VA-API surface's dma-buf), and with --window into the stream window's HDR10 swapchain when this session offers one. --probe only
// prints what the presenter finds in this session (a hidden window: nothing shows). A part this machine cannot run is skipped and
// says why; the exit status is non-zero only for a part that ran and failed.
#include "hdr_presenter_smoke.h"

extern "C" {
#include <libavutil/frame.h>
#include <libavutil/hwcontext.h>
}

#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <thread>
#include <vector>
#include <algorithm>

namespace {
constexpr int kWidth = 256;
constexpr int kHeight = 144;

/** A 10-bit limited-range luma code of the PQ value [pq], in P010's high bits. */
uint16_t lumaCode(float pq) { return static_cast<uint16_t>((64 + std::lround(pq * 876.0f)) << 6); }

/** The test picture: grey at the PQ code of HDR reference white on the left, 1000 nits on the right, tagged BT.2020 PQ. */
AVFrame* testFrame() {
    AVFrame* frame = av_frame_alloc();
    if (frame == nullptr) return nullptr;
    frame->format = AV_PIX_FMT_P010LE;
    frame->width = kWidth;
    frame->height = kHeight;
    if (av_frame_get_buffer(frame, 32) < 0) { av_frame_free(&frame); return nullptr; }
    for (int y = 0; y < kHeight; ++y) {
        auto* row = reinterpret_cast<uint16_t*>(frame->data[0] + static_cast<size_t>(y) * frame->linesize[0]);
        for (int x = 0; x < kWidth; ++x) row[x] = lumaCode(x < kWidth / 2 ? kSmokeGreyPq : kSmokeBrightPq);
    }
    for (int y = 0; y < kHeight / 2; ++y) {
        auto* row = reinterpret_cast<uint16_t*>(frame->data[1] + static_cast<size_t>(y) * frame->linesize[1]);
        for (int x = 0; x < kWidth; ++x) row[x] = static_cast<uint16_t>(512 << 6);
    }
    frame->color_primaries = AVCOL_PRI_BT2020;
    frame->color_trc = AVCOL_TRC_SMPTE2084;
    frame->colorspace = AVCOL_SPC_BT2020_NCL;
    frame->color_range = AVCOL_RANGE_MPEG;
    return frame;
}

/** A host's HDR10 metadata: BT.2020 primaries, D65, a 1000-nit mastering display. */
DelosHdrMetadata testMetadata() {
    DelosHdrMetadata metadata{};
    const float primaries[3][2] = {{0.708f, 0.292f}, {0.170f, 0.797f}, {0.131f, 0.046f}};
    for (int i = 0; i < 3; ++i)
        for (int c = 0; c < 2; ++c) metadata.primaries[i][c] = static_cast<uint16_t>(std::lround(primaries[i][c] * 50000));
    metadata.whitePoint[0] = 15635;
    metadata.whitePoint[1] = 16450;
    metadata.maxDisplayLuminance = 1000;
    metadata.minDisplayLuminance = 50;
    metadata.maxContentLightLevel = 1000;
    metadata.maxFrameAverageLightLevel = 400;
    return metadata;
}

/** [software] in a VA-API P010 surface; null where no render node has one. */
AVFrame* vaapiFrame(const AVFrame* software) {
    for (int node = 128; node < 136; ++node) {
        const std::string path = "/dev/dri/renderD" + std::to_string(node);
        AVBufferRef* device = nullptr;
        if (av_hwdevice_ctx_create(&device, AV_HWDEVICE_TYPE_VAAPI, path.c_str(), nullptr, 0) < 0) continue;
        AVBufferRef* frames = av_hwframe_ctx_alloc(device);
        AVFrame* hardware = nullptr;
        if (frames != nullptr) {
            auto* context = reinterpret_cast<AVHWFramesContext*>(frames->data);
            context->format = AV_PIX_FMT_VAAPI;
            context->sw_format = AV_PIX_FMT_P010LE;
            context->width = kWidth;
            context->height = kHeight;
            context->initial_pool_size = 2;
            hardware = av_frame_alloc();
            if (av_hwframe_ctx_init(frames) < 0 || hardware == nullptr || av_hwframe_get_buffer(frames, hardware, 0) < 0 ||
                av_hwframe_transfer_data(hardware, software, 0) < 0 || av_frame_copy_props(hardware, software) < 0) {
                av_frame_free(&hardware);
            }
        }
        av_buffer_unref(&frames);
        av_buffer_unref(&device);
        if (hardware != nullptr) return hardware;
    }
    return nullptr;
}

/** Runs the offscreen check on [frame]; false when it ran and failed. */
bool offscreen(const char* name, const AVFrame* frame, const DelosHdrMetadata& metadata, bool& vulkan) {
    char report[768]{};
    const int result = delos_hdr_offscreen_check(frame, &metadata, report, sizeof(report));
    vulkan = result != 0;
    std::printf("[hdr smoke] %s: %s %s\n", name, result > 0 ? "PASS" : (result < 0 ? "FAIL" : "SKIP"), report);
    return result >= 0;
}

/**
 * The stream's start as DELOS makes it: the window opens hidden and the frames become SDR pictures for the DELOS window, then it
 * shows [frame] for two seconds, the second one under a translucent interface band and with the menu's blur; false when no SDR
 * picture came or the window opened with HDR10 and did not present it in PQ. This program's main thread is SDL's owner: it pumps
 * the events and makes every window call.
 */
bool window(const AVFrame* frame, const DelosHdrMetadata& metadata) {
    if (std::getenv("WAYLAND_DISPLAY") == nullptr && std::getenv("DISPLAY") == nullptr) {
        std::printf("[hdr smoke] window: SKIP no window system in this session\n");
        return true;
    }
    const DelosHdrApi* api = delos_hdr_api();
    char report[768]{};
    const int probe = api->probe(report, sizeof(report));
    if (probe != DELOS_HDR_PROBE_HDR10) {
        std::printf("[hdr smoke] window: SKIP no HDR10 swapchain here: %s\n", report);
        return true;
    }
    char opened[256]{};
    if (!api->openWindow(kWidth, kHeight, nullptr, opened, sizeof(opened)) || !api->start(60, 0)) {
        std::printf("[hdr smoke] window: FAIL the stream window did not open (%s; %s)\n", opened, report);
        api->closeWindow();
        return false;
    }
    // Hidden: the frames become SDR pictures (the DELOS window shows them until the launch tunnel has opened)
    api->setPreview(kWidth, kHeight);
    std::vector<uint8_t> picture(static_cast<size_t>(kWidth) * kHeight * 4, 0);
    uint64_t pictureId = 0;
    int pictureWidth = 0;
    int pictureHeight = 0;
    for (int i = 0; i < 20 && pictureId == 0; ++i) {
        api->pumpEvents();
        api->submit(frame, &metadata);
        pictureId = api->waitPreview(0, picture.data(), kWidth * 4, kWidth, kHeight, &pictureWidth, &pictureHeight, 50);
    }
    uint64_t hidden[DELOS_HDR_STAT_COUNT]{};
    api->stats(hidden, DELOS_HDR_STAT_COUNT);
    api->setPreview(0, 0);
    api->setVisible(true);
    const auto start = std::chrono::steady_clock::now();
    bool interface = false;
    while (std::chrono::steady_clock::now() - start < std::chrono::seconds(2)) {
        api->pumpEvents();
        if (!interface && std::chrono::steady_clock::now() - start > std::chrono::seconds(1)) {
            // A translucent white band across the middle, premultiplied as Skia gives it, and the menu's blur behind it
            uint64_t sizes[DELOS_HDR_STAT_COUNT]{};
            api->stats(sizes, DELOS_HDR_STAT_COUNT);
            const int width = static_cast<int>(sizes[DELOS_HDR_STAT_DRAWABLE_WIDTH]);
            const int height = static_cast<int>(sizes[DELOS_HDR_STAT_DRAWABLE_HEIGHT]);
            if (width > 0 && height > 0) {
                std::vector<uint8_t> band(static_cast<size_t>(width) * height * 4, 0);
                for (int y = height / 3; y < 2 * height / 3; ++y) std::fill_n(&band[static_cast<size_t>(y) * width * 4], width * 4, uint8_t{160});
                api->setOverlay(band.data(), width, height, width * 4, false);
                const DelosHdrEffect blur{1.0f, 24.0f};
                api->setEffect(&blur);
            }
            interface = true;
        }
        api->submit(frame, &metadata);
        std::this_thread::sleep_for(std::chrono::microseconds(11111));
    }
    uint64_t stats[DELOS_HDR_STAT_COUNT]{};
    api->stats(stats, DELOS_HDR_STAT_COUNT);
    api->stop();
    api->closeWindow();
    const bool ok = pictureId > 0 && pictureWidth == kWidth && pictureHeight == kHeight && hidden[DELOS_HDR_STAT_PRESENTED] == 0 &&
        stats[DELOS_HDR_STAT_PRESENTED] > 0 && stats[DELOS_HDR_STAT_HDR_FRAMES] == stats[DELOS_HDR_STAT_PRESENTED];
    std::printf("[hdr smoke] window: %s sdrPicture=%s %dx%d presentedHidden=%llu presented=%llu hdrFrames=%llu dropped=%llu "
        "drawable=%llux%llu (%s; %s)\n", ok ? "PASS" : "FAIL", pictureId > 0 ? "yes" : "no", pictureWidth, pictureHeight,
        static_cast<unsigned long long>(hidden[DELOS_HDR_STAT_PRESENTED]),
        static_cast<unsigned long long>(stats[DELOS_HDR_STAT_PRESENTED]), static_cast<unsigned long long>(stats[DELOS_HDR_STAT_HDR_FRAMES]),
        static_cast<unsigned long long>(stats[DELOS_HDR_STAT_DROPPED]), static_cast<unsigned long long>(stats[DELOS_HDR_STAT_DRAWABLE_WIDTH]),
        static_cast<unsigned long long>(stats[DELOS_HDR_STAT_DRAWABLE_HEIGHT]), opened, report);
    return ok;
}
} // namespace

int main(int argc, char** argv) {
    if (argc > 1 && std::strcmp(argv[1], "--probe") == 0) {
        char report[768]{};
        const int probe = delos_hdr_api()->probe(report, sizeof(report));
        std::printf("[hdr smoke] probe: %s %s\n", probe == DELOS_HDR_PROBE_HDR10 ? "HDR10" : (probe == DELOS_HDR_PROBE_SDR ? "SDR" : "UNAVAILABLE"), report);
        return 0;
    }
    const bool withWindow = argc > 1 && std::strcmp(argv[1], "--window") == 0;
    AVFrame* software = testFrame();
    if (software == nullptr) { std::printf("[hdr smoke] FAIL no test frame\n"); return 1; }
    const DelosHdrMetadata metadata = testMetadata();
    bool ok = true;
    bool vulkan = false;
    ok = offscreen("software P010", software, metadata, vulkan) && ok;
    AVFrame* hardware = vulkan ? vaapiFrame(software) : nullptr;
    if (hardware != nullptr) {
        bool unused = false;
        ok = offscreen("VA-API P010 (dma-buf)", hardware, metadata, unused) && ok;
    } else if (vulkan) {
        std::printf("[hdr smoke] VA-API P010 (dma-buf): SKIP no VA-API P010 surface on this machine\n");
    }
    if (withWindow && vulkan) ok = window(hardware != nullptr ? hardware : software, metadata) && ok;
    else std::printf("[hdr smoke] window: SKIP %s\n", vulkan ? "(run with --window in a desktop or gamescope session)" : "no Vulkan device");
    av_frame_free(&hardware);
    av_frame_free(&software);
    return ok ? 0 : 1;
}
