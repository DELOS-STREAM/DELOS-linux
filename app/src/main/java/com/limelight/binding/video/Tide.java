package com.limelight.binding.video;

import android.opengl.GLES30;
import android.opengl.GLES31;
import android.opengl.GLES32;

import com.limelight.LimeLog;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * DELOS Tide, frame generation (docs/FRAME_GENERATION.md): between two pictures of the game the DELOS output shows frames made
 * between the two newest ones (interpolation, #171), so a 30 fps game fills a 60 or 120 Hz display; each picture is shown one step
 * later for it ((1 − 1/steps) of a game frame interval).
 * <p>
 * The motion comes from the Adreno driver's motion estimation (GL_QCOM_motion_estimation) between the pair, filtered by own passes
 * (pre-shift, vector median, best of nine, still mask). A driver that offers only its frame extrapolation
 * (GL_QCOM_frame_extrapolation) predicts the steps past the newest picture instead.
 * <p>
 * The pace is the game's, not the stream's: a decoded frame that repeats the previous one (a 30 fps game in a 60 fps stream), or
 * refines it on fast motion, is recognised and left out of the pair, and a generated frame takes its refresh. Every step comes from
 * the same pair, at t = offset / refreshes of the game's frame interval, spread evenly over its refreshes (at most the chosen
 * multiplier per game frame); a generated frame is never fed back in. GL thread only (DelosOutput's), with its context current.
 */
final class Tide implements AutoCloseable {
    private static final int OFFERS_EXTRAPOLATION = 1, OFFERS_MOTION_ESTIMATION = 2;
    private static final int GL_MOTION_ESTIMATION_SEARCH_BLOCK_X_QCOM = 0x8C90, GL_MOTION_ESTIMATION_SEARCH_BLOCK_Y_QCOM = 0x8C91;
    /** The difference grid: cells of 4 × 4 samples each. */
    private static final int CELLS_X = TideDecisions.CELLS_X, CELLS_Y = TideDecisions.CELLS_Y;
    /**
     * A cell changed when one of its samples moved by more than about 3 / 255 (the shader scales the largest difference by 8). A frame
     * repeats the previous picture when at most [MAX_CHANGED_CELLS] cells changed (re-encoding noise), or, right after a picture that
     * moved, when fewer than [REFINE_PERCENT] % of the cells that picture changed did: on fast motion the console's encoder sends the
     * repeat as a refinement of the same picture (about 15–20 % of the cells, observed on the Odin), not a new one.
     */
    private static final int MOVING_PAIR_CELLS = TideDecisions.MOVING_PAIR_CELLS;
    /** The vector statistics' byte scales (luma px at 255), the change that counts as "the median changed it" (luma px), and how often a pair is measured. */
    private static final int STATS_LENGTH = 64, STATS_CHANGE = 16, STATS_CHANGED_PX = 2, STATS_EVERY = 8;
    /**
     * The driver's search window as its vectors show it (about ±32 × ±27 luma px; the largest length ever returned is their
     * diagonal): a vector at least this long on an axis is "at the cap".
     */
    private static final int CAP_X = 30, CAP_Y = 25;

    static final String FULLSCREEN = "#version 310 es\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); }";
    // Per cell: R the largest difference (×8, the repeat test), G the mean difference (×4, the prediction error)
    private static final String DIFF = "#version 310 es\n" +
            "precision highp float; uniform sampler2D a; uniform sampler2D b; out vec4 color;\n" +
            "void main(){ vec2 cells=vec2(" + CELLS_X + ".0," + CELLS_Y + ".0); vec2 cell=floor(gl_FragCoord.xy); float d=0.0; float s=0.0;\n" +
            " for(int j=0;j<4;j++) for(int i=0;i<4;i++){ vec2 uv=(cell+(vec2(i,j)+0.5)/4.0)/cells;\n" +
            "  vec3 e=abs(texture(a,uv).rgb-texture(b,uv).rgb); float m=max(e.r,max(e.g,e.b)); d=max(d,m); s+=m; }\n" +
            " color=vec4(min(d*8.0,1.0),min(s/16.0*4.0,1.0),0.0,1.0); }";
    private static final String LUMA = "#version 310 es\n" +
            "precision highp float; uniform sampler2D src; uniform vec2 outSize; out vec4 color;\n" +
            "void main(){ vec3 c=texture(src,gl_FragCoord.xy/outSize).rgb; color=vec4(dot(c,vec3(0.299,0.587,0.114)),0.0,0.0,1.0); }";
    /**
     * The newest picture, sampled back along the motion: a pixel that moved by v over the pair moves by v·t over the step. The vector
     * is read where the content comes from, not at the output pixel: x + v(x)·t = p, solved by two fixed-point steps from p − v(p)·t
     * (#171 stage 1a), so the leading edge of a moving object advances with it. With [stillOn], pixels the still mask ([STILL])
     * marks are shown unmoved (stage 1c): standing still explained the pair better than the field's vector there.
     */
    private static final String WARP = "#version 310 es\n" +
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
    private static final String INTERP = "#version 310 es\n" +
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
    private static final String DENSE = "#version 310 es\n" +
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
    private static final String STILL = "#version 310 es\n" +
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
    private static final String BEST = "#version 310 es\n" +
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
    private static final String STILL_SOFT = "#version 310 es\n" +
            "precision highp float; uniform sampler2D raw; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy); ivec2 last=textureSize(raw,0)-ivec2(1); float s=0.0;\n" +
            " for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++) s+=texelFetch(raw,clamp(p+ivec2(i,j),ivec2(0),last),0).r;\n" +
            " color=vec4(s/9.0,0.0,0.0,1.0); }";
    // The older picture's luma moved by the pre-shift ([SHIFT]'s one texel, luma px), so the estimation finds what is left
    private static final String LUMA_SHIFT = "#version 310 es\n" +
            "precision highp float; uniform sampler2D src; uniform sampler2D shift; uniform vec2 outSize; uniform vec2 scale; out vec4 color;\n" +
            "void main(){ vec2 g=texelFetch(shift,ivec2(0),0).rg; vec3 c=texture(src,gl_FragCoord.xy/outSize-g*scale).rgb;\n" +
            " color=vec4(dot(c,vec3(0.299,0.587,0.114)),0.0,0.0,1.0); }";
    // The pre-shift: the mean vector of the previous pair's field (the camera's motion), held inside [limit] so that "no motion"
    // stays within the driver's search window around it
    private static final String SHIFT = "#version 310 es\n" +
            "precision highp float; uniform sampler2D field; uniform vec2 limit; out vec4 color;\n" +
            "void main(){ ivec2 size=textureSize(field,0); vec2 s=vec2(0.0); float n=0.0;\n" +
            " for(int y=0;y<size.y;y++) for(int x=0;x<size.x;x++){ vec2 v=texelFetch(field,ivec2(x,y),0).rg;\n" +
            "  if(abs(v.x)<1000.0 && abs(v.y)<1000.0){ s+=v; n+=1.0; } }\n" +
            " color=vec4(clamp(s/max(n,1.0),-limit,limit),0.0,1.0); }";
    // Per block, the better of the two estimates: the plain one (a) and the pre-shifted one with its shift added back (b). Each
    // is tested on this block of the newer luma against the older luma where the vector says it came from (16 samples, each the
    // mean of 2 × 2 texels); b is taken only when its difference is smaller. Both are vectors the driver measured: nothing is
    // blended and "no motion" is not offered. B is 1 where the plain estimate stayed (for the log)
    private static final String CHOOSE = "#version 310 es\n" +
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
    private static final String STATS = "#version 310 es\n" +
            "precision highp float; uniform sampler2D source; uniform sampler2D filtered; uniform sampler2D plain; uniform sampler2D shift;\n" +
            "uniform sampler2D choice; uniform int what; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy);\n" +
            " if(what==1){ color=vec4(min(abs(texelFetch(shift,ivec2(0),0).rg)/" + STATS_LENGTH + ".0,vec2(1.0)),0.0,1.0); return; }\n" +
            " if(what==2){ color=vec4(texelFetch(choice,p,0).b,0.0,0.0,1.0); return; }\n" +
            " vec2 f=texelFetch(filtered,p,0).rg; vec2 s=texelFetch(source,p,0).rg; vec2 d=texelFetch(plain,p,0).rg;\n" +
            " color=vec4(min(length(f)/" + STATS_LENGTH + ".0,1.0),min(length(f-s)/" + STATS_CHANGE + ".0,1.0),\n" +
            "  min(abs(d.x)/" + STATS_LENGTH + ".0,1.0),min(abs(d.y)/" + STATS_LENGTH + ".0,1.0)); }";

    /** [onRealFrame] results: a new picture of the game, an identical repeat, or the same picture with changed details. */
    static final int NEW_PICTURE = 0, REPEAT = 1, UPDATE = 2;

    private final int offered;
    private final int[] ring = new int[2];
    private int output;
    private int newest = -1;
    private int frames;
    private int width, height, internalFormat;
    private long newestTimestampNs;
    // The smoothed game interval that plans the steps, and the newest pair's own interval (TideDecisions.smoothInterval)
    private long intervalNs, lastIntervalNs;
    private int steps, nextStep, refreshes;
    private final int[] query = new int[1];
    private volatile int multiplier;
    // The latest difference test: changed cells and the summed mean difference
    private int diffChanged, diffError;
    private int lastPictureCells;
    // How far the last two pairs moved (summed difference) and the share of a step this pair extrapolates: a pair that moved
    // less than the one before (a camera slowing to a stop) is extrapolated less, so the stop does not overshoot and snap back
    private int pairError, previousPairError;
    private float damping = 1f;
    private long dampedPairs;
    // Whether the previous decoded frame repeated or refined its picture
    private boolean lastWasRepeat;
    // For the log
    // Volatile: the statistics read them from the decoder thread
    private volatile long generated, repeats, refinements, pictures;
    private final int[] recentChanged = new int[12];
    private int recentCount;
    private final int[] intervalRefreshes = new int[7];
    private int framebuffer, diffProgram, diffTexture;
    private final ByteBuffer diffPixels = ByteBuffer.allocateDirect(CELLS_X * CELLS_Y * 4).order(ByteOrder.nativeOrder());
    private final TideDecisions.Difference difference = new TideDecisions.Difference();
    // The warp: a luma copy per ring slot, the motion between the pair, and the vectors' orientation (found on a moving pair)
    private final int[] luma = new int[2];
    private int lumaWidth, lumaHeight, motion, lumaProgram, warpProgram;
    private boolean motionReady;
    private float signX = 1f, signY = 1f;
    private boolean oriented;
    // The vector median (the field the warp samples) and, for the log, the vectors' lengths and what the median changed,
    // measured on every [STATS_EVERY]th pair since the last log line; and the steps each way generated since then
    private int motionFiltered, motionWidth, motionHeight, medianProgram, statsProgram, statsTexture;
    private boolean medianChecked, medianOff, statsOff;
    private ByteBuffer statsPixels;
    private long motionPairs, statPairs, statBlocks, statChanged, statLengthSum, statCap, stepsDriver, stepsInterpolated;
    private int statLengthMax, statMaxX, statMaxY;
    // The estimation's time on the measured pairs since the last log line
    private long estimationNs, estimationCount;
    // The second estimate (a steady camera turn beyond the driver's search window): the previous pair's mean vector in one texel
    // (the pre-shift), the older luma moved by it, the estimate from there and the per-block choice between the two estimates;
    // the picture whose field [motionFiltered] holds (negative: none to start from) and whether this pair has both estimates.
    // For the log: the pairs with both, the shift's summed length (bytes of [STATS_LENGTH] luma px) on the measured ones, the
    // blocks that kept the plain estimate, and the second estimation's time
    private int shiftTexture, lumaShifted, motionShifted, motionChosen, shiftProgram, lumaShiftProgram, chooseProgram, blockX, blockY;
    private boolean shiftChecked, preShiftOff, shiftActive;
    private long fieldPicture = -1, shiftedPairs, estimatedPairs, shiftMeasured, keptBlocks, chosenBlocks, secondNs, secondCount;
    private float shiftLengthSum;
    // Stage 1c's still mask of the current pair at the luma size (raw and softened); off where its shaders cannot run
    private int stillRaw, still, stillProgram, stillSoftProgram;
    private boolean stillOff;
    // The best-of-nine field of the current pair ([BEST]); off where its shader cannot run
    private int motionBest, bestProgram;
    private boolean bestOff, bestReady;
    // Fast camera motion: the wide search, camera fit and ladder (TideCamera); off where it cannot run or the luma is too small
    private TideCamera camera;
    private boolean cameraOff, fastReady;
    // Interpolation: each new picture is shown one step late, the steps before it are made between it and the picture before;
    // whether the step just generated was the picture itself (not counted as generated)
    private int interpProgram;
    // The dense field for interpolation at [denseTau] (negative: not drawn for this pair)
    private int dense, denseProgram;
    private boolean denseOff;
    private float denseTau = -1f;
    private boolean stepWasPicture;
    // The output holds the newest pair's first interpolated frame, not yet shown (prepareAnchor)
    private boolean anchorReady;
    private final ByteBuffer shiftPixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder());

    private Tide(int multiplier, int offered) {
        this.multiplier = multiplier;
        this.offered = offered;
    }

    /** A generator when the driver offers frame extrapolation or motion estimation in the current context, null otherwise. */
    static Tide create(int multiplier) {
        try {
            System.loadLibrary("moonlight-core");
            int offered = nativeInit();
            return offered != 0 ? new Tide(multiplier, offered) : null;
        } catch (UnsatisfiedLinkError e) {
            return null;
        }
    }

    void setMultiplier(int multiplier) { this.multiplier = multiplier; }

    /**
     * Whether the newest picture is shown interpolated (#171; the driver offers motion estimation and there are steps to make): the
     * refresh it would take shows [generateAnchor] instead, and the picture itself comes as the last step ([generate] returns it).
     * Each picture is then shown (1 − 1/steps) of a game frame interval later (17 ms at 30 fps with 2×).
     */
    boolean interpolates() { return frames >= 2 && steps >= 2 && (offered & OFFERS_MOTION_ESTIMATION) != 0; }

    /**
     * Interpolation: draws the first frame between the two newest pictures as soon as the newest arrives (the motion takes a few
     * milliseconds), so that it is ready when the refresh the picture would take comes, held for the game's grid or not.
     */
    void prepareAnchor() {
        if (anchorReady || !interpolates()) return;
        ensureMotion();
        drawInterp(TideDecisions.offset(1, refreshes, steps) / (float) refreshes);
        stepsInterpolated++;
        anchorReady = true;
    }

    /** Interpolation: the first frame between the two newest pictures, shown on the refresh the newest one would take. */
    int generateAnchor() {
        prepareAnchor();
        anchorReady = false;
        return output;
    }

    /** The interpolated frame shown on a picture's refresh ([generateAnchor]) reached the display queue. */
    void countAnchorPresented() { generated++; }

    int multiplier() { return multiplier; }

    /** Generated frames presented so far ([countPresented]). */
    long generated() { return generated; }

    /** Decoded frames recognised as repeats of the previous one so far. */
    long repeats() { return repeats; }

    /** New pictures of the game so far (decoded frames that were neither repeats nor refinements). */
    long pictures() { return pictures; }

    /** Refreshes the game's frame interval spans (the plan of the newest pair). */
    int plannedRefreshes() { return refreshes; }

    /**
     * A decoded frame was drawn into [source] ([w] × [h]). A new picture becomes the newest of the pair and the steps until the next
     * one are planned from the interval to the previous picture and the display refresh ([periodNs]). A repeat changes no plan:
     * when it differs at all (a refinement on fast motion, a small HUD change on a still scene) it replaces the newest picture and
     * returns [UPDATE] (to be shown when no generated step takes its refresh), an identical one returns [REPEAT].
     */
    int onRealFrame(int source, int w, int h, long timestampNs, long periodNs) {
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, source);
        GLES31.glGetTexLevelParameteriv(GLES31.GL_TEXTURE_2D, 0, GLES31.GL_TEXTURE_INTERNAL_FORMAT, query, 0);
        final int format = query[0];
        if (w != width || h != height || format != internalFormat || ring[0] == 0) allocate(w, h, format);
        if (frames > 0) {
            diff(source, ring[newest]);
            final int changed = diffChanged, holdError = diffError;
            recentChanged[recentCount++ % recentChanged.length] = changed;
            // A refinement directly follows its picture: after a repeat the next frame is the game's next picture, however little
            // it moved (a slowing camera, a small object on a still scene)
            boolean refinement = TideDecisions.refinement(changed, lastWasRepeat, lastPictureCells);
            if (TideDecisions.repeated(changed, refinement)) {
                repeats++;
                lastWasRepeat = true;
                if (changed == 0) return REPEAT;
                // The same picture with changed details: it replaces the newest of the pair (its motion is estimated again), so
                // a detail that changed is never held back until the next picture
                if (refinement) refinements++;
                GLES32.glCopyImageSubData(source, GLES31.GL_TEXTURE_2D, 0, 0, 0, 0, ring[newest], GLES31.GL_TEXTURE_2D, 0, 0, 0, 0, w, h, 1);
                motionReady = anchorReady = false;
                return UPDATE;
            }
            lastPictureCells = changed;
            previousPairError = pairError;
            pairError = holdError;
            // Only a clear slow-down (under 70 %): the difference sum varies a little from pair to pair at a steady speed
            damping = TideDecisions.damping(pairError, previousPairError);
            if (damping < 1f) dampedPairs++;
            // A cut or a sudden start (three times the difference of the pair before): the camera's motion so far says nothing
            // about the next pair, which is estimated without a pre-shift
            if (previousPairError > 0 && pairError > previousPairError * 3L) fieldPicture = -1;
        }
        lastWasRepeat = false;
        motionReady = anchorReady = false;
        int slot = newest < 0 ? 0 : 1 - newest;
        GLES32.glCopyImageSubData(source, GLES31.GL_TEXTURE_2D, 0, 0, 0, 0, ring[slot], GLES31.GL_TEXTURE_2D, 0, 0, 0, 0, w, h, 1);
        long interval = frames > 0 ? timestampNs - newestTimestampNs : 0;
        newest = slot;
        newestTimestampNs = timestampNs;
        steps = refreshes = nextStep = 1;
        if (TideDecisions.validPair(frames, interval, periodNs, intervalNs)) {
            intervalNs = TideDecisions.smoothInterval(intervalNs, interval, lastIntervalNs);
            lastIntervalNs = interval;
            // The smoothed interval: arrival jitter must not change the plan (and t) from one game frame to the next
            refreshes = TideDecisions.refreshes(intervalNs, periodNs);
            steps = TideDecisions.steps(refreshes, multiplier);
            frames++;
            intervalRefreshes[Math.min(refreshes, intervalRefreshes.length - 1)]++;
        } else {
            // The first frame, or one after a gap: no pair to extrapolate from yet
            frames = 1;
            intervalNs = lastIntervalNs = 0;
            fieldPicture = -1;
        }
        pictures++;
        return NEW_PICTURE;
    }

    /** Whether a generated frame belongs before the next picture. */
    boolean hasStep() { return frames >= 2 && nextStep < steps; }

    /** Whether there is a pair to extrapolate from (a repeat of its newest picture adds nothing to show then). */
    boolean paired() { return frames >= 2; }

    /**
     * The refresh after the newest picture that the next step is shown on: the steps spread evenly over the refreshes of one game
     * frame interval (1 .. refreshes − 1).
     */
    int nextOffset() { return TideDecisions.offset(nextStep, refreshes, steps); }

    /** The next step is not shown (a decoded frame or a busy GPU came first, or its refresh has passed). */
    void skipStep() { nextStep++; }

    /** Generates the next step into the output texture and returns it; a driver error is returned as an exception. */
    int generate() {
        stepWasPicture = false;
        anchorReady = false;
        if (interpolates()) {
            // Each step shows the content of the next step's time, the last one the newest picture itself
            final int next = ++nextStep;
            if (next >= steps) {
                stepWasPicture = true;
                return ring[newest];
            }
            ensureMotion();
            drawInterp(TideDecisions.offset(next, refreshes, steps) / (float) refreshes);
            stepsInterpolated++;
            return output;
        }
        // Without motion estimation: the driver's extrapolation past the newest picture
        float t = nextOffset() / (float) refreshes * damping;
        nextStep++;
        int error = nativeExtrapolate(ring[1 - newest], ring[newest], output, t);
        if (error != 0) throw new IllegalStateException("glExtrapolateTex2DQCOM error 0x" + Integer.toHexString(error));
        stepsDriver++;
        return output;
    }

    /**
     * A generated frame reached the display queue (#172, S1): only these count, so the overlay's generated rate is frames handed
     * to the compositor, not frames drawn and then dropped for want of an output buffer.
     */
    void countPresented() { if (!stepWasPicture) generated++; }

    /** Whether the step [generate] returned last was the newest picture itself (interpolation's last step). */
    boolean stepWasPicture() { return stepWasPicture; }

    // ---- The DELOS Tide bench (debug instrumentation TideDumpInstrumentation, #171): today's outputs of the newest pair ----

    /** Whether the driver offers frame extrapolation (the driver way) in this context. */
    boolean benchHasDriver() { return (offered & OFFERS_EXTRAPOLATION) != 0; }

    /** Whether the driver offers motion estimation (the warp way). */
    boolean benchHasWarp() { return (offered & OFFERS_MOTION_ESTIMATION) != 0; }

    /** The damping of the newest pair (the share of each step it extrapolates). */
    float benchDamping() { return damping; }

    /** The driver's extrapolation of the newest pair by [t] into the output texture, which it returns. */
    int benchDriver(float t) {
        int error = nativeExtrapolate(ring[1 - newest], ring[newest], output, t);
        if (error != 0) throw new IllegalStateException("glExtrapolateTex2DQCOM error 0x" + Integer.toHexString(error));
        return output;
    }

    /** The interpolation between the newest pair at [tau] into the output texture, which it returns (estimates the field first). */
    int benchInterp(float tau) {
        ensureMotion();
        drawInterp(tau);
        return output;
    }

    /** The warp of the newest pair by [t] into the output texture, which it returns (estimates the pair's field first). */
    int benchWarp(float t) {
        ensureMotion();
        drawWarp(ring[newest], t, true);
        return output;
    }

    /**
     * The field the warp samples (after the pre-shift choice and the median), oriented and in luma px, as x, y per block row by row
     * from the first texture row; with [benchFieldInfo] its size, the luma size and the search block.
     */
    float[] benchField() {
        ensureMotion();
        int field = warpField();
        bindTarget(field, motionWidth, motionHeight);
        java.nio.FloatBuffer pixels = ByteBuffer.allocateDirect(motionWidth * motionHeight * 16).order(ByteOrder.nativeOrder()).asFloatBuffer();
        GLES31.glReadPixels(0, 0, motionWidth, motionHeight, GLES31.GL_RGBA, GLES31.GL_FLOAT, pixels);
        float[] out = new float[motionWidth * motionHeight * 2];
        for (int i = 0; i < motionWidth * motionHeight; i++) {
            out[i * 2] = pixels.get(i * 4) * signX;
            out[i * 2 + 1] = pixels.get(i * 4 + 1) * signY;
        }
        return out;
    }

    /** motionWidth, motionHeight, lumaWidth, lumaHeight, blockX, blockY, pre-shift used (1/0). */
    int[] benchFieldInfo() { return new int[]{motionWidth, motionHeight, lumaWidth, lumaHeight, blockX, blockY, shiftActive ? 1 : 0}; }

    /**
     * For the log: the way in use, both ways' errors relative to holding the picture, the game's frame intervals in refreshes, and,
     * since the last call (which starts these counts over): the steps each way generated; the motion vectors of the measured pairs
     * (mean and largest length in picture px, the share the median moved by more than [STATS_CHANGED_PX] luma px, the share at
     * the driver's search cap and its largest vector per axis in luma px); the estimation's time; both ways' errors on fast pairs.
     */
    String generatedChanged() {
        StringBuilder out = new StringBuilder().append((offered & OFFERS_MOTION_ESTIMATION) != 0 ? "interpolation" : "driver extrapolation")
                .append(", refinements ").append(refinements).append(", damped pairs ")
                .append(dampedPairs).append(", intervals");
        for (int i = 1; i < intervalRefreshes.length; i++) out.append(' ').append(i).append(':').append(intervalRefreshes[i]);
        out.append(", format 0x").append(Integer.toHexString(internalFormat));
        out.append(", steps interpolated ").append(stepsInterpolated).append(" driver ").append(stepsDriver);
        if (medianOff) out.append(", vector median off");
        else if (statBlocks > 0) {
            // Byte values back to luma px, then to picture px (the luma is about half the picture's size)
            final float luma = STATS_LENGTH / 255f, px = width / (float) Math.max(1, lumaWidth) * luma;
            out.append(", vectors mean ").append(Math.round(statLengthSum * px / statBlocks * 10) / 10f).append(" px max ")
                    .append(Math.round(statLengthMax * px * 10) / 10f).append(" px, median changed ")
                    .append(Math.round(statChanged * 1000f / statBlocks) / 10f).append(" % (").append(statPairs).append(" pairs), at cap ")
                    .append(Math.round(statCap * 1000f / statBlocks) / 10f).append(" %, max x ")
                    .append(Math.round(statMaxX * luma * 10) / 10f).append(" y ").append(Math.round(statMaxY * luma * 10) / 10f).append(" luma px");
        } else out.append(", vectors not measured");
        // Wall time of the driver's call with the GPU idle before and finished after it (glFinish), on every [STATS_EVERY]th pair;
        // after the plus the second call (the pre-shifted estimate) on the pairs that have it
        if (estimationCount > 0) {
            out.append(", estimation ").append(Math.round(estimationNs / 10_000f / estimationCount) / 100f);
            if (secondCount > 0) out.append(" + ").append(Math.round(secondNs / 10_000f / secondCount) / 100f);
            out.append(" ms");
        }
        if (preShiftOff) out.append(", pre-shift off");
        else if (estimatedPairs > 0) {
            out.append(", pre-shift on ").append(shiftedPairs).append(" of ").append(estimatedPairs).append(" pairs");
            if (shiftMeasured > 0) out.append(", shift mean ").append(Math.round(shiftLengthSum * (STATS_LENGTH / 255f)
                    * width / Math.max(1, lumaWidth) / shiftMeasured * 10) / 10f).append(" px");
            if (chosenBlocks > 0) out.append(", unshifted kept ").append(Math.round(keptBlocks * 1000f / chosenBlocks) / 10f).append(" %");
        }
        if (camera != null) out.append(", camera search on ").append(camera.fastPairs()).append(" of ").append(camera.pairs()).append(" pairs");
        if (cameraOff) out.append(", camera search off");
        stepsDriver = stepsInterpolated = statPairs = statBlocks = statChanged = statLengthSum = statCap = estimationNs = estimationCount = 0;
        shiftedPairs = estimatedPairs = shiftMeasured = keptBlocks = chosenBlocks = secondNs = secondCount = 0;
        statLengthMax = statMaxX = statMaxY = 0;
        shiftLengthSum = 0f;
        return out.toString();
    }

    /** The changed cells of the latest repeat tests, oldest first (for the log). */
    String recentChangedCells() {
        StringBuilder out = new StringBuilder();
        int n = Math.min(recentCount, recentChanged.length);
        for (int i = recentCount - n; i < recentCount; i++) out.append(i > recentCount - n ? " " : "").append(recentChanged[i % recentChanged.length]);
        return out.toString();
    }

    /** Forgets the pair (a new stream size, a mode change): the next decoded frame starts over. */
    void reset() {
        frames = 0;
        newest = -1;
        intervalNs = lastIntervalNs = 0;
        steps = refreshes = nextStep = 1;
        motionReady = anchorReady = false;
        if (camera != null) camera.forget();
        fieldPicture = -1;
    }

    /**
     * The motion of the current pair, estimated once per pair (or after a refinement replaced its newest picture). When the pair
     * before it has a field, a second estimate starts from that field's mean vector ([prepareShift]): the older luma moved by it,
     * so the driver finds the rest inside its window. Each block then takes the estimate that explains it better
     * ([chooseVectors]): a steady turn is followed to about twice the window, and what stays still on screen (or turns the other
     * way) keeps the plain estimate.
     */
    private void ensureMotion() {
        if (motionReady) return;
        bestReady = fastReady = false;
        denseTau = -1f;
        drawLuma(newest);
        drawLuma(1 - newest);
        shiftActive = prepareShift();
        if (shiftActive) drawShiftedLuma(1 - newest);
        estimatedPairs++;
        final boolean measured = motionPairs++ % STATS_EVERY == 0;
        long started = 0;
        if (measured) {
            GLES31.glFinish();
            started = System.nanoTime();
        }
        int error = nativeEstimateMotion(luma[1 - newest], luma[newest], motion);
        if (error != 0) throw new IllegalStateException("glTexEstimateMotionQCOM error 0x" + Integer.toHexString(error));
        if (measured) {
            GLES31.glFinish();
            estimationNs += System.nanoTime() - started;
            estimationCount++;
            started = System.nanoTime();
        }
        if (shiftActive) {
            error = nativeEstimateMotion(lumaShifted, luma[newest], motionShifted);
            if (error != 0) {
                // The plain estimate is there: the pair goes on with it alone, and so does every pair after it
                shiftActive = false;
                preShiftOff = true;
                LimeLog.warning("Frame generation: pre-shift off: second estimation error 0x" + Integer.toHexString(error));
            } else {
                if (measured) {
                    GLES31.glFinish();
                    secondNs += System.nanoTime() - started;
                    secondCount++;
                }
                chooseVectors();
                shiftedPairs++;
            }
        }
        filterMotion();
        fieldPicture = medianOff ? -1 : pictures;
        if (measured) measureMotion();
        motionReady = true;
        if (!oriented) orient();
        drawBest();
        drawFast();
        drawStill();
    }

    /** On a fast pair, the camera's ladder over the best-of-nine field (TideCamera). */
    private void drawFast() {
        if (cameraOff) return;
        try {
            if (camera == null) {
                camera = new TideCamera(lumaWidth, lumaHeight, motionWidth, motionHeight, blockX, blockY);
                if (!camera.usable()) {
                    cameraOff = true;
                    return;
                }
            }
            fastReady = camera.draw(warpField(), luma[1 - newest], luma[newest], signX, signY, FULLSCREEN, MEDIAN);
        } catch (RuntimeException e) {
            // The warp goes on with the best-of-nine field
            cameraOff = true;
            fastReady = false;
            LimeLog.warning("Frame generation: fast camera search off: " + e.getMessage());
        }
    }

    /** The field the warp samples: the best of nine after the median, the median's, or the driver's own where those cannot run. */
    private int warpField() { return fastReady ? camera.field() : bestReady ? motionBest : medianOff ? motion : motionFiltered; }

    /** The best-of-nine field of the current pair (after the orientation, which its vectors need). */
    private void drawBest() {
        if (bestOff) return;
        try {
            if (bestProgram == 0) bestProgram = DelosOutput.program(FULLSCREEN, BEST);
            int source = warpField();
            bindTarget(motionBest, motionWidth, motionHeight);
            GLES31.glUseProgram(bestProgram);
            sampler(bestProgram, 0, "motion", source);
            sampler(bestProgram, 1, "older", luma[1 - newest]);
            sampler(bestProgram, 2, "newer", luma[newest]);
            GLES31.glUniform2f(GLES31.glGetUniformLocation(bestProgram, "block"), blockX / (float) lumaWidth, blockY / (float) lumaHeight);
            GLES31.glUniform2f(GLES31.glGetUniformLocation(bestProgram, "scale"), signX / lumaWidth, signY / lumaHeight);
            GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
            GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
            bestReady = true;
        } catch (RuntimeException e) {
            // The warp goes on with the median's field
            bestOff = true;
            LimeLog.warning("Frame generation: best-of-nine off: " + e.getMessage());
        }
    }

    /** Stage 1c: the still mask of the current pair (after the orientation, which its vectors need). */
    private void drawStill() {
        if (stillOff) return;
        try {
            if (stillProgram == 0) {
                stillProgram = DelosOutput.program(FULLSCREEN, STILL);
                stillSoftProgram = DelosOutput.program(FULLSCREEN, STILL_SOFT);
            }
            bindTarget(stillRaw, lumaWidth, lumaHeight);
            GLES31.glUseProgram(stillProgram);
            sampler(stillProgram, 0, "newer", luma[newest]);
            sampler(stillProgram, 1, "older", luma[1 - newest]);
            sampler(stillProgram, 2, "motion", warpField());
            GLES31.glUniform2f(GLES31.glGetUniformLocation(stillProgram, "lumaSize"), lumaWidth, lumaHeight);
            GLES31.glUniform2f(GLES31.glGetUniformLocation(stillProgram, "scale"), signX / lumaWidth, signY / lumaHeight);
            GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
            bindTarget(still, lumaWidth, lumaHeight);
            GLES31.glUseProgram(stillSoftProgram);
            sampler(stillSoftProgram, 0, "raw", stillRaw);
            GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
            GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        } catch (RuntimeException e) {
            // The warp goes on without the mask
            stillOff = true;
            LimeLog.warning("Frame generation: still mask off: " + e.getMessage());
        }
    }

    /**
     * The driver's vectors through the 3 × 3 vector median into the field the warp samples. A device that cannot run it (the
     * shader, or a half-float target) keeps the driver's own vectors: the warp goes on, the log says "vector median off".
     */
    private void filterMotion() {
        if (medianOff) return;
        try {
            if (medianProgram == 0) medianProgram = DelosOutput.program(FULLSCREEN, MEDIAN);
            bindTarget(motionFiltered, motionWidth, motionHeight);
            if (!medianChecked) {
                medianChecked = true;
                final int status = GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER);
                if (status != GLES31.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("target 0x" + Integer.toHexString(status));
            }
        } catch (RuntimeException e) {
            medianOff = true;
            LimeLog.warning("Frame generation: vector median off: " + e);
            return;
        }
        GLES31.glUseProgram(medianProgram);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, shiftActive ? motionChosen : motion);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(medianProgram, "motion"), 0);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
    }

    /**
     * The pre-shift for the current pair into [shiftTexture]: the mean of the field in [motionFiltered] when that is the field of
     * this pair or of the one right before it, held within the search window. False (the plain estimate alone) before the
     * vectors' orientation is known, without the median (the warp then reads the driver's field directly), without such a
     * field, or on a device that cannot run a pass: one warning, then every pair is estimated once as before.
     */
    private boolean prepareShift() {
        if (preShiftOff || medianOff || !oriented || fieldPicture < 0 || pictures - fieldPicture > 1) return false;
        try {
            if (shiftProgram == 0) shiftProgram = DelosOutput.program(FULLSCREEN, SHIFT);
            if (lumaShiftProgram == 0) lumaShiftProgram = DelosOutput.program(FULLSCREEN, LUMA_SHIFT);
            if (chooseProgram == 0) chooseProgram = DelosOutput.program(FULLSCREEN, CHOOSE);
            bindTarget(shiftTexture, 1, 1);
            if (!shiftChecked) {
                shiftChecked = true;
                final int status = GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER);
                if (status != GLES31.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("target 0x" + Integer.toHexString(status));
            }
        } catch (RuntimeException e) {
            preShiftOff = true;
            LimeLog.warning("Frame generation: pre-shift off: " + e);
            return false;
        }
        GLES31.glUseProgram(shiftProgram);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, motionFiltered);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(shiftProgram, "field"), 0);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(shiftProgram, "limit"), CAP_X, CAP_Y);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        return true;
    }

    /** Per block the better of the plain and the pre-shifted estimate into [motionChosen], the median's input for this pair. */
    private void chooseVectors() {
        bindTarget(motionChosen, motionWidth, motionHeight);
        GLES31.glUseProgram(chooseProgram);
        sampler(chooseProgram, 0, "plain", motion);
        sampler(chooseProgram, 1, "shifted", motionShifted);
        sampler(chooseProgram, 2, "shift", shiftTexture);
        sampler(chooseProgram, 3, "older", luma[1 - newest]);
        sampler(chooseProgram, 4, "newer", luma[newest]);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(chooseProgram, "block"), blockX / (float) lumaWidth, blockY / (float) lumaHeight);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(chooseProgram, "scale"), signX / lumaWidth, signY / lumaHeight);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
    }

    /** [texture] on texture unit [unit] as [program]'s sampler [name]. */
    static void sampler(int program, int unit, String name, int texture) {
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0 + unit);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, texture);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(program, name), unit);
    }

    /** The luma of ring slot [slot] moved by the pre-shift (in the direction the vectors' orientation says), into [lumaShifted]. */
    private void drawShiftedLuma(int slot) {
        bindTarget(lumaShifted, lumaWidth, lumaHeight);
        GLES31.glUseProgram(lumaShiftProgram);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, ring[slot]);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(lumaShiftProgram, "src"), 0);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE2);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, shiftTexture);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(lumaShiftProgram, "shift"), 2);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(lumaShiftProgram, "outSize"), lumaWidth, lumaHeight);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(lumaShiftProgram, "scale"), signX / lumaWidth, signY / lumaHeight);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
    }

    /**
     * The current pair's vectors into the log's counts: a byte picture of lengths, changes and the plain
     * estimate's components, read back (one texel per block), then the shift and the choice of a pair that has both estimates.
     * Not without the median: the counts describe the filtered field.
     */
    private void measureMotion() {
        if (statsOff || medianOff) return;
        try {
            if (statsProgram == 0) statsProgram = DelosOutput.program(FULLSCREEN, STATS);
        } catch (RuntimeException e) {
            statsOff = true;
            LimeLog.warning("Frame generation: vector statistics off: " + e);
            return;
        }
        if (statsTexture == 0) {
            statsTexture = texture(GLES31.GL_RGBA8, motionWidth, motionHeight);
            statsPixels = ByteBuffer.allocateDirect(motionWidth * motionHeight * 4).order(ByteOrder.nativeOrder());
        }
        bindTarget(statsTexture, motionWidth, motionHeight);
        GLES31.glUseProgram(statsProgram);
        // The median's input, its result, the plain estimate, the shift and the choice (the plain estimate where there is none)
        final int source = shiftActive ? motionChosen : motion;
        sampler(statsProgram, 0, "source", source);
        sampler(statsProgram, 1, "filtered", motionFiltered);
        sampler(statsProgram, 2, "plain", motion);
        sampler(statsProgram, 3, "shift", shiftTexture);
        sampler(statsProgram, 4, "choice", source);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(statsProgram, "what"), 0);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        statsPixels.clear();
        GLES31.glReadPixels(0, 0, motionWidth, motionHeight, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, statsPixels);
        final int blocks = motionWidth * motionHeight;
        final int changedLevel = STATS_CHANGED_PX * 255 / STATS_CHANGE, capX = CAP_X * 255 / STATS_LENGTH, capY = CAP_Y * 255 / STATS_LENGTH;
        long lengths = 0;
        for (int i = 0; i < blocks; i++) {
            final int length = statsPixels.get(i * 4) & 0xFF, x = statsPixels.get(i * 4 + 2) & 0xFF, y = statsPixels.get(i * 4 + 3) & 0xFF;
            lengths += length;
            if (length > statLengthMax) statLengthMax = length;
            if ((statsPixels.get(i * 4 + 1) & 0xFF) > changedLevel) statChanged++;
            if (x >= capX || y >= capY) statCap++;
            if (x > statMaxX) statMaxX = x;
            if (y > statMaxY) statMaxY = y;
        }
        statLengthSum += lengths;
        statBlocks += blocks;
        statPairs++;
        if (shiftActive) {
            // Which blocks kept the plain estimate
            GLES31.glUniform1i(GLES31.glGetUniformLocation(statsProgram, "what"), 2);
            GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
            statsPixels.clear();
            GLES31.glReadPixels(0, 0, motionWidth, motionHeight, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, statsPixels);
            for (int i = 0; i < blocks; i++) if ((statsPixels.get(i * 4) & 0xFF) > 127) keptBlocks++;
            chosenBlocks += blocks;
            // The applied shift, from one texel of the same picture
            GLES31.glViewport(0, 0, 1, 1);
            GLES31.glUniform1i(GLES31.glGetUniformLocation(statsProgram, "what"), 1);
            GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
            shiftPixel.clear();
            GLES31.glReadPixels(0, 0, 1, 1, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, shiftPixel);
            shiftLengthSum += (float) Math.hypot(shiftPixel.get(0) & 0xFF, shiftPixel.get(1) & 0xFF);
            shiftMeasured++;
        }
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
    }

    /** The luma of ring slot [slot] into its luma texture, at the motion estimation's size. */
    private void drawLuma(int slot) {
        if (lumaProgram == 0) lumaProgram = DelosOutput.program(FULLSCREEN, LUMA);
        if (luma[0] == 0) allocateWarp();
        bindTarget(luma[slot], lumaWidth, lumaHeight);
        GLES31.glUseProgram(lumaProgram);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, ring[slot]);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(lumaProgram, "src"), 0);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(lumaProgram, "outSize"), lumaWidth, lumaHeight);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
    }

    /**
     * Which way the vectors point: the older picture warped a full step along them must look like the newest one. Tried for both
     * signs of x and y on a pair that moved; the smallest error wins.
     */
    private void orient() {
        diff(ring[1 - newest], ring[newest]);
        if (diffChanged < MOVING_PAIR_CELLS) return;
        final int moved = diffError;
        int best = Integer.MAX_VALUE;
        float bestX = 1f, bestY = 1f;
        for (float sx = -1f; sx <= 1f; sx += 2f) {
            for (float sy = -1f; sy <= 1f; sy += 2f) {
                signX = sx;
                signY = sy;
                drawWarp(ring[1 - newest], 1f, false);
                diff(output, ring[newest]);
                if (diffError < best) { best = diffError; bestX = sx; bestY = sy; }
            }
        }
        signX = bestX;
        signY = bestY;
        oriented = true;
        LimeLog.info("Frame generation: motion vectors oriented " + bestX + "," + bestY + " (error " + best + " of " + moved + ")");
    }

    /** [source] warped [t] pair intervals along the motion into the output texture; [held] applies the still mask (the newest picture). */
    private void drawWarp(int source, float t, boolean held) {
        if (warpProgram == 0) warpProgram = DelosOutput.program(FULLSCREEN, WARP);
        bindTarget(output, width, height);
        GLES31.glUseProgram(warpProgram);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, source);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(warpProgram, "src"), 0);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE1);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, warpField());
        GLES31.glUniform1i(GLES31.glGetUniformLocation(warpProgram, "motion"), 1);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE2);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, still);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(warpProgram, "still"), 2);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(warpProgram, "stillOn"), held && !stillOff && still != 0 ? 1 : 0);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(warpProgram, "outSize"), width, height);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(warpProgram, "scale"), signX / lumaWidth, signY / lumaHeight);
        GLES31.glUniform1f(GLES31.glGetUniformLocation(warpProgram, "t"), t);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
    }

    /** The frame at [tau] between the two newest pictures into the output texture ([INTERP]). */
    private void drawInterp(float tau) {
        final boolean denseOn = drawDense(tau);
        if (interpProgram == 0) interpProgram = DelosOutput.program(FULLSCREEN, INTERP);
        bindTarget(output, width, height);
        GLES31.glUseProgram(interpProgram);
        sampler(interpProgram, 0, "older", ring[1 - newest]);
        sampler(interpProgram, 1, "newer", ring[newest]);
        sampler(interpProgram, 2, "motion", warpField());
        sampler(interpProgram, 3, "still", still);
        sampler(interpProgram, 4, "dense", dense);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(interpProgram, "stillOn"), !stillOff && still != 0 ? 1 : 0);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(interpProgram, "denseOn"), denseOn ? 1 : 0);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(interpProgram, "outSize"), width, height);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(interpProgram, "scale"), signX / lumaWidth, signY / lumaHeight);
        GLES31.glUniform1f(GLES31.glGetUniformLocation(interpProgram, "tau"), tau);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
    }

    /** The dense field of the current pair at [tau] (once per pair and time); false where it cannot run (INTERP reads the blocks). */
    private boolean drawDense(float tau) {
        if (denseOff) return false;
        if (tau == denseTau) return true;
        try {
            if (denseProgram == 0) denseProgram = DelosOutput.program(FULLSCREEN, DENSE);
            bindTarget(dense, lumaWidth, lumaHeight);
            GLES31.glUseProgram(denseProgram);
            sampler(denseProgram, 0, "motion", warpField());
            sampler(denseProgram, 1, "older", luma[1 - newest]);
            sampler(denseProgram, 2, "newer", luma[newest]);
            GLES31.glUniform2f(GLES31.glGetUniformLocation(denseProgram, "lumaSize"), lumaWidth, lumaHeight);
            GLES31.glUniform2f(GLES31.glGetUniformLocation(denseProgram, "blockPx"), blockX, blockY);
            GLES31.glUniform2f(GLES31.glGetUniformLocation(denseProgram, "scale"), signX / lumaWidth, signY / lumaHeight);
            GLES31.glUniform1f(GLES31.glGetUniformLocation(denseProgram, "tau"), tau);
            GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
            GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
            denseTau = tau;
            return true;
        } catch (RuntimeException e) {
            // Interpolation goes on with the block field
            denseOff = true;
            LimeLog.warning("Frame generation: dense field off: " + e.getMessage());
            return false;
        }
    }

    /**
     * Compares [a] and [b] on a 64 × 36 grid drawn on the GPU and read back (about 9 KB, one short wait for this pass): [diffChanged]
     * the cells that changed, [diffError] the summed mean difference.
     */
    private void diff(int a, int b) {
        if (diffProgram == 0) {
            diffProgram = DelosOutput.program(FULLSCREEN, DIFF);
            diffTexture = texture(GLES31.GL_RGBA8, CELLS_X, CELLS_Y);
        }
        bindTarget(diffTexture, CELLS_X, CELLS_Y);
        GLES31.glUseProgram(diffProgram);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, a);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(diffProgram, "a"), 0);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE1);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, b);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(diffProgram, "b"), 1);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        diffPixels.clear();
        GLES31.glReadPixels(0, 0, CELLS_X, CELLS_Y, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, diffPixels);
        difference.read(diffPixels);
        diffChanged = difference.changed;
        diffError = difference.error;
    }

    /** Draws into [texture] ([w] × [h]) through the generator's own framebuffer. */
    private void bindTarget(int texture, int w, int h) {
        if (framebuffer == 0) {
            int[] id = new int[1];
            GLES31.glGenFramebuffers(1, id, 0);
            framebuffer = id[0];
        }
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, texture, 0);
        GLES31.glViewport(0, 0, w, h);
    }

    private static int texture(int format, int w, int h) {
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, id[0]);
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, format, w, h);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        return id[0];
    }

    private void allocate(int w, int h, int format) {
        deleteFrames();
        ring[0] = texture(format, w, h);
        ring[1] = texture(format, w, h);
        output = texture(format, w, h);
        width = w;
        height = h;
        internalFormat = format;
        reset();
    }

    /** The luma pair at half the picture size, rounded down to whole search blocks, and the motion texture (one texel per block). */
    private void allocateWarp() {
        GLES31.glGetIntegerv(GL_MOTION_ESTIMATION_SEARCH_BLOCK_X_QCOM, query, 0);
        blockX = Math.max(1, query[0]);
        GLES31.glGetIntegerv(GL_MOTION_ESTIMATION_SEARCH_BLOCK_Y_QCOM, query, 0);
        blockY = Math.max(1, query[0]);
        lumaWidth = Math.max(blockX, width / 2 / blockX * blockX);
        lumaHeight = Math.max(blockY, height / 2 / blockY * blockY);
        luma[0] = texture(GLES30.GL_R8, lumaWidth, lumaHeight);
        luma[1] = texture(GLES30.GL_R8, lumaWidth, lumaHeight);
        lumaShifted = texture(GLES30.GL_R8, lumaWidth, lumaHeight);
        motionWidth = lumaWidth / blockX;
        motionHeight = lumaHeight / blockY;
        motion = texture(GLES30.GL_RGBA16F, motionWidth, motionHeight);
        motionShifted = texture(GLES30.GL_RGBA16F, motionWidth, motionHeight);
        motionChosen = texture(GLES30.GL_RGBA16F, motionWidth, motionHeight);
        motionFiltered = texture(GLES30.GL_RGBA16F, motionWidth, motionHeight);
        shiftTexture = texture(GLES30.GL_RGBA16F, 1, 1);
        motionBest = texture(GLES30.GL_RGBA16F, motionWidth, motionHeight);
        dense = texture(GLES30.GL_RGBA16F, lumaWidth, lumaHeight);
        stillRaw = texture(GLES30.GL_R8, lumaWidth, lumaHeight);
        still = texture(GLES30.GL_R8, lumaWidth, lumaHeight);
        LimeLog.info("Frame generation warp: luma " + lumaWidth + "x" + lumaHeight + ", search block " + blockX + "x" + blockY);
    }

    private void deleteFrames() {
        if (ring[0] != 0) GLES31.glDeleteTextures(3, new int[]{ring[0], ring[1], output}, 0);
        ring[0] = ring[1] = output = 0;
        if (luma[0] != 0) GLES31.glDeleteTextures(12, new int[]{luma[0], luma[1], lumaShifted, motion, motionShifted, motionChosen, motionFiltered, shiftTexture, stillRaw, still, motionBest, dense}, 0);
        luma[0] = luma[1] = lumaShifted = motion = motionShifted = motionChosen = motionFiltered = shiftTexture = stillRaw = still = motionBest = dense = 0;
        denseTau = -1f;
        bestReady = false;
        if (camera != null) camera.close();
        camera = null;
        fastReady = false;
        fieldPicture = -1;
        // The statistics picture has the motion field's size
        if (statsTexture != 0) GLES31.glDeleteTextures(1, new int[]{statsTexture}, 0);
        statsTexture = 0;
        statsPixels = null;
    }

    @Override
    public void close() {
        deleteFrames();
        for (int program : new int[]{diffProgram, lumaProgram, warpProgram, medianProgram, statsProgram, shiftProgram, lumaShiftProgram, chooseProgram, stillProgram, stillSoftProgram, bestProgram, interpProgram, denseProgram}) if (program != 0) GLES31.glDeleteProgram(program);
        if (diffTexture != 0) GLES31.glDeleteTextures(1, new int[]{diffTexture}, 0);
        if (framebuffer != 0) GLES31.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
        diffProgram = lumaProgram = warpProgram = medianProgram = statsProgram = shiftProgram = lumaShiftProgram = chooseProgram = diffTexture = framebuffer = 0;
    }

    private static native int nativeInit();
    private static native int nativeExtrapolate(int older, int newer, int output, float scale);
    private static native int nativeEstimateMotion(int ref, int target, int output);
}

