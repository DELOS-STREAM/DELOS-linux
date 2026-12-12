package com.limelight.binding.video;

import android.opengl.GLES30;
import android.opengl.GLES31;

import static com.limelight.binding.video.TideFlow.LEVELS;

/**
 * DELOS Tide's own motion on a GPU without the driver's motion estimation ([TideFlow], docs/FRAME_GENERATION.md "Own motion"):
 * the luma pyramids and the flow between a pair as GL passes. Per picture of the pair [build] blurs the luma into level 0 and
 * halves it three times; per estimate [estimate] runs the flow from the coarsest level to level 0, the block field. DELOS for
 * Linux draws the same passes (LinuxTideMotion). GL thread only, with its context current.
 */
final class TideMotion implements AutoCloseable {
    final int width, height, motionWidth, motionHeight;
    private final int[] id = new int[1];
    private final int framebuffer, blurProgram, levelProgram, flowProgram;
    private final int flowCurrent, flowPrevious, flowCoarse, flowCoarsest, flowLevelSize;
    // The flow per level of an estimate above level 0 (which goes into the caller's field), and a texture for the coarsest level's
    // unused coarse sampler
    private final int[] levels = new int[LEVELS - 1];
    private final int unused;

    /** A luma pyramid: [LEVELS] textures, level 0 at the luma size. */
    final class Pyramid implements AutoCloseable {
        final int[] textures = new int[LEVELS];

        private Pyramid() {
            for (int level = 0; level < LEVELS; level++)
                textures[level] = texture(GLES30.GL_R8, TideFlow.levelSize(width, level), TideFlow.levelSize(height, level), true);
        }

        @Override public void close() { GLES31.glDeleteTextures(LEVELS, textures, 0); }
    }

    /** The passes for a luma of [width] × [height] (whole blocks); an IllegalStateException where a shader cannot run. */
    TideMotion(int width, int height) {
        this.width = width;
        this.height = height;
        motionWidth = width / TideFlow.BLOCK;
        motionHeight = height / TideFlow.BLOCK;
        GLES31.glGenFramebuffers(1, id, 0);
        framebuffer = id[0];
        int blur = 0, level = 0, flow = 0;
        try {
            blur = DelosOutput.program(TideShaders.FULLSCREEN, TideShaders.MOTION_BLUR);
            level = DelosOutput.program(TideShaders.FULLSCREEN, TideShaders.MOTION_LEVEL);
            flow = DelosOutput.program(TideShaders.FULLSCREEN, TideShaders.MOTION_FLOW);
        } catch (RuntimeException e) {
            for (int p : new int[]{blur, level, flow}) if (p != 0) GLES31.glDeleteProgram(p);
            GLES31.glDeleteFramebuffers(1, id, 0);
            throw e;
        }
        blurProgram = blur;
        levelProgram = level;
        flowProgram = flow;
        flowCurrent = GLES31.glGetUniformLocation(flowProgram, "current");
        flowPrevious = GLES31.glGetUniformLocation(flowProgram, "previous");
        flowCoarse = GLES31.glGetUniformLocation(flowProgram, "coarse");
        flowCoarsest = GLES31.glGetUniformLocation(flowProgram, "coarsest");
        flowLevelSize = GLES31.glGetUniformLocation(flowProgram, "levelSize");
        for (int l = 1; l < LEVELS; l++)
            levels[l - 1] = texture(GLES30.GL_RGBA16F, TideFlow.cells(TideFlow.levelSize(width, l)), TideFlow.cells(TideFlow.levelSize(height, l)), true);
        unused = texture(GLES30.GL_RGBA16F, 1, 1, false);
    }

    Pyramid pyramid() { return new Pyramid(); }

    /** [sharp] (the LUMA pass's luma at the luma size) blurred into [into]'s level 0, then its means into the coarser levels. */
    void build(int sharp, Pyramid into) {
        bind(into.textures[0], width, height);
        GLES31.glUseProgram(blurProgram);
        unit(0, GLES31.glGetUniformLocation(blurProgram, "sharp"), sharp);
        draw();
        GLES31.glUseProgram(levelProgram);
        final int finer = GLES31.glGetUniformLocation(levelProgram, "finer");
        for (int level = 1; level < LEVELS; level++) {
            bind(into.textures[level], TideFlow.levelSize(width, level), TideFlow.levelSize(height, level));
            unit(0, finer, into.textures[level - 1]);
            draw();
        }
    }

    /** The flow from [newer] back to [older] (pyramids), level 0 into [field] ([motionWidth] × [motionHeight], RGBA16F). */
    void estimate(Pyramid newer, Pyramid older, int field) {
        GLES31.glUseProgram(flowProgram);
        for (int level = LEVELS - 1; level >= 0; level--) {
            final int w = TideFlow.levelSize(width, level), h = TideFlow.levelSize(height, level);
            bind(level == 0 ? field : levels[level - 1], TideFlow.cells(w), TideFlow.cells(h));
            GLES31.glUniform1i(flowCoarsest, level == LEVELS - 1 ? 1 : 0);
            GLES31.glUniform2i(flowLevelSize, w, h);
            unit(0, flowCurrent, newer.textures[level]);
            unit(1, flowPrevious, older.textures[level]);
            unit(2, flowCoarse, level == LEVELS - 1 ? unused : levels[level]);
            draw();
        }
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
    }

    @Override
    public void close() {
        GLES31.glDeleteTextures(LEVELS - 1, levels, 0);
        GLES31.glDeleteTextures(1, new int[]{unused}, 0);
        for (int p : new int[]{blurProgram, levelProgram, flowProgram}) GLES31.glDeleteProgram(p);
        GLES31.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
    }

    private void bind(int texture, int w, int h) {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, texture, 0);
        GLES31.glViewport(0, 0, w, h);
    }

    private static void unit(int unit, int location, int texture) {
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0 + unit);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, texture);
        GLES31.glUniform1i(location, unit);
    }

    private static void draw() { GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4); }

    private int texture(int format, int w, int h, boolean linear) {
        GLES31.glGenTextures(1, id, 0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, id[0]);
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, format, Math.max(1, w), Math.max(1, h));
        final int filter = linear ? GLES31.GL_LINEAR : GLES31.GL_NEAREST;
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, filter);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, filter);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        return id[0];
    }
}
