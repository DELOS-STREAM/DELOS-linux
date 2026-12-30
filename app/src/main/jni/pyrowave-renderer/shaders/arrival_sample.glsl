// The stream's arrival (assets/delos/arrival.frag), with a live FP16 mip pyramid.
layout(set = 0, binding = 0) uniform sampler2D u_image;
layout(push_constant) uniform Arrival {
    vec4 pose; // scaleX, scaleY, skew tangent, source-pixel warp
    vec4 fx;   // blur control, source-pixel chromatic split, source width, source height
} arrival;
// A small level magnified with a cubic B-spline (four samples): bilinear shows its texels as squares.
vec3 smoothLevel(vec2 p, float level) {
    vec2 size = vec2(textureSize(u_image, int(level)));
    vec2 x = p*size-.5, f = fract(x);
    x -= f;
    vec2 g = 1.0-f, w0 = g*g*g/6.0, w1 = 2.0/3.0-.5*f*f*(2.0-f), w3 = f*f*f/6.0, near = w0+w1, far = 1.0-near;
    vec2 a = (x-.5+w1/near)/size, b = (x+1.5+w3/far)/size;
    return near.y*(near.x*textureLod(u_image, a, level).rgb+far.x*textureLod(u_image, vec2(b.x, a.y), level).rgb)
         + far.y*(near.x*textureLod(u_image, vec2(a.x, b.y), level).rgb+far.x*textureLod(u_image, b, level).rgb);
}
vec3 blurredStream(vec2 p) {
    p = clamp(p, .5/arrival.fx.zw, 1.0-.5/arrival.fx.zw);
    // The spline widens the blur by about half a level
    float lod = min(max(0.0, log2(1.0+arrival.fx.x*float(textureSize(u_image, 0).x)/arrival.fx.z)-.5),
                    float(textureQueryLevels(u_image)-1)), level = floor(lod);
    vec3 fine = level < 1.0 ? textureLod(u_image, p, 0.0).rgb : smoothLevel(p, level);
    return lod-level < .01 ? fine : mix(fine, smoothLevel(p, level+1.0), lod-level);
}
vec3 arrivalColor(vec2 uv) {
    vec2 p = uv-.5;
    p.y -= p.x*arrival.pose.z;
    p /= arrival.pose.xy;
    p += vec2(sin(p.y*8.0)*cos(p.x*3.0), sin(p.x*7.0)*cos(p.y*3.0))
         * arrival.pose.w*.45/arrival.fx.zw;
    p += .5;
    if (arrival.fx.y < .05) return blurredStream(p);
    vec2 split = vec2(1.0, .2)*arrival.fx.y/arrival.fx.zw;
    return vec3(blurredStream(p-split).r, blurredStream(p).g, blurredStream(p+split).b);
}
