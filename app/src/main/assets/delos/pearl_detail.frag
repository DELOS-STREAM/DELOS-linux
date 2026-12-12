#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, detail pass, at the stream's size, on the smoothed picture before the upscale: Sharpen only's
// contrast-adaptive sharpen at the net's strength, then the clarity lift of the result's luma against the local mean
// (the luma of mip level 2 of the smoothed picture, read bilinearly), soft-limited by CLARITY_KNEE and added to R, G and
// B alike; both faded in by the noise gate (smoothstep of the five-pixel luma range from GATE_LOW to GATE_HIGH, both
// scaled by the net's gate map and the frame's QP scale); then the net's residual. The gate's shut share starts from the
// debanded pixel when deband is on. The net's strength, clarity and residual are scaled by netStrength (NacreNet.strength:
// below 1 for a small stream on a small output); the Sharpness setting adds after that. Then the still blend: where the
// deblocked picture's 4 px means did not change, a share of the previous Pearl picture. PearlFilter.detail, NacreNet.params
// and PearlSteps (deband, still) are the CPU reference and explain the constants; keep them in step. Per colour
// channel, in the stream's encoding. Writes the gate into alpha and, with a second target, the result's luma (the
// detail carry's inputs).
precision highp float;
precision highp int;
// PEARL_STEP_OPTIONS (Pearl defines PEARL_DEBAND here while deband is on: its code costs registers even when unused)
// The smoothed picture (linear filtering: deband reads between its pixels)
uniform highp sampler2D source;
// The luma of its mip level 2 (pearl_mean.frag, linear filtering)
uniform highp sampler2D mean;
// The net's heads 0-3 and 4 at half size, the picture's top row first (linear filtering)
uniform highp sampler2D parameters;
uniform highp sampler2D clarity;
// The net's residual heads at half size, one per pixel of the 2x2 block (read texel by texel)
uniform highp sampler2D residual;
// The previous Pearl picture (the same orientation) and the change of the deblocked 4 px means (pearl_change.frag,
// linear filtering)
uniform highp sampler2D previous;
uniform highp sampler2D change;
// 1 when the picture's top row is the texture's last row, 0 when it is the first
uniform int topRowLast;
// The Sharpness setting, 0..1
uniform float sharpness;
// The net's strength k (NacreNet.strength), 0.7..1
uniform float netStrength;
// The gate's per-frame scale (PearlSteps.qpScale) and deband's threshold (PearlSteps.debandThreshold; 0: off)
uniform float qpScale;
uniform float debandThreshold;
// The still blend's share of the previous picture (0: off) and its threshold t (PearlSteps.STILL_T x sigma)
uniform float stillBlend;
uniform float stillT;
layout(location = 0) out vec4 color;
layout(location = 1) out vec4 luma;

const float GATE_LOW = 0.00392156862745098;
const float GATE_HIGH = 0.023529411764705882;
// SharpenOnly.MAX_PEAK and SharpenOnly.MIN_MAX: the sharpen is Sharpen only's filter
const float MAX_PEAK = 0.2;
const float MIN_MAX = 0.0001;
const float CLARITY_KNEE = 0.06;
const float DETAIL_MAX = 1.4;
const float GATE_SCALE = 4.0;
const float CLARITY_MAX = 0.8;
const float RESIDUAL_MAX = 0.023529411764705882;
const float SHARPNESS_DETAIL = 0.3;
const float SHARPNESS_CLARITY = 0.15;
const float DEBAND_RADIUS = 8.0;
const float DEBAND_DITHER = 0.00196078431372549;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

ivec2 last;

vec3 at(ivec2 q) { return texelFetch(source, clamp(q, ivec2(0), last), 0).rgb; }

float sigmoid(float z) { return 1.0 / (1.0 + exp(-z)); }

// tanh of a head; the clamp keeps drivers whose tanh overflows on large inputs from returning NaN (tanh(10) is 1 in float)
float squash(float z) { return tanh(clamp(z, -10.0, 10.0)); }

#ifdef PEARL_DEBAND
// PearlSteps.hash: the fixed pattern of a picture position
uint hash(ivec2 p, uint salt) {
    uint h = (uint(p.x) * 0x8DA6B343u) ^ (uint(p.y) * 0xD8163841u) ^ (salt * 0xCB1AB31Fu);
    h ^= h >> 16u;
    h *= 0x7FEB352Du;
    h ^= h >> 15u;
    h *= 0x846CA68Bu;
    return h ^ (h >> 16u);
}

float unit(uint h) { return float(h >> 8u) / 16777216.0; }

