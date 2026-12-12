#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, upscale pass, at the target's size: the edge-adaptive upscale of the detailed stream picture. Twelve
// source pixels around the 2x2 quad of the target position; the gradient of a cheap luma gives the edge's direction and
// how much of an edge it is, the Lanczos-2-like kernel narrows across the edge and lengthens along it, and the result
// is clamped to the quad's range so this pass never rings; then the smear-targeted grain while it is on.
// PearlFilter.upscalePixel and PearlSteps.grain are the CPU reference and explain the constants; keep them in step. Per
// colour channel, in the stream's encoding.
// The colours and the kernel's weights are half precision (mediump; 8 % less GPU time on the Adreno 740): the picture's
// values fit exactly or within a 4096th; on the Odin the output stays 0.08-0.18 code values from PyTorch's on average,
// as in full precision (1-2.5 % of the pixels move by one code value). The edge analysis stays full precision: its
// gradients and floors would underflow in half precision.
precision highp float;
precision highp int;
// PEARL_STEP_OPTIONS (Pearl defines PEARL_GRAIN here while the grain is on)
uniform highp sampler2D source;
// The source size over the target size: target pixel centres map onto source pixel centres
uniform highp vec2 scale;
// The smear-targeted grain (PearlSteps.grain; amplitude 0: off): the 64x64 grain tile, read at the picture's offset,
// and the smear map at half the source's size (pearl_grain_detect.frag, linear filtering)
uniform highp sampler2D grainTile;
uniform highp sampler2D smear;
uniform float grainAmplitude;
uniform ivec2 grainOffset;
out vec4 color;

const float LOBE_FLAT = 0.5;
const float LOBE_EDGE = 0.21;
const float WINDOW = 0.4;
const float DIRECTION_FLOOR = 0.000030517578125;
const float RATIO_FLOOR = 0.000001;
const int GRAIN_TILE = 64;
const float GRAIN_DARK_LO = 0.03;
const float GRAIN_DARK_HI = 0.15;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
const ivec2 TAPS[12] = ivec2[12](ivec2(0, -1), ivec2(1, -1), ivec2(-1, 0), ivec2(0, 0), ivec2(1, 0), ivec2(2, 0),
        ivec2(-1, 1), ivec2(0, 1), ivec2(1, 1), ivec2(2, 1), ivec2(0, 2), ivec2(1, 2));

// Adds one quad pixel's gradient and edge length (a steady ramp counts, a lone spike does not), weighted by w
void analyse(inout vec3 acc, float w, float up, float left, float centre, float right, float down) {
    float gx = right - left, gy = down - up;
    float ex = min(1.0, abs(gx) / max(max(abs(right - centre), abs(centre - left)), RATIO_FLOOR));
    float ey = min(1.0, abs(gy) / max(max(abs(down - centre), abs(centre - up)), RATIO_FLOOR));
    acc += vec3(gx, gy, ex * ex + ey * ey) * w;
}

void main() {
    ivec2 last = textureSize(source, 0) - 1;
    vec2 p = gl_FragCoord.xy * scale - 0.5;
    vec2 base = floor(p);
    vec2 a = p - base;
    ivec2 b = ivec2(base);
    mediump vec3 c[12];
    float l[12];
    for (int i = 0; i < 12; i++) {
        c[i] = texelFetch(source, clamp(b + TAPS[i], ivec2(0), last), 0).rgb;
        l[i] = c[i].r * 0.5 + c[i].g + c[i].b * 0.5;
    }
    // Quad pixels (0,0) (1,0) (0,1) (1,1) are taps 3, 4, 7, 8
    vec3 acc = vec3(0.0);
    analyse(acc, (1.0 - a.x) * (1.0 - a.y), l[0], l[2], l[3], l[4], l[7]);
    analyse(acc, a.x * (1.0 - a.y), l[1], l[3], l[4], l[5], l[8]);
    analyse(acc, (1.0 - a.x) * a.y, l[3], l[6], l[7], l[8], l[10]);
    analyse(acc, a.x * a.y, l[4], l[7], l[8], l[9], l[11]);
    vec2 dir = acc.xy;
    float d2 = dot(dir, dir);
    dir = d2 < DIRECTION_FLOOR ? vec2(1.0, 0.0) : dir * inversesqrt(d2);
    float edge = acc.z * 0.5;
    edge *= edge;
    float stretch = 1.0 / max(abs(dir.x), abs(dir.y));
    vec2 axes = vec2(1.0 + (stretch - 1.0) * edge, 1.0 - 0.5 * edge);
    float lobe = LOBE_FLAT + (LOBE_EDGE - LOBE_FLAT) * edge;
    float reach = 1.0 / lobe;
    // A tap's offset from the position in the kernel's frame (along the edge, across it), scaled by its axes: linear in
    // the tap's whole-pixel offset, so each tap adds multiples of ex and ey to that of the base pixel
    vec2 along = dir * axes.x, across = vec2(-dir.y, dir.x) * axes.y;
    mediump vec2 ex = vec2(along.x, across.x), ey = vec2(along.y, across.y), origin = -(a.x * ex + a.y * ey);
    mediump float lobeHalf = lobe, reachHalf = reach;
    mediump vec3 sum = vec3(0.0);
    mediump float total = 0.0;
    for (int i = 0; i < 12; i++) {
        mediump vec2 v = origin + float(TAPS[i].x) * ex + float(TAPS[i].y) * ey;
        mediump float r2 = min(dot(v, v), reachHalf);
        mediump float window = WINDOW * r2 - 1.0;
        window = 25.0 / 16.0 * window * window - 9.0 / 16.0;
        mediump float shape = lobeHalf * r2 - 1.0;
        mediump float w = window * shape * shape;
        sum += c[i] * w;
        total += w;
    }
    mediump vec3 lo = min(min(c[3], c[4]), min(c[7], c[8]));
    mediump vec3 hi = max(max(c[3], c[4]), max(c[7], c[8]));
    highp vec3 o = clamp(sum / total, lo, hi);
#ifdef PEARL_GRAIN
    if (grainAmplitude > 0.0) {
        float n = texelFetch(grainTile, (ivec2(gl_FragCoord.xy) + grainOffset) & (GRAIN_TILE - 1), 0).r;
        float s = texture(smear, gl_FragCoord.xy * scale / vec2(last + 1)).r;
        o = clamp(o + grainAmplitude * s * smoothstep(GRAIN_DARK_LO, GRAIN_DARK_HI, dot(o, LUMA)) * n, 0.0, 1.0);
    }
#endif
    color = vec4(o, 1.0);
}
