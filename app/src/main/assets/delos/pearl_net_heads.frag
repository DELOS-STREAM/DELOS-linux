#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl's net, pass 3 of 3, at half the stream's size: the depthwise 3x3 layer with its taps two pixels apart (the
// edge repeated), ReLU, then the 1x1 heads, raw: the stream-size passes read the first five bilinearly and squeeze them
// into Pearl's parameters (NacreNet.params). NacreNet.heads is the CPU reference; keep the two in step. The weights
// come from the neural model's file (PearlNet.weights): Pearl puts them in place of the marker line.
precision highp float;
precision highp int;
// The second layer's channels 0-3 and 4-7 (RGBA16F, read texel by texel)
uniform highp sampler2D layer0;
uniform highp sampler2D layer1;
// Heads 0-3: deblock, smoothing, detail strength, gate scale
layout(location = 0) out vec4 parameters;
// Head 4: clarity
layout(location = 1) out vec4 clarity;
// Heads 5-8: the residual of the block's four pixels, top left first, row by row (zero without the residual heads)
layout(location = 2) out vec4 residual;

// PEARL_NET_WEIGHTS
// Entry o of a per-output array A of n outputs, each stride long, at k; zero past the last output (o is a constant, so
// this folds away). LANES: outputs o .. o + 3 as one vector, so the GPU works on four channels at a time.
#define AT(A, n, o, stride, k) ((o) < (n) ? A[min((o), (n) - 1) * (stride) + (k)] : 0.0)
#define LANES(A, n, o, stride, k) vec4(AT(A, n, o, stride, k), AT(A, n, (o) + 1, stride, k), AT(A, n, (o) + 2, stride, k), AT(A, n, (o) + 3, stride, k))

void main() {
    ivec2 last = textureSize(layer0, 0) - 1;
    ivec2 q = ivec2(gl_FragCoord.xy);
    // The dilated depthwise 3x3, channels 0-3 and 4-7, then ReLU
    vec4 d0 = LANES(DW3_BIAS, CHANNELS, 0, 1, 0), d1 = LANES(DW3_BIAS, CHANNELS, 4, 1, 0);
    for (int ky = 0; ky < 3; ky++)
        for (int kx = 0; kx < 3; kx++) {
            ivec2 p = clamp(q + 2 * ivec2(kx - 1, ky - 1), ivec2(0), last);
            d0 += LANES(DW3_WEIGHT, CHANNELS, 0, 9, ky * 3 + kx) * texelFetch(layer0, p, 0);
            d1 += LANES(DW3_WEIGHT, CHANNELS, 4, 9, ky * 3 + kx) * texelFetch(layer1, p, 0);
        }
    d0 = max(d0, 0.0);
    d1 = max(d1, 0.0);
    // The heads: input channel k's column of weights times its value; heads 0-3, 4-7 and 8
    vec4 z0 = LANES(HEAD_BIAS, HEADS, 0, 1, 0), z1 = LANES(HEAD_BIAS, HEADS, 4, 1, 0);
    float z8 = AT(HEAD_BIAS, HEADS, 8, 1, 0);
    for (int k = 0; k < CHANNELS; k++) {
        float v = k < 4 ? d0[k] : d1[k - 4];
        z0 += LANES(HEAD_WEIGHT, HEADS, 0, CHANNELS, k) * v;
        z1 += LANES(HEAD_WEIGHT, HEADS, 4, CHANNELS, k) * v;
        z8 += AT(HEAD_WEIGHT, HEADS, 8, CHANNELS, k) * v;
    }
    parameters = z0;
    clarity = vec4(z1.x, 0.0, 0.0, 0.0);
    residual = vec4(z1.yzw, z8);
}
