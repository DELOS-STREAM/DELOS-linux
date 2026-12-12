#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, deblocking pass, at the stream's size: smooths the decoder's 8 px block borders where the picture is flat
// on both sides and the step is small (a block edge, not a real edge). Vertical borders first, then horizontal ones on
// that result, as PearlFilter.deblock does; PearlFilter.java is the CPU reference and explains the constants. Keep the
// two in step. Values stay in the stream's encoding (SDR gamma or HDR code values).
// Every pixel runs the same code on the 4x4 window of its borders (a border pixel's p1 p0 q0 q1 in both directions):
// the pixels of a GPU wave always straddle the grid, so branches would make every wave run every path.
precision highp float;
precision highp int;
uniform highp sampler2D source;
// 1 when the picture's top row is the texture's last row (the stream copy of the DELOS output), 0 when it is the first
uniform int topRowLast;
// The three limits' scale (PearlSteps.qpScale: the picture's quantiser against the stream's; 1 while that is off)
uniform float qpScale;
out vec4 color;

const int BLOCK = 8;
const float BLOCK_STEP = 0.06;
const float BLOCK_FLAT = 0.012;
const float BLOCK_SHIFT = 0.03;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

// How far p0 moves towards q0 (and q0 back towards p0) across the border p1 p0 | q0 q1; zero unless it is a block edge
vec3 borderShift(vec3 p1, vec3 p0, vec3 q0, vec3 q1) {
    float lp1 = dot(p1, LUMA), lp0 = dot(p0, LUMA), lq0 = dot(q0, LUMA), lq1 = dot(q1, LUMA);
    float edge = BLOCK_STEP * qpScale, flatness = BLOCK_FLAT * qpScale, most = BLOCK_SHIFT * qpScale;
    bool blockEdge = abs(lp0 - lq0) < edge && abs(lp1 - lp0) < flatness && abs(lq1 - lq0) < flatness;
    return blockEdge ? clamp(((q0 - p0) * 4.0 + (p1 - q1)) * 0.125, -most, most) : vec3(0.0);
}

// The pixel's role at the borders along one axis, by its picture position v in a picture n long: 1 when it is p0 (the
// last pixel before a border, up to the second last pixel's border), -1 when it is q0, 0 elsewhere
float side(int v, int n) {
    int m = v % BLOCK;
    return m == BLOCK - 1 && v + 1 <= n - 2 ? 1.0 : m == 0 && v >= BLOCK && v <= n - 2 ? -1.0 : 0.0;
}

void main() {
    ivec2 size = textureSize(source, 0);
    int x = int(gl_FragCoord.x);
    int y = topRowLast != 0 ? size.y - 1 - int(gl_FragCoord.y) : int(gl_FragCoord.y);
    float sx = side(x, size.x), sy = side(y, size.y);
    // The window's columns (rows) p1 p0 q0 q1 of the pixel's border, the pixel at p0 or q0; at no border the pixel is
    // p0 and the window's other pixels do not count (the edge repeated: they may lie outside the picture)
    int cx = sx < 0.0 ? 2 : 1, cy = sy < 0.0 ? 2 : 1;
    ivec4 xs = clamp(ivec4(x - cx) + ivec4(0, 1, 2, 3), 0, size.x - 1);
    ivec4 ys = clamp(ivec4(y - cy) + ivec4(0, 1, 2, 3), 0, size.y - 1);
    if (topRowLast != 0) ys = size.y - 1 - ys;
    // Each window row once its vertical border is smoothed (0 x the shift where the pixel is at none)
    vec3 across[4];
    for (int j = 0; j < 4; j++) {
        vec3 p1 = texelFetch(source, ivec2(xs.x, ys[j]), 0).rgb, p0 = texelFetch(source, ivec2(xs.y, ys[j]), 0).rgb;
        vec3 q0 = texelFetch(source, ivec2(xs.z, ys[j]), 0).rgb, q1 = texelFetch(source, ivec2(xs.w, ys[j]), 0).rgb;
        across[j] = (cx == 1 ? p0 : q0) + sx * borderShift(p1, p0, q0, q1);
    }
    vec3 c = cy == 1 ? across[1] : across[2];
    color = vec4(c + sy * borderShift(across[0], across[1], across[2], across[3]), 1.0);
}
