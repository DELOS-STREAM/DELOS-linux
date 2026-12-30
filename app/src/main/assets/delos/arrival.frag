#version 310 es
// Copyright (c) 2026 DELOS team. GPL-3.0-or-later.
precision highp float;
uniform highp sampler2D source;
uniform vec2 sourceSize;
uniform vec2 presentationSize;
uniform vec4 pose;
uniform vec2 effects;
layout(location=0) in highp vec2 uv;
layout(location=0) out vec4 color;
// A small level magnified with a cubic B-spline (four samples): bilinear shows its texels as squares.
vec3 smoothLevel(vec2 p,float level) {
    vec2 size=vec2(textureSize(source,int(level)));
    vec2 x=p*size-0.5,f=fract(x);
    x-=f;
    vec2 g=1.0-f,w0=g*g*g/6.0,w1=2.0/3.0-0.5*f*f*(2.0-f),w3=f*f*f/6.0,near=w0+w1,far=1.0-near;
    vec2 a=(x-0.5+w1/near)/size,b=(x+1.5+w3/far)/size;
    return near.y*(near.x*textureLod(source,a,level).rgb+far.x*textureLod(source,vec2(b.x,a.y),level).rgb)
        +far.y*(near.x*textureLod(source,vec2(a.x,b.y),level).rgb+far.x*textureLod(source,b,level).rgb);
}
vec3 filtered(vec2 p) {
    // The pose uses top-left source coordinates; EGL/P010 presentation handles the final flip.
    p=clamp(p,0.5/sourceSize,1.0-0.5/sourceSize);
    float pixelScale=max(presentationSize.x/sourceSize.x,presentationSize.y/sourceSize.y);
    p.y=1.0-p.y;
    // The spline widens the blur by about half a level
    float lod=max(0.0,log2(1.0+effects.x*pixelScale)-0.5),level=floor(lod);
    vec3 fine=level<1.0?textureLod(source,p,0.0).rgb:smoothLevel(p,level);
    return lod<0.01?fine:mix(fine,smoothLevel(p,level+1.0),lod-level);
}
void main() {
    vec2 p=vec2(uv.x,1.0-uv.y)-0.5;
    p.y-=p.x*pose.z;
    p/=pose.xy;
    p+=vec2(sin(p.y*8.0)*cos(p.x*3.0),sin(p.x*7.0)*cos(p.y*3.0))*pose.w*0.45/sourceSize;
    p+=0.5;
    vec3 rgb;
    if(effects.y<0.05) rgb=filtered(p);
    else {
        vec2 split=vec2(1.0,0.2)*effects.y/sourceSize;
        rgb=vec3(filtered(p-split).r,filtered(p).g,filtered(p+split).b);
    }
    color=vec4(rgb,1.0);
}
