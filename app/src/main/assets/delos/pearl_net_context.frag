#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl's net, pass 2 of 3, at half the stream's size: the depthwise 3x3 layer (the edge repeated), the 1x1
// layer, ReLU. NacreNet.heads is the CPU reference; keep the two in step. The weights come from the neural model's file (PearlNet.weights):
// Pearl puts them in place of the marker line.
precision highp float;
precision highp int;
// The first layer's channels 0-3 and 4-7 (RGBA16F, read texel by texel)
uniform highp sampler2D layer0;
uniform highp sampler2D layer1;
layout(location = 0) out vec4 channels0;
layout(location = 1) out vec4 channels1;

// PEARL_NET_WEIGHTS
// Entry o of a per-output array A of n outputs, each stride long, at k; zero past the last output (o is a constant, so
// this folds away). LANES: outputs o .. o + 3 as one vector, so the GPU works on four channels at a time.
#define AT(A, n, o, stride, k) ((o) < (n) ? A[min((o), (n) - 1) * (stride) + (k)] : 0.0)
#define LANES(A, n, o, stride, k) vec4(AT(A, n, o, stride, k), AT(A, n, (o) + 1, stride, k), AT(A, n, (o) + 2, stride, k), AT(A, n, (o) + 3, stride, k))

void main() {
    ivec2 last = textureSize(layer0, 0) - 1;
    ivec2 q = ivec2(gl_FragCoord.xy);
    // The depthwise 3x3, channels 0-3 and 4-7
    vec4 d0 = LANES(DW2_BIAS, CHANNELS, 0, 1, 0), d1 = LANES(DW2_BIAS, CHANNELS, 4, 1, 0);
    for (int ky = 0; ky < 3; ky++)
        for (int kx = 0; kx < 3; kx++) {
            ivec2 p = clamp(q + ivec2(kx - 1, ky - 1), ivec2(0), last);
            d0 += LANES(DW2_WEIGHT, CHANNELS, 0, 9, ky * 3 + kx) * texelFetch(layer0, p, 0);
            d1 += LANES(DW2_WEIGHT, CHANNELS, 4, 9, ky * 3 + kx) * texelFetch(layer1, p, 0);
        }
    // The 1x1 layer: input channel k's column of weights times its value
    vec4 b0 = LANES(PW2_BIAS, CHANNELS, 0, 1, 0), b1 = LANES(PW2_BIAS, CHANNELS, 4, 1, 0);
    for (int k = 0; k < CHANNELS; k++) {
        float v = k < 4 ? d0[k] : d1[k - 4];
        b0 += LANES(PW2_WEIGHT, CHANNELS, 0, CHANNELS, k) * v;
        b1 += LANES(PW2_WEIGHT, CHANNELS, 4, CHANNELS, k) * v;
    }
    channels0 = max(b0, 0.0);
    channels1 = max(b1, 0.0);
}
