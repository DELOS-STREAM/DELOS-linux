package com.limelight.binding.video;

import android.opengl.GLES30;
import android.opengl.GLES31;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * DELOS Tide on fast camera motion (#171). The driver's motion search reaches about ±30 × ±25 luma px; a camera turning faster than
 * that gets vectors that are mostly wrong, and the warp bends the whole surroundings. On a pair the field itself shows as fast (mean
 * vector length or the share of vectors at the search's edge), this finds the camera's motion with its own search of 32 × 32 luma
 * px blocks over a reach of ±72 × ±56 luma px (1/8 size full search, refined at 1/4, 1/2 and the luma size), fits a robust
 * homography to it on the CPU (480 vectors), and lets each block keep, of the camera's motion, the search's local vector and its
 * own vector, the smoothest one that explains the block as well as the others (the "ladder"), then the vector median once more.
 *
 * The search samples 64 texels per block from 1/4 size on, its rows run in parallel, and the fast flag is read one pair late
 * (no wait for the GPU on slow pairs).
 *
 * <p>Tide bench, interpolation on the Odin's own fields (out/exp_fast_interp.md, 99 fast pairs of Returnal): gain over holding
 * 0.410 → 0.434 at τ 0.5 (0.519 → 0.578 at the skipped frame's true time); other pairs unchanged.
 */
final class TideCamera implements AutoCloseable {
    /** A pair is fast when its field's mean vector length reaches this (luma px) or this share of its vectors are at the search's edge. */
    static final float FAST_MEAN = 20f, FAST_CAP_SHARE = 0.15f;
    /** A vector at least this long on an axis is at the driver's search edge (luma px). */
    static final float CAP_X = 30f, CAP_Y = 25f;
    /** The search: blocks of 4 × 4 texels at 1/8 size (32 × 32 luma px), full search ±9 × ±7 texels there. */
    static final int BLOCK = 4, RANGE_X = 9, RANGE_Y = 7;
    /** A model moving any block farther than this (luma px) is degenerate: the next simpler model is taken. */
    static final double LIMIT_X = 100, LIMIT_Y = 80;
    /** Sampling strides of the search at 1/2 size and at the luma size (64 of a block's 256 and 1024 texels). */
    static final int SPARSE_HALF = 2, SPARSE_LUMA = 4;

    // The field's summed vector length, vectors at the search's edge and vectors, per tile of 8 × 8 blocks; then over the tiles
    private static final String STAT = "#version 310 es\n" +
            "precision highp float; uniform sampler2D field; uniform vec2 cap; out vec4 color;\n" +
            "void main(){ ivec2 size=textureSize(field,0); ivec2 o=ivec2(gl_FragCoord.xy)*8; vec3 s=vec3(0.0);\n" +
            " for(int y=0;y<8;y++) for(int x=0;x<8;x++){ ivec2 q=o+ivec2(x,y); if(q.x>=size.x || q.y>=size.y) continue;\n" +
            "  vec2 v=texelFetch(field,q,0).rg; s+=vec3(length(v),(abs(v.x)>=cap.x || abs(v.y)>=cap.y) ? 1.0 : 0.0,1.0); }\n" +
            " color=vec4(s,1.0); }";
    private static final String STAT_SUM = "#version 310 es\n" +
            "precision highp float; uniform sampler2D tiles; out vec4 color;\n" +
            "void main(){ ivec2 size=textureSize(tiles,0); vec3 s=vec3(0.0);\n" +
            " for(int y=0;y<size.y;y++) for(int x=0;x<size.x;x++) s+=texelFetch(tiles,ivec2(x,y),0).rgb; color=vec4(s,1.0); }";
    private static final String POOL = "#version 310 es\n" +
            "precision highp float; uniform sampler2D src; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy)*2;\n" +
            " color=vec4(0.25*(texelFetch(src,p,0).r+texelFetch(src,p+ivec2(1,0),0).r+texelFetch(src,p+ivec2(0,1),0).r\n" +
            "  +texelFetch(src,p+ivec2(1,1),0).r),0.0,0.0,1.0); }";
    // Per block of [blk] × [blk] texels of the newer level (sampled every [stride] texels) and one row dy of the search: the
    // integer offset within base ± range on that row with the least mean |newer(x) − older(x − v)| (×255), and on the first row
    // that of no motion; base is the coarser level's vector, doubled. The rows run in parallel; ROWS keeps each block's best
    private static final String SEARCH = "#version 310 es\n" +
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
    private static final String ROWS = "#version 310 es\n" +
            "precision highp float; uniform sampler2D rowsBest; uniform int rows; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy); vec4 first=texelFetch(rowsBest,ivec2(p.x,p.y*rows),0); vec4 best=first;\n" +
            " for(int r=1;r<rows;r++){ vec4 c=texelFetch(rowsBest,ivec2(p.x,p.y*rows+r),0); if(c.b<best.b) best=c; }\n" +
            " color=vec4(best.rg,best.b,first.a); }";
    // Per device block: the camera's motion (the homography), the search's local vector (median, bilinear) and the block's own
    // vector, each tested on the block as CHOOSE does; the camera's motion if it explains the block as well as the best, else the
    // local vector if it does, else the block's own
    private static final String LADDER = "#version 310 es\n" +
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

    private final int lumaWidth, lumaHeight, motionWidth, motionHeight, blockX, blockY, gridWidth, gridHeight;
    private final int[] levelWidth = new int[3], levelHeight = new int[3];
    // The pyramids at 1/2, 1/4, 1/8 of the luma size (older, newer), the search's levels, its median, the ladder and the result
    private final int[] older = new int[3], newer = new int[3];
    private final int[] search = new int[4];
    private int statTiles, statTexture, rowsTexture, localTexture, ladderTexture, output, framebuffer;
    private int statProgram, statSumProgram, poolProgram, searchProgram, rowsProgram, ladderProgram, medianProgram;
    private final FloatBuffer statPixel = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final int tilesWidth, tilesHeight;
    private final FloatBuffer vectors;
    private final double[] vx, vy, px, py, weight;
    private final float[] matrix = new float[9];
    private long pairs, fastPairs;
    private boolean statPending;

    TideCamera(int lumaWidth, int lumaHeight, int motionWidth, int motionHeight, int blockX, int blockY) {
        this.lumaWidth = lumaWidth;
        this.lumaHeight = lumaHeight;
        this.motionWidth = motionWidth;
        this.motionHeight = motionHeight;
        this.blockX = blockX;
        this.blockY = blockY;
        tilesWidth = (motionWidth + 7) / 8;
        tilesHeight = (motionHeight + 7) / 8;
        int w = lumaWidth, h = lumaHeight;
        for (int k = 0; k < 3; k++) {
            w /= 2;
            h /= 2;
            levelWidth[k] = w;
            levelHeight[k] = h;
        }
        gridWidth = levelWidth[2] / BLOCK;
        gridHeight = levelHeight[2] / BLOCK;
        int n = gridWidth * gridHeight;
        vectors = ByteBuffer.allocateDirect(n * 16).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vx = new double[n];
        vy = new double[n];
        px = new double[n];
        py = new double[n];
        weight = new double[n];
        final int span = BLOCK * 8;
        for (int j = 0; j < gridHeight; j++) for (int i = 0; i < gridWidth; i++) {
            px[j * gridWidth + i] = (i + .5) * span;
            py[j * gridWidth + i] = (j + .5) * span;
        }
    }

    /** Whether the luma size leaves a search grid worth fitting a camera to. */
    boolean usable() { return gridWidth >= 4 && gridHeight >= 3; }

    /** The field the ladder made (valid after [draw] returned true). */
    int field() { return output; }

    /** A new start (a stream reset): the next pair does not take the previous one's statistics. */
    void forget() { statPending = false; }

    long pairs() { return pairs; }

    long fastPairs() { return fastPairs; }

    /**
     * On a fast pair (by the previous pair's field), the ladder's field from the warp's [field] into [field()] and true; false on
     * any other pair (nothing drawn but the statistics of [field] for the next pair). [olderLuma], [newerLuma]: the pair's luma; [signX], [signY]: the vectors' orientation.
     */
    boolean draw(int field, int olderLuma, int newerLuma, float signX, float signY, String fullscreen, String median) {
        if (statProgram == 0) allocate(fullscreen, median);
        pairs++;
        // The previous pair's statistics decide (read a pair later, when the GPU is long done with them: no wait); a fast turn
        // lasts many pairs, so only its first pair goes without the search
        boolean fast = false;
        if (statPending) {
            bind(statTexture, 1, 1);
            statPixel.clear();
            GLES31.glReadPixels(0, 0, 1, 1, GLES31.GL_RGBA, GLES31.GL_FLOAT, statPixel);
            final float count = Math.max(1f, statPixel.get(2)), mean = statPixel.get(0) / count, capShare = statPixel.get(1) / count;
            fast = mean >= FAST_MEAN || capShare >= FAST_CAP_SHARE;
        }
        bind(statTiles, tilesWidth, tilesHeight);
        GLES31.glUseProgram(statProgram);
        Tide.sampler(statProgram, 0, "field", field);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(statProgram, "cap"), CAP_X, CAP_Y);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        bind(statTexture, 1, 1);
        GLES31.glUseProgram(statSumProgram);
        Tide.sampler(statSumProgram, 0, "tiles", statTiles);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        statPending = true;
        if (!fast) return false;
        fastPairs++;
        // The pyramids
        GLES31.glUseProgram(poolProgram);
        for (int k = 0; k < 3; k++) {
            pool(k == 0 ? olderLuma : older[k - 1], older[k], k);
            pool(k == 0 ? newerLuma : newer[k - 1], newer[k], k);
        }
        // The search: full at 1/8, then ±2 at 1/4 and 1/2, ±1 at the luma size (64 samples per block from 1/4 on)
        search(older[2], newer[2], 0, BLOCK, 1, RANGE_X, RANGE_Y, search[0]);
        search(older[1], newer[1], search[0], BLOCK * 2, 1, 2, 2, search[1]);
        search(older[0], newer[0], search[1], BLOCK * 4, SPARSE_HALF, 2, 2, search[2]);
        search(olderLuma, newerLuma, search[2], BLOCK * 8, SPARSE_LUMA, 1, 1, search[3]);
        vectors.clear();
        GLES31.glReadPixels(0, 0, gridWidth, gridHeight, GLES31.GL_RGBA, GLES31.GL_FLOAT, vectors);
        for (int i = 0; i < vx.length; i++) {
            vx[i] = vectors.get(i * 4);
            vy[i] = vectors.get(i * 4 + 1);
            final double best = vectors.get(i * 4 + 2), zero = vectors.get(i * 4 + 3);
            weight[i] = Math.max(0, zero - best) / (zero + 1);
        }
        final double[] h = fitCamera(vx, vy, px, py, weight, lumaWidth, lumaHeight);
        // Column-major: q = H (px, py, 1)
        matrix[0] = (float) h[0]; matrix[3] = (float) h[1]; matrix[6] = (float) h[2];
        matrix[1] = (float) h[3]; matrix[4] = (float) h[4]; matrix[7] = (float) h[5];
        matrix[2] = (float) h[6]; matrix[5] = (float) h[7]; matrix[8] = 1f;
        // The search's local vectors through the vector median
        bind(localTexture, gridWidth, gridHeight);
        GLES31.glUseProgram(medianProgram);
        Tide.sampler(medianProgram, 0, "motion", search[3]);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        // The ladder, then the median once more
        bind(ladderTexture, motionWidth, motionHeight);
        GLES31.glUseProgram(ladderProgram);
        Tide.sampler(ladderProgram, 0, "own", field);
        Tide.sampler(ladderProgram, 1, "local", localTexture);
        Tide.sampler(ladderProgram, 2, "older", olderLuma);
        Tide.sampler(ladderProgram, 3, "newer", newerLuma);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(ladderProgram, "block"), blockX / (float) lumaWidth, blockY / (float) lumaHeight);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(ladderProgram, "scale"), signX / lumaWidth, signY / lumaHeight);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(ladderProgram, "sgn"), signX, signY);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(ladderProgram, "blockPx"), blockX, blockY);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(ladderProgram, "span"), gridWidth * BLOCK * 8f, gridHeight * BLOCK * 8f);
        GLES31.glUniform2f(GLES31.glGetUniformLocation(ladderProgram, "lumaSize"), lumaWidth, lumaHeight);
        GLES31.glUniformMatrix3fv(GLES31.glGetUniformLocation(ladderProgram, "camera"), 1, false, matrix, 0);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        bind(output, motionWidth, motionHeight);
        GLES31.glUseProgram(medianProgram);
        Tide.sampler(medianProgram, 0, "motion", ladderTexture);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        return true;
    }

    private void pool(int source, int target, int level) {
        bind(target, levelWidth[level], levelHeight[level]);
        Tide.sampler(poolProgram, 0, "src", source);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void search(int olderLevel, int newerLevel, int base, int blk, int stride, int rangeX, int rangeY, int target) {
        final int rows = 2 * rangeY + 1;
        bind(rowsTexture, gridWidth, gridHeight * rows);
        GLES31.glUseProgram(searchProgram);
        Tide.sampler(searchProgram, 0, "older", olderLevel);
        Tide.sampler(searchProgram, 1, "newer", newerLevel);
        Tide.sampler(searchProgram, 2, "base", base != 0 ? base : search[3]); // unused then; never the target
        GLES31.glUniform1i(GLES31.glGetUniformLocation(searchProgram, "blk"), blk);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(searchProgram, "stride"), stride);
        GLES31.glUniform2i(GLES31.glGetUniformLocation(searchProgram, "range"), rangeX, rangeY);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(searchProgram, "useBase"), base != 0 ? 1 : 0);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        bind(target, gridWidth, gridHeight);
        GLES31.glUseProgram(rowsProgram);
        Tide.sampler(rowsProgram, 0, "rowsBest", rowsTexture);
        GLES31.glUniform1i(GLES31.glGetUniformLocation(rowsProgram, "rows"), rows);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void bind(int texture, int w, int h) {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, texture, 0);
        GLES31.glViewport(0, 0, w, h);
    }

    private void allocate(String fullscreen, String median) {
        int[] id = new int[1];
        GLES31.glGenFramebuffers(1, id, 0);
        framebuffer = id[0];
        statTiles = texture(GLES30.GL_RGBA32F, tilesWidth, tilesHeight, false);
        statTexture = texture(GLES30.GL_RGBA32F, 1, 1, false);
        rowsTexture = texture(GLES30.GL_RGBA32F, gridWidth, gridHeight * (2 * RANGE_Y + 1), false);
        for (int k = 0; k < 3; k++) {
            older[k] = texture(GLES30.GL_R16F, levelWidth[k], levelHeight[k], false);
            newer[k] = texture(GLES30.GL_R16F, levelWidth[k], levelHeight[k], false);
        }
        for (int k = 0; k < search.length; k++) search[k] = texture(GLES30.GL_RGBA32F, gridWidth, gridHeight, false);
        localTexture = texture(GLES30.GL_RGBA16F, gridWidth, gridHeight, true);
        ladderTexture = texture(GLES30.GL_RGBA16F, motionWidth, motionHeight, false);
        output = texture(GLES30.GL_RGBA16F, motionWidth, motionHeight, true);
        statProgram = DelosOutput.program(fullscreen, STAT);
        statSumProgram = DelosOutput.program(fullscreen, STAT_SUM);
        rowsProgram = DelosOutput.program(fullscreen, ROWS);
        poolProgram = DelosOutput.program(fullscreen, POOL);
        searchProgram = DelosOutput.program(fullscreen, SEARCH);
        ladderProgram = DelosOutput.program(fullscreen, LADDER);
        medianProgram = DelosOutput.program(fullscreen, median);
    }

    private static int texture(int format, int w, int h, boolean linear) {
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, id[0]);
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, format, w, h);
        final int filter = linear ? GLES31.GL_LINEAR : GLES31.GL_NEAREST;
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, filter);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, filter);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        return id[0];
    }

    @Override
    public void close() {
        int[] textures = {statTiles, rowsTexture, statTexture, older[0], older[1], older[2], newer[0], newer[1], newer[2], search[0], search[1], search[2],
                search[3], localTexture, ladderTexture, output};
        if (statTexture != 0) GLES31.glDeleteTextures(textures.length, textures, 0);
        for (int program : new int[]{statProgram, statSumProgram, poolProgram, searchProgram, rowsProgram, ladderProgram, medianProgram}) if (program != 0) GLES31.glDeleteProgram(program);
        if (framebuffer != 0) GLES31.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
        statTexture = statProgram = framebuffer = 0;
    }

    // ---- The robust camera fit (CPU) ----

    /**
     * A robust homography fit to vectors ([vx], [vy], luma px, newer(x) ≈ older(x − v)) at points ([x], [y], luma px) with prior
     * weights [w]: started from the weighted median vector, IRLS with Cauchy weights on the vector residual (σ 16, 8, 4, then 2
     * until it settles), on coordinates normalised to the luma width; points without weight are left out. Falls back to an
     * affine, a similarity and a translation model when a fit would move a block farther than the search can reach (few
     * informative blocks, a scene cut). Returned as a homography in normalised coordinates, h0..h7: q = ((h0 p.x + h1 p.y + h2),
     * (h3 p.x + h4 p.y + h5)) / (h6 p.x + h7 p.y + 1), and the motion at p is (p − q) · lw / 2 luma px.
     */
    static double[] fitCamera(double[] vx, double[] vy, double[] x, double[] y, double[] w, double lw, double lh) {
        // The informative points only, in normalised coordinates
        int n = 0;
        for (double weight : w) if (weight > 0) n++;
        final double s = lw / 2;
        final double[] px = new double[n], py = new double[n], ux = new double[n], uy = new double[n], w0 = new double[n];
        for (int i = 0, k = 0; i < w.length; i++) {
            if (!(w[i] > 0)) continue;
            px[k] = (x[i] - lw / 2) / s;
            py[k] = (y[i] - lh / 2) / s;
            ux[k] = vx[i];
            uy[k] = vy[i];
            w0[k] = w[i];
            k++;
        }
        final double[] start = translation(weightedMedian(ux, w0), weightedMedian(uy, w0), s);
        if (n == 0) return start;
        for (char kind : new char[]{'H', 'A', 'S'}) {
            double[] h = fit(ux, uy, px, py, w0, s, kind, start);
            if (h != null && withinReach(h, x, y, lw, lh)) return h;
        }
        double[] h = fit(ux, uy, px, py, w0, s, 'T', start);
        return h != null ? h : start;
    }

    /** The motion at ([x], [y]) luma px under the homography [h] (fitCamera's form), into [out] (luma px). */
    static void motion(double[] h, double x, double y, double lw, double lh, double[] out) {
        final double s = lw / 2, px = (x - lw / 2) / s, py = (y - lh / 2) / s;
        final double d = h[6] * px + h[7] * py + 1;
        out[0] = (px - (h[0] * px + h[1] * py + h[2]) / d) * s;
        out[1] = (py - (h[3] * px + h[4] * py + h[5]) / d) * s;
    }

    private static boolean withinReach(double[] h, double[] x, double[] y, double lw, double lh) {
        final double[] v = new double[2];
        for (int i = 0; i < x.length; i++) {
            motion(h, x[i], y[i], lw, lh, v);
            if (!(Math.abs(v[0]) <= LIMIT_X && Math.abs(v[1]) <= LIMIT_Y)) return false;
        }
        return true;
    }

    private static final double[] SIGMAS = {16, 8, 4, 2, 2, 2, 2};
    // Each kind's unknowns in each axis's row: v.x / q.x rows first, then v.y / q.y rows
    private static final int[][] H_COLUMNS = {{0, 1, 2, 6, 7}, {3, 4, 5, 6, 7}}, A_COLUMNS = {{0, 2, 3}, {1, 4, 5}}, S_COLUMNS = {{0, 2, 3}, {1, 2, 3}};

    /**
     * One model kind ('T', 'S', 'A', 'H') fitted by IRLS from [start], as a homography; null when a solve fails. Points in
     * normalised coordinates ([px], [py]) with vectors ([vx], [vy]) and prior weights [w0]; [s] the normalisation (lw / 2).
     */
    private static double[] fit(double[] vx, double[] vy, double[] px, double[] py, double[] w0, double s, char kind, double[] start) {
        final int n = vx.length;
        final int m = kind == 'T' ? 2 : kind == 'S' ? 4 : kind == 'A' ? 6 : 8;
        final int[][] columns = kind == 'H' ? H_COLUMNS : kind == 'A' ? A_COLUMNS : S_COLUMNS;
        final int width = kind == 'H' ? 5 : 3;
        // The rows do not change between the steps (only the weights do): their values and targets, once
        double[] rows = null, targets = null;
        if (kind != 'T') {
            rows = new double[n * 2 * width];
            targets = new double[n * 2];
            for (int i = 0; i < n; i++) {
                final double a = px[i], b = py[i];
                final int r = i * 2 * width;
                if (kind == 'H') {
                    // q = p − v / s: h0 a + h1 b + h2 − h6 a q.x − h7 b q.x = q.x, and the same for q.y
                    final double qx = a - vx[i] / s, qy = b - vy[i] / s;
                    rows[r] = a; rows[r + 1] = b; rows[r + 2] = 1; rows[r + 3] = -a * qx; rows[r + 4] = -b * qx;
                    rows[r + 5] = a; rows[r + 6] = b; rows[r + 7] = 1; rows[r + 8] = -a * qy; rows[r + 9] = -b * qy;
                    targets[i * 2] = qx;
                    targets[i * 2 + 1] = qy;
                } else if (kind == 'S') {
                    // v.x = t0 + t2 a − t3 b, v.y = t1 + t2 b + t3 a
                    rows[r] = 1; rows[r + 1] = a; rows[r + 2] = -b;
                    rows[r + 3] = 1; rows[r + 4] = b; rows[r + 5] = a;
                    targets[i * 2] = vx[i];
                    targets[i * 2 + 1] = vy[i];
                } else {
                    // v.x = t0 + t2 a + t3 b, v.y = t1 + t4 a + t5 b
                    rows[r] = 1; rows[r + 1] = a; rows[r + 2] = b;
                    rows[r + 3] = 1; rows[r + 4] = a; rows[r + 5] = b;
                    targets[i * 2] = vx[i];
                    targets[i * 2 + 1] = vy[i];
                }
            }
        }
        final double[][] ata = new double[m][m];
        final double[] atb = new double[m];
        double[] h = start;
        for (double sigma : SIGMAS) {
            for (double[] row : ata) java.util.Arrays.fill(row, 0);
            java.util.Arrays.fill(atb, 0);
            double total = 0, sx = 0, sy = 0;
            for (int i = 0; i < n; i++) {
                // The current model's motion at the point and the Cauchy weight of the residual
                final double a = px[i], b = py[i], d = h[6] * a + h[7] * b + 1;
                final double ex = vx[i] - (a - (h[0] * a + h[1] * b + h[2]) / d) * s, ey = vy[i] - (b - (h[3] * a + h[4] * b + h[5]) / d) * s;
                final double weight = w0[i] / (1 + (ex * ex + ey * ey) / (sigma * sigma));
                total += weight;
                if (kind == 'T') { sx += weight * vx[i]; sy += weight * vy[i]; continue; }
                for (int axis = 0; axis < 2; axis++) {
                    final int r = (i * 2 + axis) * width;
                    final int[] cols = columns[axis];
                    final double target = targets[i * 2 + axis];
                    for (int u = 0; u < width; u++) {
                        final double wu = weight * rows[r + u];
                        atb[cols[u]] += wu * target;
                        for (int k = u; k < width; k++) ata[cols[u]][cols[k]] += wu * rows[r + k];
                    }
                }
            }
            if (total < 1e-6) break;
            if (kind == 'T') { h = translation(sx / total, sy / total, s); continue; }
            // The upper triangle was summed (columns ascend within a row): mirror it
            for (int r = 0; r < m; r++) {
                for (int c = 0; c < r; c++) ata[r][c] = ata[c][r];
                ata[r][r] += 1e-9;
            }
            final double[] t = gauss(ata, atb.clone());
            if (t == null) return null;
            final double[] next = kind == 'H' ? t : affine(t, s, kind);
            double change = 0;
            for (int k = 0; k < 8; k++) change = Math.max(change, Math.abs(next[k] - h[k]));
            h = next;
            // Settled at the last σ: the remaining steps would not move it (about 0.01 luma px at the corners)
            if (sigma == 2 && change * s < 0.01) break;
        }
        return h;
    }

    private static double[] translation(double tx, double ty, double s) {
        return new double[]{1, 0, -tx / s, 0, 1, -ty / s, 0, 0};
    }

    /** A similarity or affine model's v = a0 + B p (luma px) as a homography: q = p − v / s. */
    private static double[] affine(double[] t, double s, char kind) {
        final double a0 = t[0], a1 = t[1], b00, b01, b10, b11;
        if (kind == 'S') { b00 = t[2]; b01 = -t[3]; b10 = t[3]; b11 = t[2]; }
        else { b00 = t[2]; b01 = t[3]; b10 = t[4]; b11 = t[5]; }
        return new double[]{1 - b00 / s, -b01 / s, -a0 / s, -b10 / s, 1 - b11 / s, -a1 / s, 0, 0};
    }

    /** Gaussian elimination with partial pivoting (in place); null when singular. */
    private static double[] gauss(double[][] a, double[] b) {
        final int m = b.length;
        for (int c = 0; c < m; c++) {
            int pivot = c;
            for (int r = c + 1; r < m; r++) if (Math.abs(a[r][c]) > Math.abs(a[pivot][c])) pivot = r;
            if (Math.abs(a[pivot][c]) < 1e-12) return null;
            double[] tr = a[c]; a[c] = a[pivot]; a[pivot] = tr;
            double tb = b[c]; b[c] = b[pivot]; b[pivot] = tb;
            for (int r = c + 1; r < m; r++) {
                final double f = a[r][c] / a[c][c];
                if (f == 0) continue;
                for (int k = c; k < m; k++) a[r][k] -= f * a[c][k];
                b[r] -= f * b[c];
            }
        }
        final double[] x = new double[m];
        for (int r = m - 1; r >= 0; r--) {
            double sum = b[r];
            for (int k = r + 1; k < m; k++) sum -= a[r][k] * x[k];
            x[r] = sum / a[r][r];
        }
        return x;
    }

    /** The weighted median (robust to half the vectors being wrong), to a quarter luma px; 0 without weight. */
    private static double weightedMedian(double[] values, double[] w) {
        final int bins = 1025;
        final double[] histogram = new double[bins];
        double total = 0;
        for (int i = 0; i < values.length; i++) {
            final int bin = (int) Math.max(0, Math.min(bins - 1, Math.round(values[i] * 4) + bins / 2));
            histogram[bin] += w[i];
            total += w[i];
        }
        if (total <= 0) return 0;
        double sum = 0;
        for (int bin = 0; bin < bins; bin++) {
            sum += histogram[bin];
            if (sum >= total / 2) return (bin - bins / 2) / 4.0;
        }
        return 0;
    }
}
