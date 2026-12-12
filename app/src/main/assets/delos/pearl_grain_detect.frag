#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, grain detector pass, at half the stream's size (only while the grain is on): smeared texture, where the
// 3x3 of 2x2 blocks (pearl_grain_measure.frag) has mid-sized structure (the mean |m - their mean|) without a matching
// fine band (their mean |luma - m|), away from edges (the 3x3's luma span), times the quantiser term grainQ.
// PearlSteps.grainSmear is the CPU reference and explains the constants; keep them in step.
precision highp float;
precision highp int;
// The 2x2 blocks' mean, mean deviation and range
uniform highp sampler2D measures;
// PearlSteps.grainQ of the stream's mean quantiser
uniform float grainQ;
out vec4 smear;

const float GRAIN_MID_LO = 0.0058823529411764705;
const float GRAIN_MID_HI = 0.0196078431372549;
const float GRAIN_RATIO_LO = 0.35;
const float GRAIN_RATIO_HI = 0.75;
const float GRAIN_EDGE_LO = 0.08;
const float GRAIN_EDGE_HI = 0.2;
const float GRAIN_FLOOR = 0.0001;

void main() {
    ivec2 q = ivec2(gl_FragCoord.xy), last = textureSize(measures, 0) - 1;
    vec3 v[9];
    float sum = 0.0, fine = 0.0, lo = 1e9, hi = -1e9;
    for (int j = 0; j < 3; j++)
        for (int i = 0; i < 3; i++) {
            vec3 m = texelFetch(measures, clamp(q + ivec2(i - 1, j - 1), ivec2(0), last), 0).rgb;
            v[j * 3 + i] = m;
            sum += m.x;
            fine += m.y;
            lo = min(lo, m.x - m.z * 0.5);
            hi = max(hi, m.x + m.z * 0.5);
        }
    float b = sum / 9.0, mid = 0.0;
    for (int i = 0; i < 9; i++) mid += abs(v[i].x - b);
    mid /= 9.0;
    smear = vec4(smoothstep(GRAIN_MID_LO, GRAIN_MID_HI, mid)
            * (1.0 - smoothstep(GRAIN_RATIO_LO, GRAIN_RATIO_HI, fine / 9.0 / (mid + GRAIN_FLOOR)))
            * (1.0 - smoothstep(GRAIN_EDGE_LO, GRAIN_EDGE_HI, hi - lo)) * grainQ, 0.0, 0.0, 1.0);
}
