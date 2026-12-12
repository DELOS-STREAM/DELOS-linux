#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl's net, pass 2 of 3, at half the stream's size: the depthwise 3x3 layer (the edge repeated), the 1x1
// layer, ReLU. PearlNet.heads is the CPU reference; keep the two in step. The weights come from PearlNet.WEIGHTS:
// Pearl puts them in place of the marker line.
precision highp float;
precision highp int;
// The first layer's channels 0-3 and 4-7 (RGBA16F, read texel by texel)
uniform highp sampler2D layer0;
uniform highp sampler2D layer1;
layout(location = 0) out vec4 channels0;
layout(location = 1) out vec4 channels1;

// PEARL_NET_WEIGHTS

void main() {
    ivec2 last = textureSize(layer0, 0) - 1;
    ivec2 q = ivec2(gl_FragCoord.xy);
    float d[8] = float[8](0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
    for (int o = 0; o < CHANNELS; o++) d[o] = DW2_BIAS[o];
    for (int ky = 0; ky < 3; ky++)
        for (int kx = 0; kx < 3; kx++) {
            ivec2 p = clamp(q + ivec2(kx - 1, ky - 1), ivec2(0), last);
            vec4 c0 = texelFetch(layer0, p, 0), c1 = texelFetch(layer1, p, 0);
            float v[8] = float[8](c0.x, c0.y, c0.z, c0.w, c1.x, c1.y, c1.z, c1.w);
            for (int o = 0; o < CHANNELS; o++) d[o] += DW2_WEIGHT[o * 9 + ky * 3 + kx] * v[o];
        }
    float b[8] = float[8](0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
    for (int o = 0; o < CHANNELS; o++) {
        float v = PW2_BIAS[o];
        for (int k = 0; k < CHANNELS; k++) v += PW2_WEIGHT[o * CHANNELS + k] * d[k];
        b[o] = max(v, 0.0);
    }
    channels0 = vec4(b[0], b[1], b[2], b[3]);
    channels1 = vec4(b[4], b[5], b[6], b[7]);
}
