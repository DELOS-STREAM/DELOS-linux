#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, change pass, at the 4 px means' size: per texel the largest |now - before| of the deblocked picture's
// luma means (pearl_mean.frag of this picture and of the previous one) over its 3x3, the edge repeated: where the
// picture stayed still, for the detail pass's still blend. PearlSteps.change is the CPU reference; keep them in step.
precision highp float;
precision highp int;
// The deblocked picture's 4 px luma means now and before
uniform highp sampler2D now;
uniform highp sampler2D before;
out vec4 change;

void main() {
    ivec2 q = ivec2(gl_FragCoord.xy), last = textureSize(now, 0) - 1;
    float most = 0.0;
    for (int j = -1; j <= 1; j++)
        for (int i = -1; i <= 1; i++) {
            ivec2 k = clamp(q + ivec2(i, j), ivec2(0), last);
            most = max(most, abs(texelFetch(now, k, 0).r - texelFetch(before, k, 0).r));
        }
    change = vec4(most, 0.0, 0.0, 1.0);
}
