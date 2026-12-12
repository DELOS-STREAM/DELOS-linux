package com.limelight.binding.video;

/**
 * DELOS Tide's GLSL (docs/FRAME_GENERATION.md): the passes of {@link Tide}, of its fast-camera search {@link TideCamera} and of
 * its own motion {@link TideMotion},
 * kept apart from their GL calls so that every platform that runs Tide with OpenGL draws the same shaders (DELOS for Linux
 * compiles this file as it is).
 */
final class TideShaders {
    private TideShaders() {}

    /** The difference grid: cells of 4 × 4 samples each. */
    private static final int CELLS_X = TideDecisions.CELLS_X, CELLS_Y = TideDecisions.CELLS_Y;
    /** The vector statistics' byte scales (luma px at 255) and the change that counts as "the median changed it" (luma px). */
    static final int STATS_LENGTH = 64, STATS_CHANGE = 16;

    // ---- Tide ----
    static final String FULLSCREEN = "#version 310 es\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); }";
    // Per cell: R the largest difference (×8, the repeat test), G the mean difference (×4, the prediction error)
    static final String DIFF = "#version 310 es\n" +
            "precision highp float; uniform sampler2D a; uniform sampler2D b; out vec4 color;\n" +
            "void main(){ vec2 cells=vec2(" + CELLS_X + ".0," + CELLS_Y + ".0); vec2 cell=floor(gl_FragCoord.xy); float d=0.0; float s=0.0;\n" +
            " for(int j=0;j<4;j++) for(int i=0;i<4;i++){ vec2 uv=(cell+(vec2(i,j)+0.5)/4.0)/cells;\n" +
            "  vec3 e=abs(texture(a,uv).rgb-texture(b,uv).rgb); float m=max(e.r,max(e.g,e.b)); d=max(d,m); s+=m; }\n" +
            " color=vec4(min(d*8.0,1.0),min(s/16.0*4.0,1.0),0.0,1.0); }";
    static final String LUMA = "#version 310 es\n" +
            "precision highp float; uniform sampler2D src; uniform vec2 outSize; out vec4 color;\n" +
            "void main(){ vec3 c=texture(src,gl_FragCoord.xy/outSize).rgb; color=vec4(dot(c,vec3(0.299,0.587,0.114)),0.0,0.0,1.0); }";
    /**
     * The newest picture, sampled back along the motion: a pixel that moved by v over the pair moves by v·t over the step. The vector
     * is read where the content comes from, not at the output pixel: x + v(x)·t = p, solved by two fixed-point steps from p − v(p)·t
     * (#171 stage 1a), so the leading edge of a moving object advances with it. With [stillOn], pixels the still mask ([STILL])
     * marks are shown unmoved (stage 1c): standing still explained the pair better than the field's vector there.
     */
    static final String WARP = "#version 310 es\n" +
            "precision highp float; uniform sampler2D src; uniform sampler2D motion; uniform sampler2D still; uniform vec2 outSize;\n" +
            "uniform vec2 scale; uniform float t; uniform int stillOn; out vec4 color;\n" +
            "void main(){ vec2 uv=gl_FragCoord.xy/outSize; vec2 x=uv-texture(motion,uv).rg*scale*t;\n" +
            " x=uv-texture(motion,x).rg*scale*t; x=uv-texture(motion,x).rg*scale*t; vec4 c=texture(src,x);\n" +
            " if(stillOn==1) c=mix(c,texture(src,uv),texture(still,uv).r); color=c; }";
    /**
     * Interpolation (#171): the pair's field read where the newer picture's content comes from at [tau] (the warp's two fixed-point
     * steps), the newer picture moved back by (1 − tau) of it and the older one forward by tau, blended tau : 1 − tau. Where the two
     * samples clearly disagree (a double image: one of them is hidden in its picture), the one nearer its own picture unmoved
     * instead of the blend; where the still mask says the content stands still, the two pictures unmoved, blended the same way. Tide bench (Returnal, 30 → 60):
     * gain over holding 0.48 against the extrapolation's 0.33 on the same field, PSNR +1.9 dB.
     */
    static final String INTERP = "#version 310 es\n" +
            "precision highp float; uniform sampler2D older; uniform sampler2D newer; uniform sampler2D motion; uniform sampler2D still;\n" +
            "uniform sampler2D dense; uniform vec2 outSize; uniform vec2 scale; uniform float tau; uniform int stillOn; uniform int denseOn;\n" +
            "out vec4 color;\n" +
            "void main(){ vec2 uv=gl_FragCoord.xy/outSize; float b=1.0-tau; vec2 d; vec2 x;\n" +
            " if(denseOn==1){ d=texture(dense,uv).rg*scale; x=uv+d*b; } else {\n" +
            "  x=uv+texture(motion,uv).rg*scale*b; x=uv+texture(motion,x).rg*scale*b; d=texture(motion,x).rg*scale; x=uv+d*b; }\n" +
            " vec4 s0=texture(older,uv-d*tau); vec4 s1=texture(newer,x); vec4 c=mix(s0,s1,tau); vec4 o=texture(older,uv); vec4 n=texture(newer,uv);\n" +
            " const vec3 Y=vec3(0.299,0.587,0.114); float y0=dot(s0.rgb,Y); float y1=dot(s1.rgb,Y);\n" +
            " float k=clamp(0.5+(abs(y1-dot(n.rgb,Y))-abs(y0-dot(o.rgb,Y)))*255.0/16.0,0.0,1.0);\n" +
            " c=mix(c,mix(s1,s0,k),clamp((abs(y0-y1)-16.0/255.0)*255.0/32.0,0.0,1.0));\n" +
            " if(stillOn==1) c=mix(c,mix(o,n,tau),texture(still,uv).r); color=c; }";
    /**
     * Interpolation's dense field (#171): per luma texel, of its block's vector and its eight neighbours' (its own first on a tie),
     * the one whose two samples agree best at [tau], |older(q − τv) − newer(q + (1 − τ)v)| summed over the 3 × 3 texels q around
     * it, so vector edges follow the picture's edges inside a block. Centred at the output pixel, read there by INTERP without
     * fixed-point steps. Tide bench (Odin fields, Returnal 30 → 60, at the skipped frame's true time): gain over holding 0.607 →
     * 0.629, and the rim around a character the camera orbits a little cleaner.
     */
    static final String DENSE = "#version 310 es\n" +
            "precision highp float; uniform sampler2D motion; uniform sampler2D older; uniform sampler2D newer; uniform vec2 lumaSize;\n" +
            "uniform vec2 blockPx; uniform vec2 scale; uniform float tau; out vec4 color;\n" +
            "float cost(vec2 uv, vec2 d){ float e=0.0; for(int y=-1;y<=1;y++) for(int x=-1;x<=1;x++){ vec2 q=uv+vec2(x,y)/lumaSize;\n" +
            "  e+=abs(texture(older,q-d*tau).r-texture(newer,q+d*(1.0-tau)).r); } return e; }\n" +
            "void main(){ vec2 uv=gl_FragCoord.xy/lumaSize; ivec2 b=ivec2(floor(gl_FragCoord.xy/blockPx)); ivec2 last=textureSize(motion,0)-ivec2(1);\n" +
            " vec2 best=texelFetch(motion,clamp(b,ivec2(0),last),0).rg; float least=cost(uv,best*scale);\n" +
            " for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++){ if(i==0 && j==0) continue;\n" +
            "  vec2 v=texelFetch(motion,clamp(b+ivec2(i,j),ivec2(0),last),0).rg; float e=cost(uv,v*scale); if(e<least){ least=e; best=v; } }\n" +
            " color=vec4(best,0.0,1.0); }";
    /**
     * Stage 1c, the zero candidate: per luma texel, whether holding still explains the pair better than the field's vector. Over the
     * 3 × 3 neighbourhood, the summed |newer − older| against |newer − older moved back by the vector|; still wins by 2/255 per
     * sample (a soft step from 0 to 2/255 per sample, which the Tide bench preferred to a hard margin of 2). The driver's vectors
     * never offer "no motion", so a character the camera follows, a HUD element or a still object next to
     * moving scenery took its neighbours' motion and was dragged. Measured on the Tide bench (Returnal, GTA 6 captures): still
     * pixels damaged by the warp 12 % -> 8.5 %, the gain over holding unchanged.
     */
    static final String STILL = "#version 310 es\n" +
            "precision highp float; uniform sampler2D newer; uniform sampler2D older; uniform sampler2D motion; uniform vec2 lumaSize;\n" +
            "uniform vec2 scale; out vec4 color;\n" +
            "void main(){ vec2 uv=gl_FragCoord.xy/lumaSize; float e0=0.0; float ev=0.0;\n" +
            " for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++){ vec2 q=uv+vec2(i,j)/lumaSize; float b=texture(newer,q).r;\n" +
            "  e0+=abs(b-texture(older,q).r); ev+=abs(b-texture(older,q-texture(motion,q).rg*scale).r); }\n" +
            " color=vec4(clamp((ev-e0)/(9.0*2.0/255.0),0.0,1.0),0.0,0.0,1.0); }";
    /**
     * After the median, each block keeps the vector among its own and its eight neighbours' that explains the block best on the pair
     * (16 samples of newer against older moved back by the vector, as [CHOOSE] tests): the median picks by agreement only and can
     * hand a block its neighbours' motion at an edge or under a HUD element. Tide bench: edge gain +0.001..0.004, still pixels
     * damaged −0.4..−0.5 points (with the soft still step), 169 reads per block.
     */
    static final String BEST = "#version 310 es\n" +
            "precision highp float; uniform sampler2D motion; uniform sampler2D older; uniform sampler2D newer; uniform vec2 block;\n" +
            "uniform vec2 scale; out vec4 color;\n" +
            "float miss(vec2 origin, vec2 v){ float e=0.0; for(int j=0;j<4;j++) for(int i=0;i<4;i++){\n" +
            "  vec2 uv=origin+(vec2(i,j)*0.25+0.125)*block; e+=abs(texture(newer,uv).r-texture(older,uv-v*scale).r); } return e; }\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy); ivec2 last=textureSize(motion,0)-ivec2(1); vec2 origin=vec2(p)*block;\n" +
            " vec2 best=texelFetch(motion,p,0).rg; float least=miss(origin,best);\n" +
            " for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++){ if(i==0 && j==0) continue;\n" +
            "  vec2 v=texelFetch(motion,clamp(p+ivec2(i,j),ivec2(0),last),0).rg; float e=miss(origin,v); if(e<least){ least=e; best=v; } }\n" +
            " color=vec4(best,0.0,1.0); }";
    // The still mask's soft edge: a 3 × 3 box, read bilinearly by the warp
    static final String STILL_SOFT = "#version 310 es\n" +
            "precision highp float; uniform sampler2D raw; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy); ivec2 last=textureSize(raw,0)-ivec2(1); float s=0.0;\n" +
            " for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++) s+=texelFetch(raw,clamp(p+ivec2(i,j),ivec2(0),last),0).r;\n" +
            " color=vec4(s/9.0,0.0,0.0,1.0); }";
    // The older picture's luma moved by the pre-shift ([SHIFT]'s one texel, luma px), so the estimation finds what is left
    static final String LUMA_SHIFT = "#version 310 es\n" +
            "precision highp float; uniform sampler2D src; uniform sampler2D shift; uniform vec2 outSize; uniform vec2 scale; out vec4 color;\n" +
            "void main(){ vec2 g=texelFetch(shift,ivec2(0),0).rg; vec3 c=texture(src,gl_FragCoord.xy/outSize-g*scale).rgb;\n" +
            " color=vec4(dot(c,vec3(0.299,0.587,0.114)),0.0,0.0,1.0); }";
    // The pre-shift: the mean vector of the previous pair's field (the camera's motion), held inside [limit] so that "no motion"
    // stays within the driver's search window around it
    static final String SHIFT = "#version 310 es\n" +
            "precision highp float; uniform sampler2D field; uniform vec2 limit; out vec4 color;\n" +
            "void main(){ ivec2 size=textureSize(field,0); vec2 s=vec2(0.0); float n=0.0;\n" +
            " for(int y=0;y<size.y;y++) for(int x=0;x<size.x;x++){ vec2 v=texelFetch(field,ivec2(x,y),0).rg;\n" +
            "  if(abs(v.x)<1000.0 && abs(v.y)<1000.0){ s+=v; n+=1.0; } }\n" +
            " color=vec4(clamp(s/max(n,1.0),-limit,limit),0.0,1.0); }";
    // Per block, the better of the two estimates: the plain one (a) and the pre-shifted one with its shift added back (b). Each
    // is tested on this block of the newer luma against the older luma where the vector says it came from (16 samples, each the
    // mean of 2 × 2 texels); b is taken only when its difference is smaller. Both are vectors the driver measured: nothing is
    // blended and "no motion" is not offered. B is 1 where the plain estimate stayed (for the log)
    static final String CHOOSE = "#version 310 es\n" +
            "precision highp float; uniform sampler2D plain; uniform sampler2D shifted; uniform sampler2D shift; uniform sampler2D older;\n" +
            "uniform sampler2D newer; uniform vec2 block; uniform vec2 scale; out vec4 color;\n" +
            "float miss(vec2 origin, vec2 v){ float e=0.0; for(int j=0;j<4;j++) for(int i=0;i<4;i++){\n" +
            "  vec2 uv=origin+(vec2(i,j)*0.25+0.125)*block; e+=abs(texture(newer,uv).r-texture(older,uv-v*scale).r); } return e; }\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy); vec2 a=texelFetch(plain,p,0).rg;\n" +
            " vec2 b=texelFetch(shifted,p,0).rg+texelFetch(shift,ivec2(0),0).rg; vec2 origin=vec2(p)*block;\n" +
            " bool keep=!(miss(origin,b)<miss(origin,a)); color=vec4(keep ? a : b, keep ? 1.0 : 0.0, 1.0); }";
    // The block vectors without their outliers: each block takes the vector median of its 3 × 3 neighbourhood, the neighbour's
    // vector (its own first) with the smallest summed distance to the other eight. The result is always a vector the driver
    // measured nearby, never a blend and never "no motion"
    static final String MEDIAN = "#version 310 es\n" +
            "precision highp float; uniform sampler2D motion; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy); ivec2 last=textureSize(motion,0)-ivec2(1); vec2 n[9];\n" +
            " for(int j=0;j<3;j++) for(int i=0;i<3;i++) n[j*3+i]=texelFetch(motion,clamp(p+ivec2(i-1,j-1),ivec2(0),last),0).rg;\n" +
            " vec2 best=n[4]; float least=1e30;\n" +
            " for(int a=0;a<9;a++){ float s=0.0; for(int b=0;b<9;b++){ vec2 d=abs(n[a]-n[b]); s+=d.x+d.y; }\n" +
            "  if(s<least || (a==4 && s<=least)){ least=s; best=n[a]; } }\n" +
            " color=vec4(best,0.0,1.0); }";
    // For the log, per block, as bytes so the read-back needs no float format. [what] 0: R the filtered vector's length (of
    // [STATS_LENGTH] luma px), G how far the median moved it from its input (of [STATS_CHANGE] luma px), B and A the plain
    // estimate on each axis (of [STATS_LENGTH] luma px). 1: the pre-shift on each axis in R and G. 2: R is 1 where the plain
    // estimate was kept
    static final String STATS = "#version 310 es\n" +
            "precision highp float; uniform sampler2D source; uniform sampler2D filtered; uniform sampler2D plain; uniform sampler2D shift;\n" +
            "uniform sampler2D choice; uniform int what; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy);\n" +
            " if(what==1){ color=vec4(min(abs(texelFetch(shift,ivec2(0),0).rg)/" + STATS_LENGTH + ".0,vec2(1.0)),0.0,1.0); return; }\n" +
            " if(what==2){ color=vec4(texelFetch(choice,p,0).b,0.0,0.0,1.0); return; }\n" +
            " vec2 f=texelFetch(filtered,p,0).rg; vec2 s=texelFetch(source,p,0).rg; vec2 d=texelFetch(plain,p,0).rg;\n" +
            " color=vec4(min(length(f)/" + STATS_LENGTH + ".0,1.0),min(length(f-s)/" + STATS_CHANGE + ".0,1.0),\n" +
            "  min(abs(d.x)/" + STATS_LENGTH + ".0,1.0),min(abs(d.y)/" + STATS_LENGTH + ".0,1.0)); }";

