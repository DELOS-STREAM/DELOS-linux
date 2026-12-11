#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, pass 2 of 3, at the stream's size: the detail step on the deblocked picture, before the upscale. Sharpen
// only's contrast-adaptive sharpen at `strength`, then the clarity lift of the result's luma against the local mean
// (mip level CLARITY_LEVEL of the deblocked picture, read bilinearly), soft-limited by CLARITY_KNEE and added to R, G
// and B alike; both faded in by the noise gate (smoothstep from GATE_LOW to GATE_HIGH of the five-pixel luma range).
// PearlFilter.detail is the CPU reference and explains the constants; keep the two in step. Per colour channel, in the
// stream's encoding.
precision highp float;
precision highp int;
// The deblocked picture with its mip levels up to CLARITY_LEVEL (linear filtering between the texels of a level)
uniform highp sampler2D source;
// The sharpen's strength, PearlFilter.detailStrength
uniform float strength;
// The clarity amount, PearlFilter.clarityAmount
uniform float clarity;
out vec4 color;

const float GATE_LOW = 0.00392156862745098;
const float GATE_HIGH = 0.023529411764705882;
// SharpenOnly.MAX_PEAK and SharpenOnly.MIN_MAX: the sharpen is Sharpen only's filter
const float MAX_PEAK = 0.2;
const float MIN_MAX = 0.0001;
const int CLARITY_LEVEL = 2;
const float CLARITY_KNEE = 0.06;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

ivec2 last;

vec3 at(ivec2 q) { return texelFetch(source, clamp(q, ivec2(0), last), 0).rgb; }

void main() {
    ivec2 size = textureSize(source, 0);
    last = size - 1;
    ivec2 q = ivec2(gl_FragCoord.xy);
    vec3 e = at(q), b = at(q + ivec2(0, -1)), d = at(q + ivec2(-1, 0)), f = at(q + ivec2(1, 0)), h = at(q + ivec2(0, 1));
    float le = dot(e, LUMA), lb = dot(b, LUMA), ld = dot(d, LUMA), lf = dot(f, LUMA), lh = dot(h, LUMA);
    float range = max(max(max(le, lb), max(ld, lf)), lh) - min(min(min(le, lb), min(ld, lf)), lh);
    float g = smoothstep(GATE_LOW, GATE_HIGH, range);
    vec3 mn = min(min(min(d, e), min(f, b)), h), mx = max(max(max(d, e), max(f, b)), h);
    vec3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, vec3(MIN_MAX)), 0.0, 1.0));
    vec3 w = -amp * (MAX_PEAK * sqrt(strength));
    vec3 o = mix(e, clamp(((b + d + f + h) * w + e) / (1.0 + 4.0 * w), 0.0, 1.0), g);
    float diff = dot(o, LUMA) - dot(textureLod(source, gl_FragCoord.xy / vec2(size), float(CLARITY_LEVEL)).rgb, LUMA);
    o += clarity * diff / (1.0 + abs(diff) / CLARITY_KNEE) * g;
    color = vec4(clamp(o, 0.0, 1.0), 1.0);
}
