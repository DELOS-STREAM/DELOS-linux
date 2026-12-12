#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
// DELOS Pearl's presentation: the picture Pearl made at the internal size (already sharpened, Sharpness included),
// resampled bilinearly to the display; with supersampling this is the downscale. The input stays RGB/PQ until the
// output conversion.
precision highp float;
uniform highp sampler2D ps0;
layout(location=0) in highp vec4 in_TEXCOORD0;
layout(location=0) out vec4 out_Target0;
void main() {
    vec4 color=vec4(textureLod(ps0,in_TEXCOORD0.xy,0.0).rgb,1.0);
    out_Target0.xyzw = color;
}