    // ---- TideCamera ----
    // The field's summed vector length, vectors at the search's edge and vectors, per tile of 8 × 8 blocks; then over the tiles
    static final String STAT = "#version 310 es\n" +
            "precision highp float; uniform sampler2D field; uniform vec2 cap; out vec4 color;\n" +
            "void main(){ ivec2 size=textureSize(field,0); ivec2 o=ivec2(gl_FragCoord.xy)*8; vec3 s=vec3(0.0);\n" +
            " for(int y=0;y<8;y++) for(int x=0;x<8;x++){ ivec2 q=o+ivec2(x,y); if(q.x>=size.x || q.y>=size.y) continue;\n" +
            "  vec2 v=texelFetch(field,q,0).rg; s+=vec3(length(v),(abs(v.x)>=cap.x || abs(v.y)>=cap.y) ? 1.0 : 0.0,1.0); }\n" +
            " color=vec4(s,1.0); }";
    static final String STAT_SUM = "#version 310 es\n" +
            "precision highp float; uniform sampler2D tiles; out vec4 color;\n" +
            "void main(){ ivec2 size=textureSize(tiles,0); vec3 s=vec3(0.0);\n" +
            " for(int y=0;y<size.y;y++) for(int x=0;x<size.x;x++) s+=texelFetch(tiles,ivec2(x,y),0).rgb; color=vec4(s,1.0); }";
    static final String POOL = "#version 310 es\n" +
            "precision highp float; uniform sampler2D src; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy)*2;\n" +
            " color=vec4(0.25*(texelFetch(src,p,0).r+texelFetch(src,p+ivec2(1,0),0).r+texelFetch(src,p+ivec2(0,1),0).r\n" +
            "  +texelFetch(src,p+ivec2(1,1),0).r),0.0,0.0,1.0); }";
    // Per block of [blk] × [blk] texels of the newer level (sampled every [stride] texels) and one row dy of the search: the
    // integer offset within base ± range on that row with the least mean |newer(x) − older(x − v)| (×255), and on the first row
    // that of no motion; base is the coarser level's vector, doubled. The rows run in parallel; ROWS keeps each block's best
    static final String SEARCH = "#version 310 es\n" +
            "precision highp float; uniform sampler2D older; uniform sampler2D newer; uniform sampler2D base; uniform int blk;\n" +
            "uniform int stride; uniform ivec2 range; uniform int useBase; out vec4 color;\n" +
            "void main(){ ivec2 f=ivec2(gl_FragCoord.xy); int rows=2*range.y+1; ivec2 p=ivec2(f.x,f.y/rows); int dy=f.y-p.y*rows-range.y;\n" +
            " ivec2 last=textureSize(newer,0)-ivec2(1); ivec2 o=p*blk; int side=blk/stride;\n" +
            " ivec2 b0=useBase==1 ? ivec2(round(texelFetch(base,p,0).rg*2.0)) : ivec2(0); float b[64]; int n=0;\n" +
            " for(int j=0;j<side;j++) for(int i=0;i<side;i++){ b[n]=texelFetch(newer,min(o+ivec2(i,j)*stride,last),0).r; n++; }\n" +
            " float best=1e9; ivec2 bv=b0;\n" +
            " for(int dx=-range.x;dx<=range.x;dx++){ ivec2 v=b0+ivec2(dx,dy); float s=0.0; int k=0;\n" +
            "  for(int j=0;j<side;j++) for(int i=0;i<side;i++){ s+=abs(b[k]-texelFetch(older,clamp(o+ivec2(i,j)*stride-v,ivec2(0),last),0).r); k++; }\n" +
            "  if(s<best){ best=s; bv=v; } }\n" +
            " float z=0.0; if(dy==-range.y){ int k=0; for(int j=0;j<side;j++) for(int i=0;i<side;i++){\n" +
            "  z+=abs(b[k]-texelFetch(older,min(o+ivec2(i,j)*stride,last),0).r); k++; } }\n" +
            " float m=float(n)/255.0; color=vec4(vec2(bv),best/m,z/m); }";
    // Each block's best row (the first on a tie, as one search in row order would keep it) and the no-motion difference
    static final String ROWS = "#version 310 es\n" +
            "precision highp float; uniform sampler2D rowsBest; uniform int rows; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy); vec4 first=texelFetch(rowsBest,ivec2(p.x,p.y*rows),0); vec4 best=first;\n" +
            " for(int r=1;r<rows;r++){ vec4 c=texelFetch(rowsBest,ivec2(p.x,p.y*rows+r),0); if(c.b<best.b) best=c; }\n" +
            " color=vec4(best.rg,best.b,first.a); }";
    // Per device block: the camera's motion (the homography), the search's local vector (median, bilinear) and the block's own
    // vector, each tested on the block as CHOOSE does; the camera's motion if it explains the block as well as the best, else the
    // local vector if it does, else the block's own
    static final String LADDER = "#version 310 es\n" +
            "precision highp float; uniform sampler2D own; uniform sampler2D local; uniform sampler2D older; uniform sampler2D newer;\n" +
            "uniform vec2 block; uniform vec2 scale; uniform vec2 sgn; uniform vec2 blockPx; uniform vec2 span; uniform vec2 lumaSize;\n" +
            "uniform mat3 camera; out vec4 color;\n" +
            "float miss(vec2 origin, vec2 v){ float e=0.0; for(int j=0;j<4;j++) for(int i=0;i<4;i++){\n" +
            "  vec2 uv=origin+(vec2(i,j)*0.25+0.125)*block; e+=abs(texture(newer,uv).r-texture(older,uv-v*scale).r); } return e; }\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy); vec2 origin=vec2(p)*block; vec2 vo=texelFetch(own,p,0).rg;\n" +
            " vec2 c=(vec2(p)+0.5)*blockPx; float s=lumaSize.x*0.5; vec2 pn=(c-lumaSize*0.5)/s; vec3 q=camera*vec3(pn,1.0);\n" +
            " vec2 vg=(pn-q.xy/q.z)*s*sgn; vec2 vl=texture(local,c/span).rg*sgn;\n" +
            " float eo=miss(origin,vo); float eg=miss(origin,vg); float el=miss(origin,vl); float best=min(min(eg,el),eo);\n" +
            " vec2 v=vo; if(el<=best) v=vl; if(eg<=best) v=vg; color=vec4(v,0.0,1.0); }";

