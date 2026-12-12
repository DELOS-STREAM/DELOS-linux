#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, grain measure pass, at half the stream's size (rounded up; only while the grain is on): per 2x2 block of
// Pearl's stream-size picture its luma mean m, the mean |luma - m| and the luma range, for pearl_grain_detect.frag.
// PearlSteps.grainSmear is the CPU reference; keep them in step.
precision highp float;
precision highp int;
// Pearl's stream-size picture
uniform highp sampler2D picture;
out vec4 measures;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

void main() {
    ivec2 q = ivec2(gl_FragCoord.xy) * 2, last = textureSize(picture, 0) - 1;
    float a = dot(texelFetch(picture, min(q, last), 0).rgb, LUMA);
    float b = dot(texelFetch(picture, min(q + ivec2(1, 0), last), 0).rgb, LUMA);
    float c = dot(texelFetch(picture, min(q + ivec2(0, 1), last), 0).rgb, LUMA);
    float d = dot(texelFetch(picture, min(q + ivec2(1, 1), last), 0).rgb, LUMA);
    float m = (a + b + c + d) * 0.25;
    measures = vec4(m, (abs(a - m) + abs(b - m) + abs(c - m) + abs(d - m)) * 0.25,
            max(max(a, b), max(c, d)) - min(min(a, b), min(c, d)), 1.0);
}
