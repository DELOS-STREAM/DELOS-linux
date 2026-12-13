#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl's net, pass 1 of 3, at half the stream's size: the features of the deblocked picture's 2x2 block, then the
// net's first 1x1 layer with ReLU. NacreNet.features and NacreNet.heads are the CPU reference and explain the
// features; keep the two in step. The weights come from the neural model's file (PearlNet.weights): Pearl puts them in place of the marker line.
// Layer 1's bias is a uniform: the net's two inputs that are constant over a frame (the stream's bit rate and the
// upscale's scale) are folded into it on the CPU (NacreNet.l1Bias).
// The net's textures hold the picture's top row first, whatever the stream copy's orientation.
precision highp float;
precision highp int;
// The deblocked picture
uniform highp sampler2D deblocked;
// The luma of its mip level 2 (pearl_mean.frag, linear filtering)
uniform highp sampler2D mean;
// 1 when the picture's top row is the texture's last row (the stream copy of the DELOS output), 0 when it is the first
uniform int topRowLast;
// 1 for HDR video (PQ code values), 0 for SDR
uniform float hdr;
layout(location = 0) out vec4 channels0;
layout(location = 1) out vec4 channels1;

const int FEATURES = 10;
const float FEATURE_SCALE = 16.0;
const int GRID = 4;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
// PEARL_NET_WEIGHTS
// Layer 1's bias with the bit rate and the scale folded in, per channel
uniform float l1Bias[CHANNELS];
// Entry o of a per-output array A of n outputs, each stride long, at k; zero past the last output (o is a constant, so
// this folds away). LANES: outputs o .. o + 3 as one vector, so the GPU works on four channels at a time.
#define AT(A, n, o, stride, k) ((o) < (n) ? A[min((o), (n) - 1) * (stride) + (k)] : 0.0)
#define LANES(A, n, o, stride, k) vec4(AT(A, n, o, stride, k), AT(A, n, (o) + 1, stride, k), AT(A, n, (o) + 2, stride, k), AT(A, n, (o) + 3, stride, k))

ivec2 size;

// The texture row of a picture row
int row(int y) { return topRowLast != 0 ? size.y - 1 - y : y; }

void main() {
    size = textureSize(deblocked, 0);
    ivec2 q = ivec2(gl_FragCoord.xy);
    // The 4x4 window around the block, the edge repeated: picture columns (rows) 2q - 1 .. 2q + 2. On an odd last column
    // (row) the block's second pixel is its first one again, as in NacreNet.features.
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
        detail += abs(e - texture(mean, uv).r) * 0.25;
    }
    for (int k = 0; k < 4; k++) f[k] = (f[k] - mu) * FEATURE_SCALE;
    f[4] = mu;
    f[5] = range * FEATURE_SCALE;
    f[6] = detail * FEATURE_SCALE;
    f[7] = (q.x % GRID) % 3 == 0 ? 1.0 : 0.0;
    f[8] = (q.y % GRID) % 3 == 0 ? 1.0 : 0.0;
    f[9] = hdr;
    vec4 a0 = LANES(l1Bias, CHANNELS, 0, 1, 0), a1 = LANES(l1Bias, CHANNELS, 4, 1, 0);
    for (int k = 0; k < FEATURES; k++) {
        a0 += LANES(L1_WEIGHT, CHANNELS, 0, FEATURES, k) * f[k];
        a1 += LANES(L1_WEIGHT, CHANNELS, 4, FEATURES, k) * f[k];
    }
    channels0 = max(a0, 0.0);
    channels1 = max(a1, 0.0);
}
