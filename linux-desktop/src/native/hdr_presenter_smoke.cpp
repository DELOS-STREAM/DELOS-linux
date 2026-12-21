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
#include <atomic>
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

/**
 * The same picture as PyroWave's HDR10 frames reach the presenter (moonlight_core_bridge.cpp presentPyroWaveHdr): three planes of
 * 16-bit UNORM samples (yuv420p16, the decoder's R16 planes), each 10-bit code scaled to the full 16 bits, chroma centre-sited.
 */
AVFrame* planar16Frame(const AVFrame* p010) {
    AVFrame* frame = av_frame_alloc();
    if (frame == nullptr) return nullptr;
    frame->format = AV_PIX_FMT_YUV420P16;
    frame->width = kWidth;
    frame->height = kHeight;
    if (av_frame_get_buffer(frame, 32) < 0) { av_frame_free(&frame); return nullptr; }
    const auto unorm = [](uint16_t p010Sample) { return static_cast<uint16_t>(std::lround((p010Sample >> 6) * 65535.0 / 1023.0)); };
    for (int y = 0; y < kHeight; ++y) {
        const auto* source = reinterpret_cast<const uint16_t*>(p010->data[0] + static_cast<size_t>(y) * p010->linesize[0]);
        auto* row = reinterpret_cast<uint16_t*>(frame->data[0] + static_cast<size_t>(y) * frame->linesize[0]);
        for (int x = 0; x < kWidth; ++x) row[x] = unorm(source[x]);
    }
    for (int y = 0; y < kHeight / 2; ++y) {
        const auto* source = reinterpret_cast<const uint16_t*>(p010->data[1] + static_cast<size_t>(y) * p010->linesize[1]);
        auto* cb = reinterpret_cast<uint16_t*>(frame->data[1] + static_cast<size_t>(y) * frame->linesize[1]);
        auto* cr = reinterpret_cast<uint16_t*>(frame->data[2] + static_cast<size_t>(y) * frame->linesize[2]);
        for (int x = 0; x < kWidth / 2; ++x) {
            cb[x] = unorm(source[2 * x]);
            cr[x] = unorm(source[2 * x + 1]);
        }
    }
    frame->color_primaries = p010->color_primaries;
    frame->color_trc = p010->color_trc;
    frame->colorspace = p010->colorspace;
    frame->color_range = p010->color_range;
    frame->chroma_location = AVCHROMA_LOC_CENTER;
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
 * The stream's start as DELOS makes it: the window opens and shows at once, clear (nothing of it is seen while the window manager
 * opens it), until the reveal time has passed and the interface's first picture is in it; from then on it draws every frame in HDR10
 * under the interface, with the menu's blur for the second second. False when it showed anything before the reveal, did not show its
 * content after it, or presented a frame that was not PQ. This program's main thread is SDL's owner: it pumps the events and makes
 * every window call.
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
    constexpr int kRevealMs = 300;
    char opened[256]{};
    if (!api->openWindow(kWidth, kHeight, nullptr, opened, sizeof(opened)) || !api->start(60, 0, kRevealMs)) {
        std::printf("[hdr smoke] window: FAIL the stream window did not open (%s; %s)\n", opened, report);
        api->closeWindow();
        return false;
    }
    const auto stat = [&](int index) {
        uint64_t values[DELOS_HDR_STAT_COUNT]{};
        api->stats(values, DELOS_HDR_STAT_COUNT);
        return values[index];
    };
    // The stream's pacing as Lowest latency runs it (StreamPacing in DELOS): every draw shows the newest frame
    static std::atomic<int64_t> newest{-1};
    newest = -1;
    api->setPacing([](void*, int pace) -> int64_t { return pace == DELOS_HDR_PACE_BEGIN ? newest.load() : 0; }, nullptr);
    int64_t sequence = 0;
    const auto run = [&](int milliseconds) {
        const auto end = std::chrono::steady_clock::now() + std::chrono::milliseconds(milliseconds);
        while (std::chrono::steady_clock::now() < end) {
            api->pumpEvents();
            const int slot = static_cast<int>(sequence % DELOS_HDR_FRAME_SLOTS);
            if (api->submit(frame, &metadata, slot)) {
                newest = (++sequence << 8) | slot;
                api->framePublished();
            }
            std::this_thread::sleep_for(std::chrono::microseconds(11111));
        }
    };
    // Shown, with frames but no interface yet: it stays clear
    api->setVisible(true);
    const auto shown = std::chrono::steady_clock::now();
    run(150);
    const uint64_t revealedWithoutInterface = stat(DELOS_HDR_STAT_REVEALED);
    // The interface's first picture: a translucent white band across the middle, premultiplied; the window shows its content once the
    // reveal time has passed, not before
    const int width = static_cast<int>(stat(DELOS_HDR_STAT_DRAWABLE_WIDTH));
    const int height = static_cast<int>(stat(DELOS_HDR_STAT_DRAWABLE_HEIGHT));
    std::vector<uint8_t> band(static_cast<size_t>(std::max(width, 1)) * std::max(height, 1) * 4, 0);
    for (int y = height / 3; y < 2 * height / 3; ++y) std::fill_n(&band[static_cast<size_t>(y) * width * 4], width * 4, uint8_t{160});
    const bool published = width > 0 && height > 0 && delos_hdr_smoke_interface(band.data(), width, height);
    run(50);
    const auto early = std::chrono::steady_clock::now() - shown;
    const uint64_t revealedEarly = stat(DELOS_HDR_STAT_REVEALED);
    run(kRevealMs);
    const uint64_t revealed = stat(DELOS_HDR_STAT_REVEALED);
    run(1000);
    // The menu's blur behind it, with the Compact capsule's blurred backdrop over it, while the interface's thread publishes picture
    // after picture as an animation does and the frames keep coming: the presenter's thread draws them, and neither side ever waits
    // on the other for good
    const DelosHdrEffect blur{1.0f, 24.0f, 0.0f, {1.0f, 1.0f}, 0.0f, 0.0f, 0.0f, 0.0f, {46.0f, 46.0f, 600.0f, 64.0f}, {32.0f, 32.0f},
                              12.0f, 1.0f, 1};
    api->setEffect(&blur);
    const uint64_t picturesBefore = stat(DELOS_HDR_STAT_INTERFACE_PICTURES);
    std::atomic<bool> animating{true};
    std::atomic<bool> animated{false};
    std::thread watchdog([&] {
        const auto limit = std::chrono::steady_clock::now() + std::chrono::seconds(10);
        while (!animated && std::chrono::steady_clock::now() < limit) std::this_thread::sleep_for(std::chrono::milliseconds(20));
        if (animated) return;
        std::printf("[hdr smoke] window: FAIL the interface's thread and the window waited on each other (a deadlock)\n");
        std::fflush(stdout);
        std::_Exit(1);
    });
    // A picture every 5 ms, faster than the display: a picture often waits while the presenter draws or presents
    std::thread animation([&] {
        while (animating) {
            delos_hdr_smoke_interface(band.data(), width, height);
            std::this_thread::sleep_for(std::chrono::milliseconds(5));
        }
    });
    run(1000);
    animating = false;
    animation.join();
    animated = true;
    watchdog.join();
    const uint64_t animatedPictures = stat(DELOS_HDR_STAT_INTERFACE_PICTURES) - picturesBefore;
    uint64_t stats[DELOS_HDR_STAT_COUNT]{};
    api->stats(stats, DELOS_HDR_STAT_COUNT);
    // The stream's end: the window keeps its picture, goes clear and hides (the reverse of its opening)
    api->hold();
    api->setVisible(false);
    api->stop();
    api->setPacing(nullptr, nullptr);
    api->closeWindow();
    const bool earlyEnough = early < std::chrono::milliseconds(kRevealMs);
    const bool ok = published && revealedWithoutInterface == 0 && (!earlyEnough || revealedEarly == 0) && revealed > 0 &&
        stats[DELOS_HDR_STAT_PRESENTED] > 0 && stats[DELOS_HDR_STAT_HDR_FRAMES] == stats[DELOS_HDR_STAT_PRESENTED] &&
        stats[DELOS_HDR_STAT_INTERFACE_PICTURES] >= 1 && stats[DELOS_HDR_STAT_EFFECT_DRAWN] == 1 && animatedPictures >= 30;
    std::printf("[hdr smoke] window: %s interface=%s revealedWithoutInterface=%llu revealedBeforeTime=%llu revealed=%llu presented=%llu "
        "hdrFrames=%llu dropped=%llu interfacePictures=%llu animatedPictures=%llu effectDrawn=%llu drawable=%llux%llu refresh=%.0f (%s; %s)\n",
        ok ? "PASS" : "FAIL", published ? "yes" : "no", static_cast<unsigned long long>(revealedWithoutInterface),
        static_cast<unsigned long long>(revealedEarly), static_cast<unsigned long long>(revealed),
        static_cast<unsigned long long>(stats[DELOS_HDR_STAT_PRESENTED]), static_cast<unsigned long long>(stats[DELOS_HDR_STAT_HDR_FRAMES]),
        static_cast<unsigned long long>(stats[DELOS_HDR_STAT_DROPPED]),
        static_cast<unsigned long long>(stats[DELOS_HDR_STAT_INTERFACE_PICTURES]), static_cast<unsigned long long>(animatedPictures),
        static_cast<unsigned long long>(stats[DELOS_HDR_STAT_EFFECT_DRAWN]), static_cast<unsigned long long>(stats[DELOS_HDR_STAT_DRAWABLE_WIDTH]),
        static_cast<unsigned long long>(stats[DELOS_HDR_STAT_DRAWABLE_HEIGHT]), stats[DELOS_HDR_STAT_REFRESH_MILLIHZ] / 1000.0, opened, report);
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
    if (vulkan) {
        AVFrame* planar = planar16Frame(software);
        bool unused = false;
        ok = planar != nullptr && offscreen("software yuv420p16 (PyroWave HDR10)", planar, metadata, unused) && ok;
        av_frame_free(&planar);
    }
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
