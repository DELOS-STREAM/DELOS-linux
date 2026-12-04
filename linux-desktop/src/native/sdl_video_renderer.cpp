// SPDX-License-Identifier: GPL-3.0-or-later
#include "sdl_video_renderer.h"

#include <SDL.h>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <deque>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>
#include <sys/resource.h>

namespace DelosSdlVideo {
namespace {
struct Frame {
    std::vector<uint8_t> yuv; // the luma plane, then the Cb and the Cr plane, all packed
    int width = 0, height = 0;
    SDL_YUV_CONVERSION_MODE mode = SDL_YUV_CONVERSION_BT709;
    uint64_t decodedAtNanos = 0, number = 0;
};
constexpr int kRec601 = 0; // Moonlight's COLORSPACE_REC_601
std::mutex mutex;
std::deque<Frame> queue;
SDL_Window* window = nullptr;
SDL_Renderer* renderer = nullptr;
SDL_Texture* texture = nullptr;
std::thread::id ownerThread;
int textureWidth = 0, textureHeight = 0, targetFps = 60;
SDL_YUV_CONVERSION_MODE textureMode = SDL_YUV_CONVERSION_BT709;
bool running = false;
bool broken = false;
int consecutiveBadWindows = 0;
uint64_t submitted = 0, rendered = 0, skipped = 0, failures = 0;
uint64_t metricsRenderedBase = 0, latencySamples = 0, latencyTotalNanos = 0;
std::chrono::steady_clock::time_point metricsAt, nextPresent;
std::chrono::steady_clock::time_point lastPresent;
double cpuSecondsAtMetrics = 0.0;
double pacingJitterTotalMs = 0.0;
uint64_t pacingSamples = 0;

double processCpuSeconds() {
    rusage usage{};
    if (getrusage(RUSAGE_SELF, &usage) != 0) return -1.0;
    return usage.ru_utime.tv_sec + usage.ru_utime.tv_usec / 1'000'000.0 +
           usage.ru_stime.tv_sec + usage.ru_stime.tv_usec / 1'000'000.0;
}

bool onOwnerThread(const char* operation) {
    if (std::this_thread::get_id() == ownerThread) return true;
    std::fprintf(stderr, "[DELOS SDL video] rejected %s from non-owner thread\n", operation);
    return false;
}
}

bool start(int width, int height, int frameRate, const std::string& preferredRenderer) {
    stop();
    ownerThread = std::this_thread::get_id();
    targetFps = std::clamp(frameRate, 1, 240);
    const char* preference = std::getenv("DELOS_SDL_RENDERER");
    const bool forceSoftware = preference != nullptr && std::strcmp(preference, "software") == 0;
    std::string rendererAttemptErrors;
    int selectedDriver = -1;
    if (!preferredRenderer.empty()) {
        const int count = SDL_GetNumRenderDrivers();
        for (int index = 0; index < count; ++index) {
            SDL_RendererInfo candidate{};
            if (SDL_GetRenderDriverInfo(index, &candidate) == 0 && candidate.name != nullptr && preferredRenderer == candidate.name) {
                selectedDriver = index;
                break;
            }
        }
        if (selectedDriver < 0) rendererAttemptErrors = " selected renderer unavailable: " + preferredRenderer;
    }
    if (SDL_InitSubSystem(SDL_INIT_VIDEO | SDL_INIT_EVENTS) == 0) {
        window = SDL_CreateWindow("DELOS — Game Stream", SDL_WINDOWPOS_CENTERED,
            SDL_WINDOWPOS_CENTERED, width, height,
            SDL_WINDOW_FULLSCREEN_DESKTOP | SDL_WINDOW_ALLOW_HIGHDPI | SDL_WINDOW_RESIZABLE);
        if (window != nullptr) {
            if (!forceSoftware) {
                renderer = SDL_CreateRenderer(window, selectedDriver, SDL_RENDERER_ACCELERATED | SDL_RENDERER_PRESENTVSYNC);
                if (renderer == nullptr) {
                    rendererAttemptErrors += " accelerated-vsync: "; rendererAttemptErrors += SDL_GetError();
                    renderer = SDL_CreateRenderer(window, selectedDriver, SDL_RENDERER_ACCELERATED);
                }
                if (renderer == nullptr) { rendererAttemptErrors += " accelerated: "; rendererAttemptErrors += SDL_GetError(); }
            }
            if (renderer == nullptr) renderer = SDL_CreateRenderer(window, selectedDriver, SDL_RENDERER_SOFTWARE);
        }
    }
    if (renderer == nullptr) {
        std::fprintf(stderr, "[DELOS SDL video] initialization failed on UI owner thread: operation=create renderer; error=%s; prior attempts=%s\n", SDL_GetError(), rendererAttemptErrors.c_str());
        if (window != nullptr) SDL_DestroyWindow(window);
        window = nullptr;
        SDL_QuitSubSystem(SDL_INIT_VIDEO | SDL_INIT_EVENTS);
        return false;
    }
    SDL_RendererInfo info{};
    SDL_GetRendererInfo(renderer, &info);
    std::lock_guard<std::mutex> guard(mutex);
    queue.clear(); submitted = rendered = skipped = metricsRenderedBase = latencySamples = latencyTotalNanos = 0;
    failures = 0;
    broken = false; consecutiveBadWindows = 0;
    metricsAt = nextPresent = lastPresent = std::chrono::steady_clock::now();
    cpuSecondsAtMetrics = processCpuSeconds();
    pacingJitterTotalMs = 0; pacingSamples = 0;
    running = true;
    std::fprintf(stderr, "[DELOS SDL video] started owner=UI driver=%s renderer=%s requestedRenderer=%s requested=%dx%d fps=%d rendererPreference=%s fallbackReasons=%s yuv420Texture=active; native-surface interop=not implemented\n",
        SDL_GetCurrentVideoDriver() ? SDL_GetCurrentVideoDriver() : "unknown",
        info.name ? info.name : "unknown", preferredRenderer.empty() ? "auto" : preferredRenderer.c_str(),
        width, height, targetFps, preference ? preference : "auto", rendererAttemptErrors.empty() ? "none" : rendererAttemptErrors.c_str());
    return true;
}

bool submitYuv420(const uint8_t* luma, int lumaRowBytes, const uint8_t* cb, const uint8_t* cr, int chromaRowBytes, int width, int height,
                  int colorSpace, bool fullRange, uint64_t decodedAtNanos, uint64_t frameNumber) {
    const int chromaWidth = (width + 1) / 2;
    const int chromaRows = (height + 1) / 2;
    if (!luma || !cb || !cr || width <= 0 || height <= 0 || lumaRowBytes < width || chromaRowBytes < chromaWidth) return false;
    Frame frame;
    frame.width = width; frame.height = height;
    // SDL 2 knows full-range BT.601 (JPEG) and limited BT.601/BT.709; BT.2020 pictures use the BT.709 matrix
    frame.mode = fullRange ? SDL_YUV_CONVERSION_JPEG : (colorSpace == kRec601 ? SDL_YUV_CONVERSION_BT601 : SDL_YUV_CONVERSION_BT709);
    frame.decodedAtNanos = decodedAtNanos; frame.number = frameNumber;
    const size_t lumaBytes = static_cast<size_t>(width) * height;
    const size_t chromaBytes = static_cast<size_t>(chromaWidth) * chromaRows;
    frame.yuv.resize(lumaBytes + 2 * chromaBytes);
    for (int y = 0; y < height; ++y)
        std::memcpy(frame.yuv.data() + static_cast<size_t>(y) * width, luma + static_cast<size_t>(y) * lumaRowBytes, width);
    for (int y = 0; y < chromaRows; ++y) {
        std::memcpy(frame.yuv.data() + lumaBytes + static_cast<size_t>(y) * chromaWidth, cb + static_cast<size_t>(y) * chromaRowBytes, chromaWidth);
        std::memcpy(frame.yuv.data() + lumaBytes + chromaBytes + static_cast<size_t>(y) * chromaWidth, cr + static_cast<size_t>(y) * chromaRowBytes, chromaWidth);
    }
    std::lock_guard<std::mutex> guard(mutex);
    if (!running || broken) return false;
    ++submitted;
    if (queue.size() == 2) { queue.pop_front(); ++skipped; }
    queue.push_back(std::move(frame));
    return true;
}

bool renderNewest() {
    if (!running || broken || !onOwnerThread("render")) return false;
    SDL_PumpEvents();
    SDL_Event event;
    while (SDL_PeepEvents(&event, 1, SDL_GETEVENT, SDL_WINDOWEVENT, SDL_WINDOWEVENT) > 0) {
        if (event.window.event == SDL_WINDOWEVENT_CLOSE) {
            SDL_HideWindow(window);
            std::fprintf(stderr, "[DELOS SDL video] window close requested; falling back to Compose\n");
            std::lock_guard<std::mutex> guard(mutex); broken = true;
            return false;
        }
    }
    Frame frame;
    {
        std::lock_guard<std::mutex> guard(mutex);
        if (queue.empty()) return true;
        if (queue.size() > 1) skipped += queue.size() - 1;
        frame = std::move(queue.back()); queue.clear();
    }
    if (textureWidth != frame.width || textureHeight != frame.height || textureMode != frame.mode) {
        if (texture != nullptr) SDL_DestroyTexture(texture);
        // SDL takes a YUV texture's conversion from the mode set when the texture is made
        SDL_SetYUVConversionMode(frame.mode);
        texture = SDL_CreateTexture(renderer, SDL_PIXELFORMAT_IYUV, SDL_TEXTUREACCESS_STREAMING, frame.width, frame.height);
        textureWidth = texture ? frame.width : 0; textureHeight = texture ? frame.height : 0;
        textureMode = frame.mode;
    }
    const int chromaWidth = (frame.width + 1) / 2;
    const uint8_t* lumaPlane = frame.yuv.data();
    const uint8_t* cbPlane = lumaPlane + static_cast<size_t>(frame.width) * frame.height;
    const uint8_t* crPlane = cbPlane + static_cast<size_t>(chromaWidth) * ((frame.height + 1) / 2);
    if (texture == nullptr || SDL_UpdateYUVTexture(texture, nullptr, lumaPlane, frame.width, cbPlane, chromaWidth, crPlane, chromaWidth) != 0) {
        std::lock_guard<std::mutex> guard(mutex); ++failures; broken = true;
        std::fprintf(stderr, "[DELOS SDL video] operation=update-texture failed; falling back to Compose\n");
        return false;
    }
    int outputW = 0, outputH = 0;
    SDL_GetRendererOutputSize(renderer, &outputW, &outputH);
    const double scale = std::min(static_cast<double>(outputW) / frame.width, static_cast<double>(outputH) / frame.height);
    SDL_Rect dest{(outputW - static_cast<int>(frame.width * scale)) / 2,
                  (outputH - static_cast<int>(frame.height * scale)) / 2,
                  static_cast<int>(frame.width * scale), static_cast<int>(frame.height * scale)};
    SDL_SetRenderDrawColor(renderer, 0, 0, 0, 255);
    SDL_RenderClear(renderer); SDL_RenderCopy(renderer, texture, nullptr, &dest); SDL_RenderPresent(renderer);
    const auto now = std::chrono::steady_clock::now();
    std::lock_guard<std::mutex> guard(mutex);
    ++rendered;
    const double actualIntervalMs = std::chrono::duration<double, std::milli>(now - lastPresent).count();
    if (rendered > 1) { pacingJitterTotalMs += std::abs(actualIntervalMs - 1000.0 / targetFps); ++pacingSamples; }
    lastPresent = now;
    const auto elapsed = std::chrono::duration<double>(now - metricsAt).count();
    if (frame.decodedAtNanos != 0) {
        const auto presentedAt = static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::nanoseconds>(now.time_since_epoch()).count());
        if (presentedAt >= frame.decodedAtNanos) { latencyTotalNanos += presentedAt - frame.decodedAtNanos; ++latencySamples; }
    }
    if (elapsed >= 5) {
        const uint64_t intervalRendered = rendered - metricsRenderedBase;
        SDL_RendererInfo info{}; SDL_GetRendererInfo(renderer, &info);
        const double latencyMs = latencySamples == 0 ? 0.0 : static_cast<double>(latencyTotalNanos) / latencySamples / 1'000'000.0;
        const double cpuSeconds = processCpuSeconds();
        const double cpuPercent = cpuSecondsAtMetrics >= 0 && cpuSeconds >= cpuSecondsAtMetrics
            ? (cpuSeconds - cpuSecondsAtMetrics) / elapsed * 100.0 : -1.0;
        const double jitterMs = pacingSamples == 0 ? 0.0 : pacingJitterTotalMs / pacingSamples;
        std::fprintf(stderr, "[DELOS SDL video] metrics submitted=%llu rendered=%llu skipped=%llu failures=%llu renderFps=%.2f meanFrameIntervalJitterMs=%.2f meanLocalDecodeToRenderMs=%.2f processCpuPercent=%.1f gpuUtilization=not-portably-available renderer=%s\n",
            static_cast<unsigned long long>(submitted), static_cast<unsigned long long>(rendered),
            static_cast<unsigned long long>(skipped), static_cast<unsigned long long>(failures),
            static_cast<double>(intervalRendered) / elapsed, jitterMs, latencyMs, cpuPercent, info.name ? info.name : "unknown");
        metricsAt = now; metricsRenderedBase = rendered; latencySamples = latencyTotalNanos = 0;
        cpuSecondsAtMetrics = cpuSeconds; pacingJitterTotalMs = 0; pacingSamples = 0;
        if (static_cast<double>(intervalRendered) / elapsed < targetFps * 0.85 || latencyMs > 50.0) ++consecutiveBadWindows;
        else consecutiveBadWindows = 0;
        if (consecutiveBadWindows >= 3) {
            broken = true;
            std::fprintf(stderr, "[DELOS SDL video] three consecutive degraded windows; scheduling one-way Compose fallback at a safe frame boundary\n");
        }
    }
    return !broken;
}

