#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, detail carry pass, at the stream's size, after the detail pass, while DELOS Tide's motion is there: per
// pixel the previous Pearl picture's finest band at the pixel moved by Tide's motion (one integer vector per field
// cell, where the pixel's content was before), where the previous picture holds more fine detail than this one (the
// 3x3's mean |luma - its 1 2 1 blur|), the coarse bands (the blurs) agree within carryT and the noise gate (the detail
// pass's, in alpha) is open; added to R, G and B, at most CARRY_LIMIT. PearlSteps.carry is the CPU reference and
// explains the constants; keep them in step. Writes the result's luma into a second target, the next picture's history.
precision highp float;
precision highp int;
// The detail pass's picture (alpha: its gate) and its luma
uniform highp sampler2D detailed;
uniform highp sampler2D lumaNow;
// The previous Pearl picture's luma (the same orientation)
uniform highp sampler2D lumaBefore;
// DELOS Tide's field of the newest pair: x, y per cell in its luma pixels (the same orientation)
uniform highp sampler2D motion;
// 0: no motion (the same picture again); else the field's vectors times this are the pixel's motion back to the
// previous picture in stream pixels
uniform int motionOn;
uniform vec2 motionScale;
// CARRY_WEIGHT, and the agreement's threshold t (PearlSteps.CARRY_AGREE x sigma)
uniform float carryWeight;
uniform float carryT;
layout(location = 0) out vec4 color;
layout(location = 1) out vec4 luma;

const float CARRY_LIMIT = 0.03137254901960784;
const float CARRY_ENERGY_LO = 1.1;
const float CARRY_ENERGY_HI = 1.6;
const float CARRY_FLOOR = 0.0001;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

// The 3x3 lumas around q in l (the edge repeated, as the texture's clamp gives it), from four gathers at the pixel's
// corners: the 1 2 1 blur, the fine band (centre - blur), the mean |luma - blur|
vec3 band(highp sampler2D l, ivec2 q) {
    vec2 size = vec2(textureSize(l, 0)), p = vec2(q);
    // A gather at a pixel corner returns the 2x2 around it as x: (i0, j1), y: (i1, j1), z: (i1, j0), w: (i0, j0), i the
    // columns, j the texture rows (i0 < i1, j0 < j1)
    vec4 a = textureGather(l, p / size), b = textureGather(l, (p + vec2(1.0, 0.0)) / size);
    vec4 c = textureGather(l, (p + vec2(0.0, 1.0)) / size), d = textureGather(l, (p + 1.0) / size);
    // Rows -1, 0, +1 and columns -1, 0, +1 around q
    float v[9] = float[9](a.w, a.z, b.z, a.x, a.y, b.y, c.x, c.y, d.y);
    float g = 0.0;
    for (int i = 0; i < 9; i++) g += v[i] * float((2 - abs(i % 3 - 1)) * (2 - abs(i / 3 - 1))) / 16.0;
    float e = 0.0;
    for (int i = 0; i < 9; i++) e += abs(v[i] - g);
    return vec3(g, v[4] - g, e / 9.0);
}

void main() {
    ivec2 q = ivec2(gl_FragCoord.xy);
    vec4 d = texelFetch(detailed, q, 0);
    float centre = texelFetch(lumaNow, q, 0).r;
    color = d;
    luma = vec4(centre, 0.0, 0.0, 1.0);
    // The gate shut: nothing to carry (most of a flat picture)
    if (d.a <= 0.0) return;
    ivec2 v = ivec2(0);
    if (motionOn != 0) {
        ivec2 cells = textureSize(motion, 0);
        ivec2 cell = clamp(ivec2((vec2(q) + 0.5) * vec2(cells) / vec2(textureSize(detailed, 0))), ivec2(0), cells - 1);
        v = ivec2(floor(texelFetch(motion, cell, 0).rg * motionScale + 0.5));
    }
    vec3 now = band(lumaNow, q), before = band(lumaBefore, q + v);
    float agree = 1.0 - smoothstep(carryT, 3.0 * carryT, abs(now.x - before.x));
    float energy = smoothstep(CARRY_ENERGY_LO, CARRY_ENERGY_HI, before.z / (now.z + CARRY_FLOOR));
    float dl = clamp(carryWeight * agree * energy * d.a * (before.y - now.y), -CARRY_LIMIT, CARRY_LIMIT);
    vec3 o = clamp(d.rgb + dl, 0.0, 1.0);
    color = vec4(o, d.a);
    luma = vec4(dot(o, LUMA), 0.0, 0.0, 1.0);
}
