// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <algorithm>

/** The Linux HDR scale-mode ordinal plus the top-center layout flag (Android DelosStreamActivity.java:473). */
namespace DelosVideoPlacement {
constexpr int kAlignTop = 1 << 8;

/** Same source/target crop as the SDR picture and pointer mapper; Rect has x0/y0/x1/y1. */
template<class Rect> void place(Rect& source, Rect& target, int placement) {
    const bool alignTop = (placement & kAlignTop) != 0;
    const int mode = placement & ~kAlignTop;
    const float sw = source.x1 - source.x0, sh = source.y1 - source.y0;
    const float tw = target.x1 - target.x0, th = target.y1 - target.y0;
    if (mode == 2 || sw <= 0 || sh <= 0 || tw <= 0 || th <= 0) return;
    const float sx = tw / sw, sy = th / sh;
    if (mode == 1) {
        const float scale = std::max(sx, sy);
        const float width = tw / scale, height = th / scale;
        source.x0 += (sw - width) / 2;
        if (!alignTop) source.y0 += (sh - height) / 2;
        source.x1 = source.x0 + width;
        source.y1 = source.y0 + height;
        return;
    }
    const float scale = std::min(sx, sy);
    const float width = sw * scale, height = sh * scale;
    target.x0 += (tw - width) / 2;
    if (!alignTop) target.y0 += (th - height) / 2;
    target.x1 = target.x0 + width;
    target.y1 = target.y0 + height;
}
}
