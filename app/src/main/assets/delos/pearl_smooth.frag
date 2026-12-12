#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl, smoothing pass, at the stream's size: the deblocked picture mixed into the stream picture by the net's
// deblock map, then a 3x3 blur (1 2 1 by 1 2 1, the edge repeated) of that mixed in by the net's smoothing map.
// PearlFilter.smooth and PearlNet.params are the CPU reference and explain the constants; keep them in step. Per
// colour channel, in the stream's encoding.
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
const float SMOOTH_MAX = 1.0;
// The deblocking moves only the two pixels next to a border of the 8 px grid (PearlFilter.BLOCK)
const int BLOCK = 8;

ivec2 size;

float sigmoid(float z) { return 1.0 / (1.0 + exp(-z)); }

// The picture position of a texel of the stream copy
ivec2 picture(ivec2 p) { return ivec2(p.x, topRowLast != 0 ? size.y - 1 - p.y : p.y); }

// The net's heads 0-3 at a picture position, read bilinearly at its centre
vec4 heads(ivec2 p) { return texture(parameters, (vec2(p) + 0.5) / vec2(size)); }

bool nextToBorder(int v) { int m = v % BLOCK; return m == 0 || m == BLOCK - 1; }

// The stream picture with the deblocking mixed in, the edge repeated. Away from the grid's borders the deblocked
// picture is the stream picture itself, whatever the mix: the deblock map is read only next to a border.
vec3 mixed(ivec2 p) {
    p = clamp(p, ivec2(0), size - 1);
    vec3 d = texelFetch(deblocked, p, 0).rgb;
    ivec2 at = picture(p);
    if (!nextToBorder(at.x) && !nextToBorder(at.y)) return d;
    vec3 s = texelFetch(source, p, 0).rgb;
    return s + DEBLOCK_MAX * sigmoid(heads(at).x) * (d - s);
}

void main() {
    size = textureSize(deblocked, 0);
    ivec2 q = ivec2(gl_FragCoord.xy);
    vec3 e = mixed(q), blur = vec3(0.0);
    for (int dy = -1; dy <= 1; dy++)
        for (int dx = -1; dx <= 1; dx++)
            blur += (dx == 0 && dy == 0 ? e : mixed(q + ivec2(dx, dy))) * float((2 - abs(dx)) * (2 - abs(dy)));
    float m = SMOOTH_MAX * sigmoid(heads(picture(q)).y);
    color = vec4(e + m * (blur / 16.0 - e), 1.0);
}
