package com.limelight.binding.video;

import android.opengl.GLES30;
import android.opengl.GLES31;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static com.limelight.binding.video.TideDecisions.CELLS_X;
import static com.limelight.binding.video.TideDecisions.CELLS_Y;

/**
 * How much a picture changed: DELOS Tide's repeat test and orientation check, and DELOS Pearl's test before it shows a
 * near-empty frame's previous picture again (#116). Two pictures are compared on a {@link TideDecisions#CELLS_X} ×
 * {@link TideDecisions#CELLS_Y} grid of cells of 4 × 4 samples each ({@link TideShaders#DIFF}), drawn on the GPU and read
 * back (about 9 KB, one short wait); the result is in {@link #difference}. For a stream of decoded frames only each
 * frame's grid of samples is kept ({@link #sample}): the newest one and a reference. GL thread only, with its context
 * current.
 */
final class PictureChange implements AutoCloseable {
    // Each sample at its texel centre in a CELLS_X·4 × CELLS_Y·4 picture: what DIFF reads of a full picture
    private static final String SAMPLES = "#version 310 es\nprecision highp float; uniform sampler2D src; out vec4 color;\n" +
            "void main(){ color=vec4(texture(src,gl_FragCoord.xy/vec2(" + CELLS_X * 4 + ".0," + CELLS_Y * 4 + ".0)).rgb,1.0); }";

    /** The latest comparison. */
    final TideDecisions.Difference difference = new TideDecisions.Difference();
    private final ByteBuffer pixels = ByteBuffer.allocateDirect(CELLS_X * CELLS_Y * 4).order(ByteOrder.nativeOrder());
    private final int[] samples = new int[2];
    private int framebuffer, sampleProgram, diffProgram, diffTexture;
    // The slot of the reference frame's samples and of the newest frame's (-1: none)
    private int kept = -1, newest = -1;

    /**
     * Draws the grid of samples of a decoded frame in {@code source} (any size) as the newest frame. True when a
     * reference frame is kept to {@link #compareNewest} it with.
     */
    boolean sample(int source) {
        if (samples[0] == 0) {
            sampleProgram = DelosOutput.program(TideShaders.FULLSCREEN, SAMPLES);
            samples[0] = texture(GLES30.GL_RGBA16F, CELLS_X * 4, CELLS_Y * 4);
            samples[1] = texture(GLES30.GL_RGBA16F, CELLS_X * 4, CELLS_Y * 4);
        }
        newest = kept == 0 ? 1 : 0;
        bindTarget(samples[newest], CELLS_X * 4, CELLS_Y * 4);
        GLES31.glUseProgram(sampleProgram);
        Tide.sampler(sampleProgram, 0, "src", source);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        return kept >= 0;
    }

    /** Compares the newest frame's samples with the reference's into {@link #difference}. */
    void compareNewest() { compare(samples[newest], samples[kept]); }

    /** The newest frame becomes the reference. */
    void keepNewest() { kept = newest; }

    /** Forgets the reference: the next frame starts over. */
    void forget() { kept = newest = -1; }

    /** Compares the pictures {@code a} and {@code b} (any sizes, read at the grid's sample positions) into {@link #difference}. */
    void compare(int a, int b) {
        if (diffProgram == 0) {
            diffProgram = DelosOutput.program(TideShaders.FULLSCREEN, TideShaders.DIFF);
            diffTexture = texture(GLES31.GL_RGBA8, CELLS_X, CELLS_Y);
        }
        bindTarget(diffTexture, CELLS_X, CELLS_Y);
        GLES31.glUseProgram(diffProgram);
        Tide.sampler(diffProgram, 0, "a", a);
        Tide.sampler(diffProgram, 1, "b", b);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        pixels.clear();
        GLES31.glReadPixels(0, 0, CELLS_X, CELLS_Y, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, pixels);
        difference.read(pixels);
    }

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

    @Override
    public void close() {
        for (int program : new int[]{sampleProgram, diffProgram}) if (program != 0) GLES31.glDeleteProgram(program);
        if (diffTexture != 0) GLES31.glDeleteTextures(1, new int[]{diffTexture}, 0);
        if (samples[0] != 0) GLES31.glDeleteTextures(2, samples, 0);
        if (framebuffer != 0) GLES31.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
        sampleProgram = diffProgram = diffTexture = framebuffer = 0;
        samples[0] = samples[1] = 0;
        forget();
    }
}
