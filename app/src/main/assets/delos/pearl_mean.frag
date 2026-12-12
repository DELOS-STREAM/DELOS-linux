#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, local mean pass: the luma of mip level CLARITY_LEVEL of a stream-size picture, each texel the mean of
// the 2^CLARITY_LEVEL square block below it, as PearlFilter.Mip makes it (an odd last row or column left out), in one
// pass: bilinear reads at the corners shared by the block's 2x2 groups, each their mean (weights of exactly one half).
// The net's features read it of the deblocked picture, the detail pass's clarity of the smoothed one, both bilinearly.
precision highp float;
precision highp int;
// The stream-size picture (linear filtering)
uniform highp sampler2D picture;
layout(location = 0) out vec4 mean;

const int CLARITY_LEVEL = 2;
const int FOOTPRINT = 1 << CLARITY_LEVEL;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

void main() {
    vec2 texel = 1.0 / vec2(textureSize(picture, 0));
    vec2 block = floor(gl_FragCoord.xy) * float(FOOTPRINT);
    vec3 sum = vec3(0.0);
    for (int j = 1; j < FOOTPRINT; j += 2)
        for (int i = 1; i < FOOTPRINT; i += 2) sum += textureLod(picture, (block + vec2(i, j)) * texel, 0.0).rgb;
    mean = vec4(dot(sum, LUMA) / float(FOOTPRINT * FOOTPRINT / 4), 0.0, 0.0, 1.0);
}
