#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl's net, pass 3 of 3, at half the stream's size: the depthwise 3x3 layer with its taps two pixels apart (the
// edge repeated), ReLU, then the 1x1 heads, raw: the stream-size passes read the first five bilinearly and squeeze them
// into Pearl's parameters (PearlNet.params). PearlNet.heads is the CPU reference; keep the two in step. The weights
// come from PearlNet.WEIGHTS: Pearl puts them in place of the marker line.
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

void main() {
    ivec2 last = textureSize(layer0, 0) - 1;
    ivec2 q = ivec2(gl_FragCoord.xy);
    float d[8] = float[8](0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
    for (int o = 0; o < CHANNELS; o++) d[o] = DW3_BIAS[o];
    for (int ky = 0; ky < 3; ky++)
        for (int kx = 0; kx < 3; kx++) {
            ivec2 p = clamp(q + 2 * ivec2(kx - 1, ky - 1), ivec2(0), last);
            vec4 c0 = texelFetch(layer0, p, 0), c1 = texelFetch(layer1, p, 0);
            float v[8] = float[8](c0.x, c0.y, c0.z, c0.w, c1.x, c1.y, c1.z, c1.w);
            for (int o = 0; o < CHANNELS; o++) d[o] += DW3_WEIGHT[o * 9 + ky * 3 + kx] * v[o];
        }
    float z[9] = float[9](0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
    for (int o = 0; o < HEADS; o++) {
        float v = HEAD_BIAS[o];
        for (int k = 0; k < CHANNELS; k++) v += HEAD_WEIGHT[o * CHANNELS + k] * max(d[k], 0.0);
        z[o] = v;
    }
    parameters = vec4(z[0], z[1], z[2], z[3]);
    clarity = vec4(z[4], 0.0, 0.0, 0.0);
    residual = vec4(z[5], z[6], z[7], z[8]);
}
