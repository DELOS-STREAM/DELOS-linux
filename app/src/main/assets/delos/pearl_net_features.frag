#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl's net, pass 1 of 3, at half the stream's size: the features of the deblocked picture's 2x2 block, then the
// net's first 1x1 layer with ReLU. PearlNet.features and PearlNet.heads are the CPU reference and explain the
// features; keep the two in step. The weights come from PearlNet.WEIGHTS: Pearl puts them in place of the marker line.
// The net's textures hold the picture's top row first, whatever the stream copy's orientation.
precision highp float;
precision highp int;
// The deblocked picture with its mip levels up to CLARITY_LEVEL (linear filtering between the texels of a level)
uniform highp sampler2D deblocked;
// 1 when the picture's top row is the texture's last row (the stream copy of the DELOS output), 0 when it is the first
uniform int topRowLast;
// 1 for HDR video (PQ code values), 0 for SDR
uniform float hdr;
layout(location = 0) out vec4 channels0;
layout(location = 1) out vec4 channels1;

const int FEATURES = 10;
const float FEATURE_SCALE = 16.0;
const int GRID = 4;
const int CLARITY_LEVEL = 2;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
// PEARL_NET_WEIGHTS

ivec2 size;

// The texture row of a picture row
int row(int y) { return topRowLast != 0 ? size.y - 1 - y : y; }

void main() {
    size = textureSize(deblocked, 0);
    ivec2 q = ivec2(gl_FragCoord.xy);
    // The 4x4 window around the block, the edge repeated: picture columns (rows) 2q - 1 .. 2q + 2. On an odd last column
    // (row) the block's second pixel is its first one again, as in PearlNet.features.
    float l[16];
    for (int j = 0; j < 4; j++) {
        int y = row(clamp(2 * q.y - 1 + j, 0, size.y - 1));
        for (int i = 0; i < 4; i++) {
            int x = clamp(2 * q.x - 1 + i, 0, size.x - 1);
            l[j * 4 + i] = dot(texelFetch(deblocked, ivec2(x, y), 0).rgb, LUMA);
        }
    }
    int last1 = 1 + min(1, size.x - 1 - 2 * q.x), lastRow1 = 1 + min(1, size.y - 1 - 2 * q.y);
    float f[FEATURES];
    float mu = 0.0, range = 0.0, detail = 0.0;
    for (int k = 0; k < 4; k++) {
        int wx = (k & 1) == 0 ? 1 : last1, wy = (k >> 1) == 0 ? 1 : lastRow1;
        float e = l[wy * 4 + wx], b = l[(wy - 1) * 4 + wx], d = l[wy * 4 + wx - 1], r = l[wy * 4 + wx + 1], h = l[(wy + 1) * 4 + wx];
        f[k] = e;
        mu += e * 0.25;
        range = max(range, max(max(max(e, b), max(d, r)), h) - min(min(min(e, b), min(d, r)), h));
        ivec2 p = min(2 * q + ivec2(k & 1, k >> 1), size - 1);
        vec2 uv = (vec2(p.x, row(p.y)) + 0.5) / vec2(size);
        detail += abs(e - dot(textureLod(deblocked, uv, float(CLARITY_LEVEL)).rgb, LUMA)) * 0.25;
    }
    for (int k = 0; k < 4; k++) f[k] = (f[k] - mu) * FEATURE_SCALE;
    f[4] = mu;
    f[5] = range * FEATURE_SCALE;
    f[6] = detail * FEATURE_SCALE;
    f[7] = (q.x % GRID) % 3 == 0 ? 1.0 : 0.0;
    f[8] = (q.y % GRID) % 3 == 0 ? 1.0 : 0.0;
    f[9] = hdr;
    float a[8] = float[8](0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
    for (int o = 0; o < CHANNELS; o++) {
        float v = L1_BIAS[o];
        for (int k = 0; k < FEATURES; k++) v += L1_WEIGHT[o * FEATURES + k] * f[k];
        a[o] = max(v, 0.0);
    }
    channels0 = vec4(a[0], a[1], a[2], a[3]);
    channels1 = vec4(a[4], a[5], a[6], a[7]);
}