/** CPU decisions shared by the renderer and deterministic JVM tests; no GL context or native library. */
final class TideDecisions {
    static final int CELLS_X = 64, CELLS_Y = 36;
    static final int MOVING_PAIR_CELLS = 60;
    private static final int CHANGED_LEVEL = 24, MAX_CHANGED_CELLS = CELLS_X * CELLS_Y / 200, REFINE_PERCENT = 35;
    private static final int MAX_GAP_INTERVALS = 3;

    static final class Difference {
        int changed, error;

        void read(ByteBuffer pixels) {
            changed = error = 0;
            for (int i = 0; i < CELLS_X * CELLS_Y; i++) {
                if ((pixels.get(i * 4) & 0xFF) > CHANGED_LEVEL) changed++;
                error += pixels.get(i * 4 + 1) & 0xFF;
            }
        }
    }

    static boolean refinement(int changed, boolean lastWasRepeat, int lastPictureCells) {
        return !lastWasRepeat && changed > MAX_CHANGED_CELLS && lastPictureCells >= MOVING_PAIR_CELLS
                && changed * 100 < lastPictureCells * REFINE_PERCENT;
    }

    static boolean repeated(int changed, boolean refinement) {
        return changed <= MAX_CHANGED_CELLS || refinement;
    }

    /**
     * Shortens a pair's steps when its picture difference fell to under half of the previous pair's: motion that is stopping
     * (#172, S4). The difference follows texture as much as speed, so camera motion with a varying speed (stick, mouse) kept
     * crossing the earlier 70 % mark and its steps fell short, a snap at the game's rate. From the full way at half the previous
     * difference down to 60 % of the way when the picture stops changing.
     */
    static float damping(int error, int previousError) {
        return previousError > 0 && error * 2 < previousError ? .6f + .8f * error / previousError : 1f;
    }