    // ---- TideMotion (the own motion, DELOS for Apple's TideShaders.metal `tideLumaPyramid` and `tideFlow`) ----
    // The compute kernels become fragment passes: a texel's centre is gl_FragCoord, as Apple's kernels count it.
    /** tideLumaPyramid's level 0: the luma with a 3 × 3 binomial filter (1 2 1 × 1 2 1, edges repeated). */
    static final String MOTION_BLUR = "#version 310 es\n" +
            "precision highp float; uniform sampler2D sharp; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy); ivec2 last=textureSize(sharp,0)-ivec2(1); float v=0.0;\n" +
            " for(int y=-1;y<=1;y++) for(int x=-1;x<=1;x++)\n" +
            "  v+=texelFetch(sharp,clamp(p+ivec2(x,y),ivec2(0),last),0).r*float((2-abs(x))*(2-abs(y)));\n" +
            " color=vec4(v/16.0,0.0,0.0,1.0); }";
    /** tideLumaPyramid's levels 1-3: each texel the mean of the 2 × 2 below it. */
    static final String MOTION_LEVEL = "#version 310 es\n" +
            "precision highp float; uniform sampler2D finer; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy)*2; ivec2 last=textureSize(finer,0)-ivec2(1);\n" +
            " float v=texelFetch(finer,min(p,last),0).r+texelFetch(finer,min(p+ivec2(1,0),last),0).r\n" +
            "  +texelFetch(finer,min(p+ivec2(0,1),last),0).r+texelFetch(finer,min(p+ivec2(1,1),last),0).r;\n" +
            " color=vec4(0.25*v,0.0,0.0,1.0); }";
    /**
     * tideFlow: pyramidal Lucas-Kanade on an 8-pixel grid, from [current] to [previous], inverse compositional (the current
     * picture's gradients and their matrix once per cell, then only the previous picture per iteration). RG: where the cell's
     * centre was in the previous picture, relative to now, in pixels of this level. The coarsest level starts from a bounded
     * block match (±3 texels), every finer one from twice the coarser level's or from no motion where that matches better.
     */
    static final String MOTION_FLOW = "#version 310 es\n" +
            "precision highp float; uniform sampler2D current; uniform sampler2D previous; uniform sampler2D coarse;\n" +
            "uniform int coarsest; uniform ivec2 levelSize; out vec4 color;\n" +
            "float prev(vec2 position){ return texture(previous,(position+0.5)/vec2(levelSize)).r; }\n" +
            "float cur(ivec2 p){ return texelFetch(current,clamp(p,ivec2(0),levelSize-ivec2(1)),0).r; }\n" +
            "ivec2 tap(ivec2 center,int i){ return clamp(center+ivec2((i&3)*2-3,(i>>2)*2-3),ivec2(0),levelSize-ivec2(1)); }\n" +
            "float cost(ivec2 center,vec2 motion){ float c=0.0; for(int i=0;i<16;i++){ ivec2 p=tap(center,i);\n" +
            "  c+=abs(cur(p)-prev(vec2(p)+motion)); } return c; }\n" +
            "void main(){ ivec2 cell=ivec2(gl_FragCoord.xy); ivec2 center=min(cell*8+ivec2(4),levelSize-ivec2(1)); vec2 motion=vec2(0.0);\n" +
            " float values[16]; for(int i=0;i<16;i++) values[i]=cur(tap(center,i));\n" +
            " if(coarsest==0){ vec2 parentPixel=(vec2(center)+0.5)*0.5-0.5;\n" +
            "  vec2 gridUv=(parentPixel/8.0)/vec2(textureSize(coarse,0)); motion=texture(coarse,gridUv).xy*2.0;\n" +
            "  if(cost(center,vec2(0.0))<cost(center,motion)) motion=vec2(0.0);\n" +
            " } else {\n" +
            "  float best=0.0; for(int i=0;i<16;i++){ ivec2 p=tap(center,i); best+=abs(values[i]-texelFetch(previous,p,0).r); }\n" +
            "  for(int y=-3;y<=3;y++) for(int x=-3;x<=3;x++){ if(best<=0.0) break; float c=0.0;\n" +
            "   for(int i=0;i<16;i++){ ivec2 q=clamp(tap(center,i)+ivec2(x,y),ivec2(0),levelSize-ivec2(1));\n" +
            "    c+=abs(values[i]-texelFetch(previous,q,0).r); if(c>=best) break; }\n" +
            "   if(c<best){ best=c; motion=vec2(x,y); } }\n" +
            " }\n" +
            " ivec2 last=levelSize-ivec2(1); vec2 gradients[16]; vec3 m=vec3(0.0);\n" +
            " for(int i=0;i<16;i++){ ivec2 p=tap(center,i);\n" +
            "  vec2 g=0.5*vec2(cur(clamp(p+ivec2(1,0),ivec2(0),last))-cur(clamp(p-ivec2(1,0),ivec2(0),last)),\n" +
            "   cur(clamp(p+ivec2(0,1),ivec2(0),last))-cur(clamp(p-ivec2(0,1),ivec2(0),last)));\n" +
            "  gradients[i]=g; m+=vec3(g.x*g.x,g.x*g.y,g.y*g.y); }\n" +
            " float determinant=m.x*m.z-m.y*m.y;\n" +
            " if(determinant>=1e-8){ for(int iteration=0;iteration<6;iteration++){ vec2 rhs=vec2(0.0);\n" +
            "  for(int i=0;i<16;i++){ ivec2 p=tap(center,i); rhs+=gradients[i]*(prev(vec2(p)+motion)-values[i]); }\n" +
            "  vec2 delta=vec2(m.z*rhs.x-m.y*rhs.y,m.x*rhs.y-m.y*rhs.x)/determinant;\n" +
            "  motion-=delta/max(1.0,length(delta)/2.0); if(dot(delta,delta)<0.0001) break; } }\n" +
            " color=vec4(motion,0.0,1.0); }";

}