void stop() {
    if (!running) return;
    if (!onOwnerThread("stop")) return;
    std::lock_guard<std::mutex> guard(mutex);
    std::fprintf(stderr, "[DELOS SDL video] final submitted=%llu rendered=%llu skipped=%llu failures=%llu\n",
        static_cast<unsigned long long>(submitted), static_cast<unsigned long long>(rendered),
        static_cast<unsigned long long>(skipped), static_cast<unsigned long long>(failures));
    running = false; broken = false; queue.clear();
    if (texture) SDL_DestroyTexture(texture);
    if (renderer) SDL_DestroyRenderer(renderer);
    if (window) SDL_DestroyWindow(window);
    texture = nullptr; renderer = nullptr; window = nullptr;
    textureWidth = textureHeight = 0;
    SDL_QuitSubSystem(SDL_INIT_VIDEO | SDL_INIT_EVENTS);
}
bool active() { std::lock_guard<std::mutex> guard(mutex); return running; }

std::string benchmark(int width, int height, int frameRate, int frameCount) {
    if (width < 64 || height < 64 || width > 8192 || height > 8192 || frameRate < 1 || frameRate > 240 || frameCount < 30 || frameCount > 600)
        return "benchmark|rejected=invalid-benchmark-parameters";
    std::ostringstream output;
    if (SDL_InitSubSystem(SDL_INIT_VIDEO) != 0) {
        output << "benchmark|rejected=SDL-init:" << SDL_GetError() << '\n';
        return output.str();
    }
    const int driverCount = SDL_GetNumRenderDrivers();
    for (int driverIndex = 0; driverIndex < driverCount; ++driverIndex) {
        SDL_RendererInfo driverInfo{};
        if (SDL_GetRenderDriverInfo(driverIndex, &driverInfo) != 0) continue;
        const std::string name = driverInfo.name ? driverInfo.name : "unknown";
        SDL_Window* benchWindow = SDL_CreateWindow("DELOS graphics benchmark", SDL_WINDOWPOS_UNDEFINED,
            SDL_WINDOWPOS_UNDEFINED, width, height, SDL_WINDOW_HIDDEN | SDL_WINDOW_ALLOW_HIGHDPI);
        if (benchWindow == nullptr) {
            output << "renderer|name=" << name << "|rejected=create-window:" << SDL_GetError() << '\n';
            continue;
        }
        SDL_Renderer* benchRenderer = SDL_CreateRenderer(benchWindow, driverIndex, SDL_RENDERER_PRESENTVSYNC);
        bool vsync = benchRenderer != nullptr;
        std::string initError;
        if (benchRenderer == nullptr) {
            initError = SDL_GetError();
            benchRenderer = SDL_CreateRenderer(benchWindow, driverIndex, 0);
        }
        if (benchRenderer == nullptr) {
            output << "renderer|name=" << name << "|rejected=create-renderer:" << SDL_GetError()
                   << "|vsync_error=" << initError << '\n';
            SDL_DestroyWindow(benchWindow);
            continue;
        }
        SDL_Texture* benchTexture = SDL_CreateTexture(benchRenderer, SDL_PIXELFORMAT_BGRA32,
            SDL_TEXTUREACCESS_STREAMING, width, height);
        if (benchTexture == nullptr) {
            output << "renderer|name=" << name << "|rejected=create-texture:" << SDL_GetError() << '\n';
            SDL_DestroyRenderer(benchRenderer);
            SDL_DestroyWindow(benchWindow);
            continue;
        }
        SDL_RendererInfo activeRendererInfo{};
        SDL_GetRendererInfo(benchRenderer, &activeRendererInfo);
        const bool activeVsync = (activeRendererInfo.flags & SDL_RENDERER_PRESENTVSYNC) != 0;
        const size_t stride = static_cast<size_t>(width) * 4;
        std::vector<uint8_t> pixels(stride * static_cast<size_t>(height));
        const auto startAt = std::chrono::steady_clock::now();
        const auto cpuStart = processCpuSeconds();
        auto nextFrameAt = startAt;
        auto lastPresentAt = startAt;
        double uploadMs = 0.0, presentMs = 0.0, latencyMs = 0.0, jitterMs = 0.0;
        uint64_t jitterCount = 0;
        uint64_t failuresLocal = 0;
        uint64_t missedDeadlines = 0;
        uint64_t framesCompleted = 0;
        for (int frame = 0; frame < frameCount; ++frame) {
            const auto generatedAt = std::chrono::steady_clock::now();
            for (int y = 0; y < height; ++y) {
                auto* row = pixels.data() + static_cast<size_t>(y) * stride;
                for (int x = 0; x < width; ++x) {
                    const size_t at = static_cast<size_t>(x) * 4;
                    row[at] = static_cast<uint8_t>((x + frame * 3) & 0xff);
                    row[at + 1] = static_cast<uint8_t>((y + frame * 5) & 0xff);
                    row[at + 2] = static_cast<uint8_t>((x + y + frame * 7) & 0xff);
                    row[at + 3] = 0xff;
                }
            }
            const auto uploadStart = std::chrono::steady_clock::now();
            if (SDL_UpdateTexture(benchTexture, nullptr, pixels.data(), static_cast<int>(stride)) != 0) {
                ++failuresLocal;
                break;
            }
            const auto uploadEnd = std::chrono::steady_clock::now();
            if (SDL_RenderClear(benchRenderer) != 0 || SDL_RenderCopy(benchRenderer, benchTexture, nullptr, nullptr) != 0) {
                ++failuresLocal;
                break;
            }
            const auto presentStart = std::chrono::steady_clock::now();
            SDL_RenderPresent(benchRenderer);
            const auto presentEnd = std::chrono::steady_clock::now();
            ++framesCompleted;
            uploadMs += std::chrono::duration<double, std::milli>(uploadEnd - uploadStart).count();
            presentMs += std::chrono::duration<double, std::milli>(presentEnd - presentStart).count();
            latencyMs += std::chrono::duration<double, std::milli>(presentEnd - generatedAt).count();
            if (frame > 0) {
                const double interval = std::chrono::duration<double, std::milli>(presentEnd - lastPresentAt).count();
                jitterMs += std::abs(interval - 1000.0 / frameRate);
                ++jitterCount;
            }
            lastPresentAt = presentEnd;
            nextFrameAt += std::chrono::microseconds(1'000'000 / frameRate);
            const auto nowAfterPresent = std::chrono::steady_clock::now();
            if (nowAfterPresent > nextFrameAt + std::chrono::microseconds(1000000 / frameRate / 10)) ++missedDeadlines;
            else if (nextFrameAt > nowAfterPresent) std::this_thread::sleep_until(nextFrameAt);
        }
        const auto endAt = std::chrono::steady_clock::now();
        const double elapsed = std::max(0.001, std::chrono::duration<double>(endAt - startAt).count());
        const double actualFps = static_cast<double>(framesCompleted) / elapsed;
        const double cpuEnd = processCpuSeconds();
        const double cpuPercent = cpuStart >= 0.0 && cpuEnd >= cpuStart ? (cpuEnd - cpuStart) / elapsed * 100.0 : -1.0;
        const double meanJitter = jitterCount ? jitterMs / jitterCount : 0.0;
        const bool stable = failuresLocal == 0 && framesCompleted == static_cast<uint64_t>(frameCount) && actualFps >= frameRate * 0.85 &&
            meanJitter <= 1000.0 / frameRate * 0.15 && missedDeadlines <= static_cast<uint64_t>(frameCount * 0.15);
        const char* rejectReason = failuresLocal != 0 ? "render-error" :
            actualFps < frameRate * 0.85 ? "throughput" : "frame-pacing";
        output << "renderer|name=" << name << "|flags=0x" << std::hex << driverInfo.flags << std::dec << "|formats=";
        for (Uint32 f = 0; f < driverInfo.num_texture_formats; ++f) {
            if (f != 0) output << ',';
            output << SDL_GetPixelFormatName(driverInfo.texture_formats[f]);
        }
        output << "|initialized=true|benchmark_fps=" << actualFps << "|jitter_ms=" << meanJitter
               << "|upload_ms=" << uploadMs / std::max<uint64_t>(1, framesCompleted)
               << "|present_ms=" << presentMs / std::max<uint64_t>(1, framesCompleted)
               << "|latency_ms=" << latencyMs / std::max<uint64_t>(1, framesCompleted)
               << "|cpu_percent=" << cpuPercent << "|vsync_active=" << (activeVsync ? "true" : "false")
               << "|renderer_flags=0x" << std::hex << activeRendererInfo.flags << std::dec
               << "|stable=" << (stable ? "true" : "false")
               << "|missed_deadlines=" << missedDeadlines << "|benchmark_frames=" << framesCompleted
               << (stable ? "" : std::string("|rejected=") + rejectReason)
               << "|benchmark_requested_frames=" << frameCount << "|vsync_requested=" << (vsync ? "true" : "false")
               << "|failures=" << failuresLocal << '\n';
        SDL_DestroyTexture(benchTexture);
        SDL_DestroyRenderer(benchRenderer);
        SDL_DestroyWindow(benchWindow);
    }
    SDL_QuitSubSystem(SDL_INIT_VIDEO);
    return output.str();
}
}