// The smoothed picture read bilinearly at picture position p (pixel centres on integers)
vec3 tap(vec2 p) {
    vec2 t = vec2(p.x, topRowLast != 0 ? float(last.y) - p.y : p.y);
    return texture(source, (t + 0.5) / vec2(last + 1)).rgb;
}

// PearlSteps.deband: two rounds of four taps at the pixel's fixed angle and radius, the dither where the last changed it
vec3 deband(ivec2 picture, vec3 e) {
    vec3 v = e;
    bool moved = false;
    for (int k = 0; k < 2; k++) {
        float a = unit(hash(picture, uint(2 * k + 1))) * 6.283185307179586;
        float r = (DEBAND_RADIUS + DEBAND_RADIUS * unit(hash(picture, uint(2 * k + 2)))) / float(1 << k);
        vec2 d = r * vec2(cos(a), sin(a)), p = vec2(picture);
        vec3 t0 = tap(p + d), t1 = tap(p - d), t2 = tap(p + vec2(-d.y, d.x)), t3 = tap(p + vec2(d.y, -d.x));
        vec3 most = max(max(abs(t0 - v), abs(t1 - v)), max(abs(t2 - v), abs(t3 - v)));
        float largest = max(most.r, max(most.g, most.b));
        moved = largest < debandThreshold && largest > 0.0;
        if (largest < debandThreshold) v = (t0 + t1 + t2 + t3) * 0.25;
    }
    if (moved) v += (unit(hash(picture, 5u)) - unit(hash(picture, 6u))) * DEBAND_DITHER;
    return v;
}
#endif

void main() {
    ivec2 size = textureSize(source, 0);
    last = size - 1;
    ivec2 q = ivec2(gl_FragCoord.xy);
    ivec2 picture = ivec2(q.x, topRowLast != 0 ? last.y - q.y : q.y);
    vec2 uv = (vec2(picture) + 0.5) / vec2(size);
    vec4 z = texture(parameters, uv);
    float strength = min(netStrength * (DETAIL_MAX * sigmoid(z.z)) + SHARPNESS_DETAIL * sharpness, DETAIL_MAX);
    float gateScale = pow(GATE_SCALE, squash(z.w)) * qpScale;
    float amount = netStrength * (CLARITY_MAX * sigmoid(texture(clarity, uv).x)) + SHARPNESS_CLARITY * sharpness;
    vec4 r = texelFetch(residual, picture / 2, 0);
    int k = 2 * (picture.y & 1) + (picture.x & 1);
    float rho = netStrength * (RESIDUAL_MAX * squash(k == 0 ? r.x : k == 1 ? r.y : k == 2 ? r.z : r.w));

    vec3 e = at(q), b = at(q + ivec2(0, -1)), d = at(q + ivec2(-1, 0)), f = at(q + ivec2(1, 0)), h = at(q + ivec2(0, 1));
    float le = dot(e, LUMA), lb = dot(b, LUMA), ld = dot(d, LUMA), lf = dot(f, LUMA), lh = dot(h, LUMA);
    float range = max(max(max(le, lb), max(ld, lf)), lh) - min(min(min(le, lb), min(ld, lf)), lh);
    float g = smoothstep(GATE_LOW * gateScale, GATE_HIGH * gateScale, range);
    vec3 mn = min(min(min(d, e), min(f, b)), h), mx = max(max(max(d, e), max(f, b)), h);
    vec3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, vec3(MIN_MAX)), 0.0, 1.0));
    vec3 w = -amp * (MAX_PEAK * sqrt(strength));
    // A branch, not a select: the deband's taps are read only while it is on, where the gate is not fully open
    vec3 base = e;
#ifdef PEARL_DEBAND
    if (debandThreshold > 0.0 && g < 1.0) base = deband(picture, e);
#endif
    vec3 o = mix(base, clamp(((b + d + f + h) * w + e) / (1.0 + 4.0 * w), 0.0, 1.0), g);
    float diff = dot(o, LUMA) - texture(mean, (vec2(q) + 0.5) / vec2(size)).r;
    o = clamp(o + amount * diff / (1.0 + abs(diff) / CLARITY_KNEE) * g + rho, 0.0, 1.0);
    if (stillBlend > 0.0) {
        float changed = texture(change, (vec2(q) + 0.5) / vec2(size)).r;
        float share = stillBlend * (1.0 - smoothstep(stillT, 2.0 * stillT, changed));
        if (share > 0.0) o += share * (texelFetch(previous, q, 0).rgb - o);
    }
    color = vec4(o, g);
    luma = vec4(dot(o, LUMA), 0.0, 0.0, 1.0);
}
