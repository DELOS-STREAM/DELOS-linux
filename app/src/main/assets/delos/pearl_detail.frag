#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, detail pass, at the stream's size, on the smoothed picture before the upscale: Sharpen only's
// contrast-adaptive sharpen at the net's strength, then the clarity lift of the result's luma against the local mean
// (the luma of mip level 2 of the smoothed picture, read bilinearly), soft-limited by CLARITY_KNEE and added to R, G and
// B alike; both faded in by the noise gate (smoothstep of the five-pixel luma range from GATE_LOW to GATE_HIGH, both
// scaled by the net's gate map); then the net's residual. The net's strength, clarity and residual are scaled by
// netStrength (PearlNet.strength: below 1 for a small stream on a small output); the Sharpness setting adds after that.
// PearlFilter.detail and PearlNet.params are the CPU reference and explain the constants; keep them in step. Per colour
// channel, in the stream's encoding.
precision highp float;
precision highp int;
// The smoothed picture
uniform highp sampler2D source;
// The luma of its mip level 2 (pearl_mean.frag, linear filtering)
uniform highp sampler2D mean;
// The net's heads 0-3 and 4 at half size, the picture's top row first (linear filtering)
uniform highp sampler2D parameters;
uniform highp sampler2D clarity;
// The net's residual heads at half size, one per pixel of the 2x2 block (read texel by texel)
uniform highp sampler2D residual;
// 1 when the picture's top row is the texture's last row, 0 when it is the first
uniform int topRowLast;
// The Sharpness setting, 0..1
uniform float sharpness;
// The net's strength k (PearlNet.strength), 0.7..1
uniform float netStrength;
out vec4 color;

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
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

ivec2 last;

vec3 at(ivec2 q) { return texelFetch(source, clamp(q, ivec2(0), last), 0).rgb; }

float sigmoid(float z) { return 1.0 / (1.0 + exp(-z)); }

// tanh of a head; the clamp keeps drivers whose tanh overflows on large inputs from returning NaN (tanh(10) is 1 in float)
float squash(float z) { return tanh(clamp(z, -10.0, 10.0)); }

void main() {
    ivec2 size = textureSize(source, 0);
    last = size - 1;
    ivec2 q = ivec2(gl_FragCoord.xy);
    ivec2 picture = ivec2(q.x, topRowLast != 0 ? last.y - q.y : q.y);
    vec2 uv = (vec2(picture) + 0.5) / vec2(size);
    vec4 z = texture(parameters, uv);
    float strength = min(netStrength * (DETAIL_MAX * sigmoid(z.z)) + SHARPNESS_DETAIL * sharpness, DETAIL_MAX);
    float gateScale = pow(GATE_SCALE, squash(z.w));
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
    vec3 o = mix(e, clamp(((b + d + f + h) * w + e) / (1.0 + 4.0 * w), 0.0, 1.0), g);
    float diff = dot(o, LUMA) - texture(mean, (vec2(q) + 0.5) / vec2(size)).r;
    o += amount * diff / (1.0 + abs(diff) / CLARITY_KNEE) * g + rho;
    color = vec4(clamp(o, 0.0, 1.0), 1.0);
}
