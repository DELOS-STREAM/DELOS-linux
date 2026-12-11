// SPDX-License-Identifier: GPL-3.0-or-later
#include "video_placement.h"
#include <cmath>
#include <cstdio>

struct Rect { float x0, y0, x1, y1; };
int main() {
    int failed = 0;
    auto check = [&](float actual, float expected, const char* name) {
        if (std::abs(actual - expected) > 0.01f) {
            std::fprintf(stderr, "FAIL: %s got %.3f expected %.3f\n", name, actual, expected);
            ++failed;
        }
    };
    for (bool top : {false, true}) {
        Rect source{0, 0, 1920, 1080}, target{0, 0, 1280, 800};
        DelosVideoPlacement::place(source, target, top ? DelosVideoPlacement::kAlignTop : 0);
        check(target.y0, top ? 0 : 40, "FIT vertical placement");
        check(target.y1, top ? 720 : 760, "FIT bottom");
        check(target.x1, 1280, "FIT width");
        source = {0, 0, 800, 1280}; target = {0, 0, 1920, 1080};
        DelosVideoPlacement::place(source, target, 1 | (top ? DelosVideoPlacement::kAlignTop : 0));
        check(source.y0, top ? 0 : 415, "FILL crop origin");
        check(source.y1 - source.y0, 450, "FILL visible height");
        source = {0, 0, 1920, 1080}; target = {10, 20, 1290, 820};
        DelosVideoPlacement::place(source, target, 2 | (top ? DelosVideoPlacement::kAlignTop : 0));
        check(target.y0, 20, "STRETCH origin unchanged");
        check(target.y1, 820, "STRETCH height unchanged");
        check(source.y1, 1080, "STRETCH source unchanged");
        source = {0, 0, 800, 1280}; target = {0, 0, 1920, 1080};
        DelosVideoPlacement::place(source, target, top ? DelosVideoPlacement::kAlignTop : 0);
        check(target.x0, 622.5f, "FIT horizontal centre unchanged");
    }
    if (failed != 0) return 1;
    std::puts("PASS: FIT/FILL/STRETCH native placement, top alignment and centred controls");
    return 0;
}
