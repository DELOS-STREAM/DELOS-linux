// SPDX-License-Identifier: GPL-3.0-or-later
#include "sdl_video_renderer.h"
#include <chrono>
#include <cstdio>
#include <string>
#include <thread>
#include <vector>

int main() {
    if (!DelosSdlVideo::start(320, 180, 60)) return 2;
    std::vector<uint8_t> luma(320 * 180);
    std::vector<uint8_t> cb(160 * 90);
    std::vector<uint8_t> cr(160 * 90);
    for (int frame = 0; frame < 24; ++frame) {
        for (int y = 0; y < 180; ++y) for (int x = 0; x < 320; ++x)
            luma[static_cast<size_t>(y) * 320 + x] = static_cast<uint8_t>(16 + ((x + y + frame * 7) % 220));
        for (int y = 0; y < 90; ++y) for (int x = 0; x < 160; ++x) {
            cb[static_cast<size_t>(y) * 160 + x] = static_cast<uint8_t>(16 + ((x + frame * 3) % 224));
            cr[static_cast<size_t>(y) * 160 + x] = static_cast<uint8_t>(16 + ((y + frame * 9) % 224));
        }
        if (!DelosSdlVideo::submitYuv420(luma.data(), 320, cb.data(), cr.data(), 160, 320, 180, 1, false, 0, frame)) return 3;
        if (!DelosSdlVideo::renderNewest()) return 4;
        std::this_thread::sleep_for(std::chrono::milliseconds(17));
    }
    DelosSdlVideo::stop();
    const std::string benchmark = DelosSdlVideo::benchmark(320, 180, 60, 60);
    if (benchmark.find("benchmark_fps=") == std::string::npos || benchmark.find("benchmark_frames=60") == std::string::npos) return 5;
    std::fprintf(stdout, "%s", benchmark.c_str());
    return 0;
}
