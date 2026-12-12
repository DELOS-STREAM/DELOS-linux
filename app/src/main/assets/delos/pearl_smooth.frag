#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, smoothing pass, at the stream's size: a 3x3 blur (1 2 1 by 1 2 1, the edge repeated) of the deblock mix
// pass's picture, mixed in by the net's smoothing map, the second half of PearlFilter.smooth (PearlNet.params explains
// the map's constant); keep them in step. The blur is four bilinear reads at the pixel's corners, each the mean of the
// 2x2 pixels there (weights of exactly one half). Per colour channel, in the stream's encoding.
precision highp float;
precision highp int;
// The deblock mix pass's picture (linear filtering, clamped to its edge)
uniform highp sampler2D mixed;
// The net's heads 0-3 at half size, the picture's top row first (linear filtering)
uniform highp sampler2D parameters;
// 1 when the picture's top row is the texture's last row, 0 when it is the first
uniform int topRowLast;
out vec4 color;

const float SMOOTH_MAX = 1.0;

float sigmoid(float z) { return 1.0 / (1.0 + exp(-z)); }

void main() {
    vec2 size = vec2(textureSize(mixed, 0));
    ivec2 q = ivec2(gl_FragCoord.xy);
    vec2 lo = vec2(q) / size, hi = vec2(q + 1) / size;
    vec3 e = texelFetch(mixed, q, 0).rgb;
    vec3 blur = (textureLod(mixed, lo, 0.0).rgb + textureLod(mixed, vec2(hi.x, lo.y), 0.0).rgb
            + textureLod(mixed, vec2(lo.x, hi.y), 0.0).rgb + textureLod(mixed, hi, 0.0).rgb) * 0.25;
    vec2 picture = vec2(q.x, topRowLast != 0 ? size.y - 1.0 - float(q.y) : float(q.y));
    float m = SMOOTH_MAX * sigmoid(texture(parameters, (picture + 0.5) / size).y);
    color = vec4(e + m * (blur - e), 1.0);
}