    static boolean validPair(int frames, long interval, long period, long previousInterval) {
        return frames > 0 && interval > 0 && period > 0 && (previousInterval == 0 || interval <= previousInterval * MAX_GAP_INTERVALS);
    }

    /**
     * The game interval that plans the steps (#171): the smoothed one updated with the newest pair's [interval]. A 30 fps game
     * misses its frame now and then (a picture one stream frame late, 50 ms instead of 33 in a 60 fps stream, about once a second
     * in a PS5 capture), and arrival jitter is large against a 60 fps interval. An interval more than a quarter off the smoothed
     * one is such a late or early picture and is left out, so it does not plan the next game frames for 5 refreshes instead of 4
     * (uneven steps and gaps). Two such intervals in a row on the same side that agree with each other ([previousInterval], the
     * pair before) are the game's new rate (30 to 60, after a menu, the first pairs): the plan follows them at once.
     */
    static long smoothInterval(long smoothed, long interval, long previousInterval) {
        if (smoothed == 0) return interval;
        final int side = side(interval, smoothed);
        if (side == 0) return (smoothed * 3 + interval) / 4;
        return previousInterval > 0 && side(previousInterval, smoothed) == side && side(interval, previousInterval) == 0 ? interval : smoothed;
    }

    /** -1, 0 or 1: [interval] more than a quarter shorter than [reference], within a quarter of it, more than a quarter longer. */
    private static int side(long interval, long reference) {
        return interval * 4 > reference * 5 ? 1 : interval * 4 < reference * 3 ? -1 : 0;
    }

    static int refreshes(long interval, long period) {
        return Math.max(1, Math.round(interval / (float) period));
    }

    /**
     * Frames per game frame: the multiplier, capped by the refreshes the game frame spans, and lowered to the largest count that
     * spreads evenly over them when there is one above 1 (#172, S2): 3x of a 30 fps game on a 120 Hz panel would show its
     * frames at refreshes 0, 1, 3, a hold and a double jump every game frame, so it shows 2x (0, 2) instead.
     */
    static int steps(int refreshes, int multiplier) {
        int most = Math.min(refreshes, multiplier);
        for (int even = most; even > 1; even--) if (refreshes % even == 0) return even;
        return most;
    }

    static int offset(int nextStep, int refreshes, int steps) {
        return Math.round(nextStep * refreshes / (float) steps);
    }
}
