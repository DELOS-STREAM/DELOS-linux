#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, CDEF statistics pass, per 4x4 cell of the deblock mix (two cells per 8x8 block each way, counted from the
// picture's top left; reads beyond the picture repeat its edge pixel): the luma's minimum and maximum over the cell, and
// its pixels' structure tensor sums (gx^2, gy^2, gx gy of each pixel's gradient at its upper left corner), for
// pearl_cdef_dir.frag. Splitting the block's work over its four cells lets the GPU spread it (one pass per block was
// 1.3 ms on the Mac at 1080p). PearlSteps.cdefCodes is the CPU reference; keep them in step. Written with the
// picture's top row first.
precision highp float;
precision highp int;
// The deblock mix pass's picture
uniform highp sampler2D mixed;
// 1 when the picture's top row is the texture's last row, 0 when it is the first
uniform int topRowLast;
layout(location = 0) out vec4 stats;
layout(location = 1) out vec4 crossTerm;

const int CDEF_CELL = 4;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

void main() {
    ivec2 last = textureSize(mixed, 0) - 1;
    ivec2 origin = ivec2(gl_FragCoord.xy) * CDEF_CELL - 1;
    float above[CDEF_CELL + 1];
    float lo = 1e9, hi = -1e9, xx = 0.0, yy = 0.0, xy = 0.0;
    for (int j = 0; j <= CDEF_CELL; j++) {
        int y = clamp(origin.y + j, 0, last.y);
        if (topRowLast != 0) y = last.y - y;
        float left = 0.0, diagonal = 0.0;
        for (int i = 0; i <= CDEF_CELL; i++) {
            float l = dot(texelFetch(mixed, ivec2(clamp(origin.x + i, 0, last.x), y), 0).rgb, LUMA);
            float up = above[i];
            if (i > 0 && j > 0) {
                lo = min(lo, l);
                hi = max(hi, l);
                // The gradient at the pixel's upper left corner, from the 2x2 around it
                float gx = (l + up - left - diagonal) * 0.5, gy = (l + left - up - diagonal) * 0.5;
                xx += gx * gx;
                yy += gy * gy;
                xy += gx * gy;
            }
            diagonal = up;
            above[i] = l;
            left = l;
        }
    }
    stats = vec4(lo, hi, xx, yy);
    crossTerm = vec4(xy, 0.0, 0.0, 1.0);
}
