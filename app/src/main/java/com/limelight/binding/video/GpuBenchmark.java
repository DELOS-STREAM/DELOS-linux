package com.limelight.binding.video;

import android.content.Context;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES31;

import com.limelight.LimeLog;
import com.limelight.preferences.PearlNet;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * The short GPU benchmark behind {@link GpuFit} (owner, 2026-12-13): DELOS Pearl's and DELOS Tide's real passes on moving synthetic
 * pictures, headless in a context of its own, at one {@link GpuFit.Size}; a few hundred milliseconds on the calling thread. Each
 * time is the median wall time with the GPU drained around it (glFinish), as the debug instrumentations PearlGpuInstrumentation and
 * TideTimingInstrumentation measure: Pearl's picture from the stream to its internal size with every step on, Tide's first frame of
 * a pair (motion estimation and its frame) and a further interpolated step at the display's size, and the presentation's pass to
 * the display.
 */
public final class GpuBenchmark {
    private static final int WARMUP = 4, PEARL_FRAMES = 12, TIDE_PAIRS = 10, PRESENT_FRAMES = 12;
    private static final String VERTEX = "#version 310 es\nlayout(location=0) out highp vec4 uv;\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); uv=vec4(p,0,0); }";
    private static final String COPY = "#version 310 es\nprecision highp float; uniform sampler2D src;\n" +
            "layout(location=0) in highp vec4 uv; out vec4 color; void main(){ color=texture(src,uv.xy); }";

    private GpuBenchmark() {}

