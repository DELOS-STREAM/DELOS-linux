// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstdint>
#include <string>

namespace DelosSdlVideo {
// SDL window and renderer methods must be invoked by one UI/platform owner thread.
// submitYuv420 is thread-safe and copies into a two-frame latest-wins queue.
bool start(int width, int height, int frameRate, const std::string& preferredRenderer = {});
/** A planar 4:2:0 frame; [colorSpace] is Moonlight's COLORSPACE_* and [fullRange] the sample range (SDL's YUV conversion follows both). */
bool submitYuv420(const uint8_t* luma, int lumaRowBytes, const uint8_t* cb, const uint8_t* cr, int chromaRowBytes, int width, int height,
                  int colorSpace, bool fullRange, uint64_t decodedAtNanos, uint64_t frameNumber);
bool renderNewest();
void stop();
bool active();
std::string benchmark(int width, int height, int frameRate, int frameCount = 180);
}
