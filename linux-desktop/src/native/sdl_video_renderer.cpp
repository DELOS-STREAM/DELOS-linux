// SPDX-License-Identifier: GPL-3.0-or-later
#include "sdl_video_renderer.h"

#include <SDL.h>
#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <deque>
#include <mutex>
#include <thread>
#include <vector>
#include <sys/resource.h>

namespace DelosSdlVideo {
namespace {
struct Frame { std::vector<uint8_t> bgra; int width = 0, height = 0; uint64_t decodedAtNanos = 0, number = 0; };
std::mutex mutex;
std::deque<Frame> queue;
SDL_Window* window = nullptr;
SDL_Renderer* renderer = nullptr;
SDL_Texture* texture = nullptr;
std::thread::id ownerThread;
int textureWidth = 0, textureHeight = 0, targetFps = 60;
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

bool start(int width, int height, int frameRate) {
    stop();
    ownerThread = std::this_thread::get_id();
    targetFps = std::clamp(frameRate, 1, 240);
    const char* preference = std::getenv("DELOS_SDL_RENDERER");
    const bool forceSoftware = preference != nullptr && std::strcmp(preference, "software") == 0;
    std::string rendererAttemptErrors;
    if (SDL_InitSubSystem(SDL_INIT_VIDEO | SDL_INIT_EVENTS) == 0) {
        window = SDL_CreateWindow("DELOS — Game Stream", SDL_WINDOWPOS_CENTERED,
            SDL_WINDOWPOS_CENTERED, width, height,
            SDL_WINDOW_FULLSCREEN_DESKTOP | SDL_WINDOW_ALLOW_HIGHDPI | SDL_WINDOW_RESIZABLE);
        if (window != nullptr) {
            if (!forceSoftware) {
                renderer = SDL_CreateRenderer(window, -1, SDL_RENDERER_ACCELERATED | SDL_RENDERER_PRESENTVSYNC);
                if (renderer == nullptr) {
                    rendererAttemptErrors += " accelerated-vsync: "; rendererAttemptErrors += SDL_GetError();
                    renderer = SDL_CreateRenderer(window, -1, SDL_RENDERER_ACCELERATED);
                }
                if (renderer == nullptr) { rendererAttemptErrors += " accelerated: "; rendererAttemptErrors += SDL_GetError(); }
            }
            if (renderer == nullptr) renderer = SDL_CreateRenderer(window, -1, SDL_RENDERER_SOFTWARE);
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
    std::fprintf(stderr, "[DELOS SDL video] started owner=UI driver=%s renderer=%s requested=%dx%d fps=%d rendererPreference=%s fallbackReasons=%s bgraTexture=active; YUV/native-surface interop=not implemented\n",
        SDL_GetCurrentVideoDriver() ? SDL_GetCurrentVideoDriver() : "unknown",
        info.name ? info.name : "unknown", width, height, targetFps, preference ? preference : "auto", rendererAttemptErrors.empty() ? "none" : rendererAttemptErrors.c_str());
    return true;
}

bool submitBgra(const uint8_t* pixels, int width, int height, int rowBytes,
                uint64_t decodedAtNanos, uint64_t frameNumber) {
    if (!pixels || width <= 0 || height <= 0 || rowBytes < width * 4) return false;
    Frame frame;
    frame.width = width; frame.height = height;
    frame.decodedAtNanos = decodedAtNanos; frame.number = frameNumber;
    frame.bgra.resize(static_cast<size_t>(width) * height * 4);
    for (int y = 0; y < height; ++y)
        std::memcpy(frame.bgra.data() + static_cast<size_t>(y) * width * 4,
                    pixels + static_cast<size_t>(y) * rowBytes, static_cast<size_t>(width) * 4);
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
    if (textureWidth != frame.width || textureHeight != frame.height) {
        if (texture != nullptr) SDL_DestroyTexture(texture);
        texture = SDL_CreateTexture(renderer, SDL_PIXELFORMAT_BGRA32, SDL_TEXTUREACCESS_STREAMING, frame.width, frame.height);
        textureWidth = texture ? frame.width : 0; textureHeight = texture ? frame.height : 0;
    }
    if (texture == nullptr || SDL_UpdateTexture(texture, nullptr, frame.bgra.data(), frame.width * 4) != 0) {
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
}