    /** The cost at [size], or null when the benchmark could not run (no GL ES 3.1 context, a pass failed). */
    public static GpuFit.Cost run(Context context, GpuFit.Size size) {
        EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        EGLContext egl = EGL14.EGL_NO_CONTEXT;
        EGLSurface surface = EGL14.EGL_NO_SURFACE;
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (!EGL14.eglInitialize(display, new int[2], 0, new int[2], 0)) return null;
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            if (!EGL14.eglChooseConfig(display, new int[]{EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_NONE}, 0, configs, 0, 1, count, 0) || count[0] == 0) return null;
            egl = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
            surface = EGL14.eglCreatePbufferSurface(display, configs[0], new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            if (!EGL14.eglMakeCurrent(display, surface, surface, egl)) return null;
            long start = System.nanoTime();
            GpuFit.Cost cost = measure(context, size);
            LimeLog.info("GPU benchmark " + size.key() + " on " + GLES31.glGetString(GLES31.GL_RENDERER) + ": " + cost + " in "
                    + (System.nanoTime() - start) / 1_000_000 + " ms");
            return cost;
        } catch (Exception | LinkageError e) {
            LimeLog.warning("GPU benchmark " + size.key() + " failed: " + e);
            return null;
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
                if (egl != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, egl);
                EGL14.eglReleaseThread();
            }
        }
    }

    private static GpuFit.Cost measure(Context context, GpuFit.Size size) throws Exception {
        final int format = size.tenBit ? GLES31.GL_RGBA16F : GLES31.GL_RGBA8;
        int[] stream = {picture(size.streamWidth, size.streamHeight, 0), picture(size.streamWidth, size.streamHeight, 24)};
        int[] shown = {picture(size.outputWidth, size.outputHeight, 0), picture(size.outputWidth, size.outputHeight, 16),
                picture(size.outputWidth, size.outputHeight, 32)};
        int internal = target(format, size.internalWidth, size.internalHeight);
        int output = target(format, size.outputWidth, size.outputHeight);
        int[] fb = new int[2];
        GLES31.glGenFramebuffers(2, fb, 0);
        attach(fb[0], internal);
        attach(fb[1], output);
        int copy = DelosOutput.program(VERTEX, COPY);
        try {
            float pearlMs = pearl(context, size, stream, fb[0]);
            float[] tide = tide(size, shown);
            float presentMs = present(copy, fb[1], size.outputWidth, size.outputHeight, shown[0]);
            if (GLES31.glGetError() != GLES31.GL_NO_ERROR) throw new IllegalStateException("GL error");
            return new GpuFit.Cost(pearlMs, tide[0], tide[1], presentMs);
        } finally {
            GLES31.glDeleteProgram(copy);
            GLES31.glDeleteFramebuffers(2, fb, 0);
            GLES31.glDeleteTextures(2, new int[]{internal, output}, 0);
            GLES31.glDeleteTextures(stream.length, stream, 0);
            GLES31.glDeleteTextures(shown.length, shown, 0);
        }
    }

    /** Pearl's picture with every step on (the carry of a stream with Tide, QP 28), the pictures alternating. */
    private static float pearl(Context context, GpuFit.Size size, int[] stream, int framebuffer) throws Exception {
        Pearl pearl = new Pearl(context, size.tenBit, PearlNet.DEFAULT);
        Pearl.Frame steps = new Pearl.Frame();
        float[] ms = new float[PEARL_FRAMES];
        try {
            for (int i = 0; i < WARMUP + PEARL_FRAMES; i++) {
                steps.clear();
                steps.meanQstep = 16f;
                steps.qstep = 16f;
                steps.tide = true;
                steps.samePicture = i % 2 == 1;
                GLES31.glFinish();
                long start = System.nanoTime();
                pearl.render(stream[i % stream.length], size.streamWidth, size.streamHeight, false, framebuffer, size.internalWidth,
                        size.internalHeight, 0f, size.tenBit, PearlQuality.normalised(0.16f), steps);
                GLES31.glFinish();
                if (i >= WARMUP) ms[i - WARMUP] = (System.nanoTime() - start) / 1e6f;
            }
        } finally {
            pearl.release();
        }
        return median(ms);
    }

    /** Tide's first frame of a pair and a further interpolated step at the display's size; -1 each when Tide cannot run here. */
    private static float[] tide(GpuFit.Size size, int[] shown) {
        Tide generator = Tide.create(2);
        if (generator == null) return new float[]{-1f, -1f};
        float[] first = new float[TIDE_PAIRS], step = new float[TIDE_PAIRS];
        long clock = 1_000_000_000L;
        try {
            if (!generator.benchHasWarp()) return new float[]{-1f, -1f};
            for (int i = 0; i < TIDE_PAIRS + 2; i++) {
                clock += 33_333_333L;
                int picture = shown[i % shown.length];
                generator.onRealFrame(generator.classify(picture), picture, size.outputWidth, size.outputHeight, clock, 8_333_333L);
                if (i < 2) continue;
                GLES31.glFinish();
                long a = System.nanoTime();
                generator.benchWarp(0.5f);
                GLES31.glFinish();
                long b = System.nanoTime();
                generator.benchInterp(0.75f);
                GLES31.glFinish();
                long c = System.nanoTime();
                first[i - 2] = (b - a) / 1e6f;
                step[i - 2] = (c - b) / 1e6f;
            }
        } finally {
            generator.close();
        }
        return new float[]{median(first), median(step)};
    }

    /** The presentation's pass: one sample of the picture per pixel of the display. */
    private static float present(int program, int framebuffer, int w, int h, int source) {
        float[] ms = new float[PRESENT_FRAMES];
        for (int i = 0; i < WARMUP + PRESENT_FRAMES; i++) {
            GLES31.glFinish();
            long start = System.nanoTime();
            GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
            GLES31.glViewport(0, 0, w, h);
            GLES31.glUseProgram(program);
            GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
            GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, source);
            GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
            GLES31.glFinish();
            if (i >= WARMUP) ms[i - WARMUP] = (System.nanoTime() - start) / 1e6f;
        }
        return median(ms);
    }

    private static float median(float[] values) {
        float[] sorted = values.clone();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }

    private static int target(int format, int w, int h) {
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, id[0]);
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, format, w, h);
        return id[0];
    }

    private static void attach(int framebuffer, int texture) {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, texture, 0);
        if (GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER) != GLES31.GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("benchmark framebuffer");
    }

    /** A textured picture shifted by [dx] px: blocks of noise motion estimation can match (TideTimingInstrumentation's). */
    private static int picture(int w, int h, int dx) {
        ByteBuffer pixels = ByteBuffer.allocateDirect(w * h * 4);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int u = x + dx;
            int v = ((u / 7) * 73 + (y / 5) * 151 + ((u * y) >> 9)) & 255;
            pixels.put((byte) v).put((byte) (v * 3)).put((byte) (255 - v)).put((byte) 255);
        }
        pixels.position(0);
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, id[0]);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, GLES31.GL_RGBA8, w, h);
        GLES31.glTexSubImage2D(GLES31.GL_TEXTURE_2D, 0, 0, 0, w, h, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, pixels);
        return id[0];
    }
}
