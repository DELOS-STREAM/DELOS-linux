// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstdint>

namespace DelosSdlVideo {
// SDL window and renderer methods must be invoked by one UI/platform owner thread.
// submitBgra is thread-safe and copies into a two-frame latest-wins queue.
bool start(int width, int height, int frameRate);
bool submitBgra(const uint8_t* pixels, int width, int height, int rowBytes,
                uint64_t decodedAtNanos, uint64_t frameNumber);
bool renderNewest();
void stop();
bool active();
}
