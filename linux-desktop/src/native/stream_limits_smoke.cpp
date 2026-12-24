// SPDX-License-Identifier: GPL-3.0-or-later
#include "stream_limits.h"
#include <cstdio>

int main() {
    struct Case { int width, height, fps, bitrate; bool accepted; const char* name; };
    const Case cases[] = {
        {1920, 1080, 60, 20000, true, "1080p60"},
        {1920, 1080, 480, 20000, true, "Warp 2 at 120 FPS"},
        {1920, 1080, 288, 20000, true, "Warp Drive at 144 FPS"},
        {2560, 1440, 1440, 20000, true, "Warp 2 at 360 FPS"},
        {5120, 1440, 280, 80000, true, "32:9 at 280 Hz"},
        {7680, 2160, 60, 80000, true, "8K ultrawide"},
        {640, 360, 30, 500, true, "360p on a metered network"},
        {8194, 1440, 60, 80000, false, "wider than the decoder takes"},
        {1920, 1080, 0, 20000, false, "no frame rate"},
        {1920, 1080, 60, 0, false, "no bitrate"},
        {0, 1080, 60, 20000, false, "no width"},
    };
    int failed = 0;
    for (const Case& c : cases) {
        if (DelosStreamLimits::accepts(c.width, c.height, c.fps, c.bitrate) != c.accepted) {
            std::fprintf(stderr, "FAIL: %s\n", c.name);
            ++failed;
        }
    }
    if (failed != 0) return 1;
    std::puts("PASS: stream limits take Warp, ultrawide and fast screens and refuse what cannot run");
    return 0;
}
