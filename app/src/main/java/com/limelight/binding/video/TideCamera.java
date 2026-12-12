package com.limelight.binding.video;

import android.opengl.GLES30;
import android.opengl.GLES31;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static com.limelight.binding.video.TideCameraFit.*;
import static com.limelight.binding.video.TideShaders.*;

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
        final double[] h = TideCameraFit.fitCamera(vx, vy, px, py, weight, lumaWidth, lumaHeight);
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
}
