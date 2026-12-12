#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, pass 1 of 3, at the stream's size: smooths the decoder's 8 px block borders where the picture is flat
// on both sides and the step is small (a block edge, not a real edge). Vertical borders first, then horizontal ones on
// that result, as PearlFilter.deblock does; PearlFilter.java is the CPU reference and explains the constants. Keep the
// two in step. Values stay in the stream's encoding (SDR gamma or HDR code values).
precision highp float;
precision highp int;
uniform highp sampler2D source;
// 1 when the picture's top row is the texture's last row (the stream copy of the DELOS output), 0 when it is the first
uniform int topRowLast;
out vec4 color;

const int BLOCK = 8;
const float BLOCK_STEP = 0.06;
const float BLOCK_FLAT = 0.012;
const float BLOCK_SHIFT = 0.03;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

ivec2 size;

// A pixel by picture position (x from the left, y from the top), the nearest edge pixel outside the picture
vec3 at(int x, int y) {
    x = clamp(x, 0, size.x - 1);
    y = clamp(y, 0, size.y - 1);
    return texelFetch(source, ivec2(x, topRowLast != 0 ? size.y - 1 - y : y), 0).rgb;
}

// How far p0 moves towards q0 (and q0 back towards p0) across the border p1 p0 | q0 q1; zero unless it is a block edge
vec3 borderShift(vec3 p1, vec3 p0, vec3 q0, vec3 q1) {
    float lp1 = dot(p1, LUMA), lp0 = dot(p0, LUMA), lq0 = dot(q0, LUMA), lq1 = dot(q1, LUMA);
    bool blockEdge = abs(lp0 - lq0) < BLOCK_STEP && abs(lp1 - lp0) < BLOCK_FLAT && abs(lq1 - lq0) < BLOCK_FLAT;
    return blockEdge ? clamp(((q0 - p0) * 4.0 + (p1 - q1)) * 0.125, -BLOCK_SHIFT, BLOCK_SHIFT) : vec3(0.0);
}

// The pixel once the vertical borders (between columns 8k-1 and 8k, up to the second last column) are smoothed
vec3 acrossColumns(int x, int y) {
    vec3 c = at(x, y);
    int m = x % BLOCK;
    if (m == BLOCK - 1 && x + 1 <= size.x - 2) return c + borderShift(at(x - 1, y), c, at(x + 1, y), at(x + 2, y));
    if (m == 0 && x >= BLOCK && x <= size.x - 2) return c - borderShift(at(x - 2, y), at(x - 1, y), c, at(x + 1, y));
    return c;
}

void main() {
    size = textureSize(source, 0);
    int x = int(gl_FragCoord.x);
    int y = topRowLast != 0 ? size.y - 1 - int(gl_FragCoord.y) : int(gl_FragCoord.y);
    vec3 c = acrossColumns(x, y);
    int m = y % BLOCK;
    if (m == BLOCK - 1 && y + 1 <= size.y - 2)
        c += borderShift(acrossColumns(x, y - 1), c, acrossColumns(x, y + 1), acrossColumns(x, y + 2));
    else if (m == 0 && y >= BLOCK && y <= size.y - 2)
        c -= borderShift(acrossColumns(x, y - 2), acrossColumns(x, y - 1), c, acrossColumns(x, y + 1));
    color = vec4(c, 1.0);
}
