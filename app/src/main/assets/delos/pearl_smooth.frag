#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, smoothing pass, at the stream's size: next to edges the CDEF-like constrained directional filter of the
// deblock mix pass's picture along its 8x8 block's direction (pearl_cdef_dir.frag), mixed in by smoothstep of the luma
// range of the pixel and its twelve taps; then a 3x3 blur (1 2 1 by 1 2 1, the edge repeated) of the deblock mix pass's picture, mixed
// in by the net's smoothing map. PearlSteps.smooth and PearlFilter.smooth are the CPU reference (PearlNet.params explains
// the map's constant); keep them in step. The blur is four bilinear reads at the pixel's corners, each the mean of the
// 2x2 pixels there (weights of exactly one half). Per colour channel, in the stream's encoding.
precision highp float;
precision highp int;
// The deblock mix pass's picture (linear filtering, clamped to its edge)
uniform highp sampler2D mixed;
// The net's heads 0-3 at half size, the picture's top row first (linear filtering)
uniform highp sampler2D parameters;
// The CDEF codes per 8x8 block, the picture's top row first (pearl_cdef_dir.frag)
uniform highp sampler2D cdef;
// 1 when the picture's top row is the texture's last row, 0 when it is the first
uniform int topRowLast;
// CDEF's primary strength in 8-bit code values (PearlSteps.cdefStrength); 0: off
uniform float cdefStrength;
out vec4 color;

const float SMOOTH_MAX = 1.0;
const int CDEF_BLOCK = 8;
const float CDEF_SECONDARY = 0.25;
const float CDEF_DAMPING = 4.0;
const float CDEF_EDGE_LO = 0.08;
const float CDEF_EDGE_HI = 0.2;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
// The eight directions' taps at distance 1 and 2: dy1, dx1, dy2, dx2 (picture rows down)
const ivec4 CDEF_DIRS[8] = ivec4[8](ivec4(-1, 1, -2, 2), ivec4(0, 1, -1, 2), ivec4(0, 1, 0, 2), ivec4(0, 1, 1, 2),
        ivec4(1, 1, 2, 2), ivec4(1, 0, 2, 1), ivec4(1, 0, 2, 0), ivec4(1, 0, 2, -1));

float sigmoid(float z) { return 1.0 / (1.0 + exp(-z)); }

ivec2 last;

vec3 at(ivec2 q) { return texelFetch(mixed, clamp(q, ivec2(0), last), 0).rgb; }

// AV1's constrain in 8-bit code values: a difference kept while small, faded out above the strength s (> 0)
vec3 constrain(vec3 d, float s) {
    int e;
    frexp(max(s, 1.0), e);
    float shift = max(0.0, CDEF_DAMPING - float(e - 1));
    return sign(d) * min(abs(d), max(vec3(0.0), s - abs(d) / exp2(shift)));
}

// The CDEF of the pixel q along direction k, mixed in by the luma range of the pixel and its taps; flip: -1 when
// picture rows run up the texture
vec3 cdefPixel(ivec2 q, vec3 e, int k, int flip) {
    vec3 x = e * 255.0, sum = vec3(0.0), mn = x, mx = x;
    float lo = dot(e, LUMA), hi = lo;
    int dirs[6] = int[6](k, k, (k + 2) % 8, (k + 2) % 8, (k + 6) % 8, (k + 6) % 8);
    float weights[6] = float[6](4.0, 2.0, 2.0, 1.0, 2.0, 1.0);
    for (int t = 0; t < 6; t++) {
        ivec4 d = CDEF_DIRS[dirs[t]];
        ivec2 o = (t & 1) == 0 ? ivec2(d.y, d.x * flip) : ivec2(d.w, d.z * flip);
        float s = t < 2 ? cdefStrength : cdefStrength * CDEF_SECONDARY;
        vec3 ta = at(q + o), tb = at(q - o);
        float la = dot(ta, LUMA), lb = dot(tb, LUMA);
        lo = min(lo, min(la, lb));
        hi = max(hi, max(la, lb));
        vec3 a = ta * 255.0, b = tb * 255.0;
        sum += weights[t] * (constrain(a - x, s) + constrain(b - x, s));
        mn = min(mn, min(a, b));
        mx = max(mx, max(a, b));
    }
    float amount = smoothstep(CDEF_EDGE_LO, CDEF_EDGE_HI, hi - lo);
    return e + (clamp(x + sum / 16.0, mn, mx) / 255.0 - e) * amount;
}

void main() {
    vec2 size = vec2(textureSize(mixed, 0));
    last = textureSize(mixed, 0) - 1;
    ivec2 q = ivec2(gl_FragCoord.xy);
    vec2 lo = vec2(q) / size, hi = vec2(q + 1) / size;
    vec3 e = texelFetch(mixed, q, 0).rgb;
    vec3 blur = (textureLod(mixed, lo, 0.0).rgb + textureLod(mixed, vec2(hi.x, lo.y), 0.0).rgb
            + textureLod(mixed, vec2(lo.x, hi.y), 0.0).rgb + textureLod(mixed, hi, 0.0).rgb) * 0.25;
    ivec2 picture = ivec2(q.x, topRowLast != 0 ? last.y - q.y : q.y);
    vec3 c = e;
    if (cdefStrength > 0.0) {
        int code = int(texelFetch(cdef, picture / CDEF_BLOCK, 0).r * 255.0 + 0.5);
        if (code > 0) c = cdefPixel(q, e, code - 1, topRowLast != 0 ? -1 : 1);
    }
    float m = SMOOTH_MAX * sigmoid(texture(parameters, (vec2(picture) + 0.5) / size).y);
    color = vec4(c + m * (blur - c), 1.0);
}
