// SPDX-License-Identifier: GPL-3.0-or-later
#include "sdl_video_renderer.h"
#include <chrono>
#include <cstdio>
#include <string>
#include <thread>
#include <vector>

int main() {
    if (!DelosSdlVideo::start(320, 180, 60)) return 2;
    std::vector<uint8_t> pixels(320 * 180 * 4);
    for (int frame = 0; frame < 24; ++frame) {
        for (int y = 0; y < 180; ++y) for (int x = 0; x < 320; ++x) {
            const size_t i = (static_cast<size_t>(y) * 320 + x) * 4;
            pixels[i] = static_cast<uint8_t>((x + frame * 7) & 255);
            pixels[i + 1] = static_cast<uint8_t>((y + frame * 3) & 255);
            pixels[i + 2] = static_cast<uint8_t>(frame * 9);
            pixels[i + 3] = 255;
        }
        if (!DelosSdlVideo::submitBgra(pixels.data(), 320, 180, 320 * 4, 0, frame)) return 3;
        if (!DelosSdlVideo::renderNewest()) return 4;
        std::this_thread::sleep_for(std::chrono::milliseconds(17));
    }
    DelosSdlVideo::stop();
    const std::string benchmark = DelosSdlVideo::benchmark(320, 180, 60, 60);
    if (benchmark.find("benchmark_fps=") == std::string::npos || benchmark.find("benchmark_frames=60") == std::string::npos) return 5;
    std::fprintf(stdout, "%s", benchmark.c_str());
    return 0;
}
