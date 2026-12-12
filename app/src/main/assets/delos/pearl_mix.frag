#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, deblock mix pass, at the stream's size: the deblocked picture mixed into the stream picture by the net's
// deblock map, the first half of PearlFilter.smooth (PearlNet.params explains the map's constant); keep them in step.
// Away from the grid's borders the deblocked picture is the stream picture itself, so the mix leaves it unchanged. The
// smoothing pass then blurs this picture, which every pixel would otherwise mix nine times. Per colour channel, in the
// stream's encoding.
precision highp float;
precision highp int;
// The stream copy
uniform highp sampler2D source;
// The deblocked picture (same orientation)
uniform highp sampler2D deblocked;
// The net's heads 0-3 at half size, the picture's top row first (linear filtering)
uniform highp sampler2D parameters;
// 1 when the picture's top row is the texture's last row, 0 when it is the first
uniform int topRowLast;
out vec4 color;

const float DEBLOCK_MAX = 2.0;

float sigmoid(float z) { return 1.0 / (1.0 + exp(-z)); }

void main() {
    ivec2 size = textureSize(deblocked, 0);
    ivec2 q = ivec2(gl_FragCoord.xy);
    vec2 picture = vec2(q.x, topRowLast != 0 ? size.y - 1 - q.y : q.y);
    vec3 s = texelFetch(source, q, 0).rgb, d = texelFetch(deblocked, q, 0).rgb;
    color = vec4(s + DEBLOCK_MAX * sigmoid(texture(parameters, (picture + 0.5) / vec2(size)).x) * (d - s), 1.0);
}
