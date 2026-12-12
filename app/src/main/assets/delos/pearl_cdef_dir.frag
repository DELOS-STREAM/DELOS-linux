#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, CDEF direction pass, at an eighth of the stream's size (rounded up): per 8x8 block of the deblock mix
// (counted from the picture's top left, the last ones partial), from its cells' statistics (pearl_cdef_stats.frag): 0
// where the block with a 4 px apron (the cells around it) spans less than CDEF_EDGE_LO of luma (no pixel there mixes
// the filter in), else 1 + the block's direction, stored as code / 255. The direction runs along the block's structure:
// of the eight, the one whose doubled angle lies closest to the opposite of the structure tensor's (Jxx - Jyy, 2 Jxy)
// (the first on a tie). PearlSteps.cdefCodes and cdefDirection are the CPU reference and explain the constants; keep
// them in step. Written with the picture's top row first.
precision highp float;
precision highp int;
// The cells' luma minimum, maximum, sum of gx^2 and of gy^2; their sum of gx gy (the picture's top row first)
uniform highp sampler2D stats;
uniform highp sampler2D crossTerm;
out vec4 color;

const float CDEF_EDGE_LO = 0.08;
// Each direction's distance-2 tap (dy, dx): the direction's vector is (dx, dy), picture rows down
const ivec2 LINES[8] = ivec2[8](ivec2(-2, 2), ivec2(-1, 2), ivec2(0, 2), ivec2(1, 2), ivec2(2, 2), ivec2(2, 1),
        ivec2(2, 0), ivec2(2, -1));

void main() {
    ivec2 last = textureSize(stats, 0) - 1;
    ivec2 cell = ivec2(gl_FragCoord.xy) * 2;
    float lo = 1e9, hi = -1e9, xx = 0.0, yy = 0.0, xy = 0.0;
    for (int j = -1; j <= 2; j++)
        for (int i = -1; i <= 2; i++) {
            ivec2 c = clamp(cell + ivec2(i, j), ivec2(0), last);
            vec4 s = texelFetch(stats, c, 0);
            lo = min(lo, s.x);
            hi = max(hi, s.y);
            if (i >= 0 && i <= 1 && j >= 0 && j <= 1) {
                xx += s.z;
                yy += s.w;
                xy += texelFetch(crossTerm, c, 0).x;
            }
        }
    int code = 0;
    if (hi - lo >= CDEF_EDGE_LO) {
        float best = -3.4e38;
        for (int k = 0; k < 8; k++) {
            float dy = float(LINES[k].x), dx = float(LINES[k].y), n = dx * dx + dy * dy;
            float score = -((xx - yy) * (dx * dx - dy * dy) / n + 2.0 * xy * (2.0 * dx * dy) / n);
            if (score > best) {
                best = score;
                code = k + 1;
            }
        }
    }
    color = vec4(float(code) / 255.0, 0.0, 0.0, 1.0);
}
