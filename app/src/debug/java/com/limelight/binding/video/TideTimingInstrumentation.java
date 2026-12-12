package com.limelight.binding.video;

import android.app.Instrumentation;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES31;
import android.os.Bundle;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * DELOS Tide's GPU time per pair and per generated frame, headless, on synthetic moving pictures (#171): the warp way's motion
 * estimation (driver estimate or the own motion, median, still mask) once per pair, then the warp per step. Run: {@code adb shell
 * am instrument -w [-e motion own] io.github.meitoncz.delos.debug/com.limelight.binding.video.TideTimingInstrumentation} ({@code own}:
 * the own motion where the driver has its own, TideMotionSwitch).
 */
public final class TideTimingInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        TideMotionSwitch.set("own".equals(arguments.getString("motion")));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        StringBuilder report = new StringBuilder();
        EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface surface = EGL14.EGL_NO_SURFACE;
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            check(EGL14.eglInitialize(display, new int[2], 0, new int[2], 0), "EGL initialize");
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            check(EGL14.eglChooseConfig(display, new int[]{EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_NONE}, 0, configs, 0, 1, count, 0) && count[0] > 0, "EGL config");
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
            surface = EGL14.eglCreatePbufferSurface(display, configs[0], new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            check(EGL14.eglMakeCurrent(display, surface, surface, context), "EGL current");
            report.append("GPU: ").append(GLES31.glGetString(GLES31.GL_RENDERER)).append('\n');
            report.append(time(1920, 1080, 24, "slow pan"));
            // 96 px per picture: 48 luma px per frame, beyond the driver's search (the fast camera search runs)
            report.append(time(1920, 1080, 96, "fast turn"));
            for (boolean tenBit : new boolean[]{false, true}) {
                for (boolean displaySize : new boolean[]{false, true}) {
                    report.append(chain(tenBit, 24, "slow pan", displaySize));
                    report.append(chain(tenBit, 96, "fast turn", displaySize));
                }
            }
            result.putString("stream", report.toString());
            finish(-1, result);
        } catch (Throwable e) {
            result.putString("stream", report + "FAIL: " + android.util.Log.getStackTraceString(e));
            finish(0, result);
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                EGL14.eglTerminate(display);
            }
        }
    }

    private static String time(int w, int h, int pan, String label) {
        Tide generator = Tide.create(2);
        check(generator != null && generator.benchHasWarp(), "no motion estimation: neither the driver's nor the own motion");
        int[] pictures = new int[4];
        for (int k = 0; k < pictures.length; k++) pictures[k] = picture(w, h, k * pan);
        final int pairs = 40;
        double[] pairMs = new double[pairs], stepMs = new double[pairs], interpMs = new double[pairs];
        long clock = 1_000_000_000L;
        try {
            for (int i = 0; i < pairs + 4; i++) {
                clock += 33_333_333L;
                generator.onRealFrame(generator.classify(pictures[i % pictures.length]), pictures[i % pictures.length], w, h, clock, 8_333_333L);
                if (i < 2) continue;
                GLES31.glFinish();
                long a = System.nanoTime();
                generator.benchWarp(0.5f); // first warp of the pair: estimation, median, still mask, warp
                GLES31.glFinish();
                long b = System.nanoTime();
                generator.benchWarp(0.75f); // another step of the same pair: the warp alone
                GLES31.glFinish();
                long c = System.nanoTime();
                generator.benchInterp(0.5f); // an interpolated step of the same pair
                GLES31.glFinish();
                long d = System.nanoTime();
                if (i >= 4) { pairMs[i - 4] = (b - a) / 1e6; stepMs[i - 4] = (c - b) / 1e6; interpMs[i - 4] = (d - c) / 1e6; }
            }
        } finally {
            generator.close();
            GLES31.glDeleteTextures(pictures.length, pictures, 0);
        }
        Arrays.sort(pairMs);
        Arrays.sort(stepMs);
        Arrays.sort(interpMs);
        return label + (generator.ownMotion() ? " (own motion)" : " (driver motion)") + ": " + String.format(java.util.Locale.ROOT, "Tide %dx%d: first step of a pair (estimation + still mask + warp) median %.2f ms, p95 %.2f ms; "
                + "further step (warp) median %.2f ms, p95 %.2f ms; interpolated step median %.2f ms, p95 %.2f ms%n", w, h, pairMs[pairs / 2],
                pairMs[pairs * 95 / 100], stepMs[pairs / 2], stepMs[pairs * 95 / 100], interpMs[pairs / 2], interpMs[pairs * 95 / 100]);
    }

    /** The stream, the DELOS output's internal size (Pearl's supersampling, level 1) and the display of the measured chain. */
    private static final int STREAM_W = 1920, STREAM_H = 1080, INTERNAL_W = 2560, INTERNAL_H = 1440, DISPLAY_W = 1920, DISPLAY_H = 1080;
    private static final long STREAM_PERIOD_NS = 16_666_667L, DISPLAY_PERIOD_NS = 8_333_333L;
    private static final String CHAIN_VERTEX = "#version 310 es\nlayout(location=0) out highp vec4 in_TEXCOORD0;\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); in_TEXCOORD0=vec4(p,0,0); }";
    private static final String CHAIN_COPY = "#version 310 es\nprecision highp float; uniform sampler2D src;\n" +
            "layout(location=0) in highp vec4 in_TEXCOORD0; out vec4 color; void main(){ color=texture(src,in_TEXCOORD0.xy); }";

    /**
     * The DELOS output's draw chain, timed per event on a 60 fps stream that carries a 30 fps game (every second decoded frame
     * repeats the one before), Tide 2× on a 120 Hz display, Pearl supersampling 1080p to 1440p on a 1080p display: a new picture
     * (the copy of the decoded frame, Tide's repeat test, Pearl, Tide's pair and the interpolated frame, the present), a repeated
     * frame and the step that shows the picture itself (its present) on the same refresh. [displaySize]: the chain DelosOutput runs
     * (the repeat test before Pearl, which a repeat skips, and Tide on the picture resampled to the display); otherwise the order
     * before 2026-12-12 (Pearl for every decoded frame, the test and Tide at the supersampled size). Each event's wall time with the
     * GPU drained before and after it (glFinish).
     */
    private String chain(boolean tenBit, int pan, String label, boolean displaySize) throws Exception {
        final int colorFormat = tenBit ? GLES31.GL_RGBA16F : GLES31.GL_RGBA8;
        int[] stream = new int[4];
        for (int k = 0; k < stream.length; k++) stream[k] = picture(STREAM_W, STREAM_H, k * pan);
        int color = target(colorFormat, STREAM_W, STREAM_H), internal = target(colorFormat, INTERNAL_W, INTERNAL_H);
        int resampled = target(colorFormat, DISPLAY_W, DISPLAY_H);
        int display = target(tenBit ? GLES31.GL_RGB10_A2 : GLES31.GL_RGBA8, DISPLAY_W, DISPLAY_H);
        int[] fb = new int[4];
        GLES31.glGenFramebuffers(4, fb, 0);
        attach(fb[0], color);
        attach(fb[1], internal);
        attach(fb[2], display);
        attach(fb[3], resampled);
        int copy = DelosOutput.program(CHAIN_VERTEX, CHAIN_COPY);
        java.io.ByteArrayOutputStream presentSource = new java.io.ByteArrayOutputStream();
        try (java.io.InputStream in = getTargetContext().getAssets().open("delos/supersample_present.frag")) {
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) >= 0; ) presentSource.write(buffer, 0, n);
        }
        int present = DelosOutput.program(CHAIN_VERTEX, presentSource.toString("UTF-8"));
        Pearl pearl = new Pearl(getTargetContext(), tenBit, PearlNetSwitch.oldNet());
        // Pearl's steps as in a stream at QP 28 (Qstep 16) with frame generation: the carry along Tide's motion
        Pearl.Frame steps = new Pearl.Frame();
        Tide generator = Tide.create(2);
        check(generator != null && generator.benchHasWarp(), "the driver offers no motion estimation");
        final int games = 40, warmup = 4;
        final int pictureW = displaySize ? DISPLAY_W : INTERNAL_W, pictureH = displaySize ? DISPLAY_H : INTERNAL_H;
        final int picture = displaySize ? resampled : internal;
        double[] made = new double[games], repeat = new double[games], step = new double[games];
        long clock = 1_000_000_000L;
        try {
            for (int g = 0; g < games + warmup; g++) {
                int source = stream[g % stream.length];
                // Refresh 0: a new picture of the game
                clock += STREAM_PERIOD_NS;
                GLES31.glFinish();
                long a = System.nanoTime();
                pass(copy, fb[0], STREAM_W, STREAM_H, source);
                int kind = displaySize ? generator.classify(color) : Tide.NEW_PICTURE;
                steps.clear();
                steps.meanQstep = 16f;
                steps.tide = true;
                generator.pearlMotion(steps, STREAM_W, STREAM_H);
                pearl.render(color, STREAM_W, STREAM_H, false, fb[1], INTERNAL_W, INTERNAL_H, 0.5f, pearl.strength(STREAM_H, DISPLAY_H), tenBit, PearlQuality.normalised(0.16f), steps);
                if (displaySize) pass(present, fb[3], DISPLAY_W, DISPLAY_H, internal);
                else kind = generator.classify(internal);
                kind = generator.onRealFrame(kind, picture, pictureW, pictureH, clock, DISPLAY_PERIOD_NS);
                int shown = kind == Tide.NEW_PICTURE && generator.interpolates() ? generator.generateAnchor() : picture;
                pass(present, fb[2], DISPLAY_W, DISPLAY_H, shown);
                GLES31.glFinish();
                long b = System.nanoTime();
                // Refresh 2: the stream's repeat of that picture arrives, and the step that shows the picture itself
                clock += STREAM_PERIOD_NS;
                pass(copy, fb[0], STREAM_W, STREAM_H, source);
                if (displaySize) kind = generator.classify(color);
                else {
                    steps.clear();
                    steps.meanQstep = 16f;
                    steps.tide = steps.samePicture = true;
                    pearl.render(color, STREAM_W, STREAM_H, false, fb[1], INTERNAL_W, INTERNAL_H, 0.5f, pearl.strength(STREAM_H, DISPLAY_H), tenBit, PearlQuality.normalised(0.16f), steps);
                    kind = generator.classify(internal);
                }
                check(kind == Tide.REPEAT, "the repeat was not recognised");
                GLES31.glFinish();
                long c = System.nanoTime();
                if (generator.hasStep()) pass(present, fb[2], DISPLAY_W, DISPLAY_H, generator.generate());
                GLES31.glFinish();
                long d = System.nanoTime();
                if (g >= warmup) { made[g - warmup] = (b - a) / 1e6; repeat[g - warmup] = (c - b) / 1e6; step[g - warmup] = (d - c) / 1e6; }
            }
            check(GLES31.glGetError() == GLES31.GL_NO_ERROR, "GL error");
        } finally {
            generator.close();
            pearl.release();
            GLES31.glDeleteProgram(copy);
            GLES31.glDeleteProgram(present);
            GLES31.glDeleteFramebuffers(4, fb, 0);
            GLES31.glDeleteTextures(4, new int[]{color, internal, resampled, display}, 0);
            GLES31.glDeleteTextures(stream.length, stream, 0);
        }
        double[] second = new double[games];
        for (int i = 0; i < games; i++) second[i] = repeat[i] + step[i];
        Arrays.sort(made);
        Arrays.sort(repeat);
        Arrays.sort(step);
        Arrays.sort(second);
        return String.format(java.util.Locale.ROOT, "chain %s %s, Tide at %dx%d, 30 fps game in a 60 fps stream, Tide 2x at 120 Hz, %dx%d -> %dx%d -> %dx%d "
                + "(median / p95 ms, budget 8.33 per refresh): new picture %.2f / %.2f; repeated frame %.2f / %.2f; picture step %.2f / %.2f; "
                + "its refresh %.2f / %.2f%n", tenBit ? "HDR" : "SDR", label, pictureW, pictureH, STREAM_W, STREAM_H, INTERNAL_W, INTERNAL_H,
                DISPLAY_W, DISPLAY_H, made[games / 2], made[games * 95 / 100], repeat[games / 2], repeat[games * 95 / 100],
                step[games / 2], step[games * 95 / 100], second[games / 2], second[games * 95 / 100]);
    }

    private static int target(int format, int w, int h) {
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

    private static void attach(int framebuffer, int texture) {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, texture, 0);
        check(GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER) == GLES31.GL_FRAMEBUFFER_COMPLETE, "chain framebuffer");
    }

    /** [program] over the whole [w] × [h] target of [framebuffer], sampling [source] (the program's first sampler). */
    private static void pass(int program, int framebuffer, int w, int h, int source) {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glViewport(0, 0, w, h);
        GLES31.glUseProgram(program);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, source);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
    }

    /** A textured picture shifted by [dx] px: blocks of noise the driver can match. */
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
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, GLES31.GL_RGBA8, w, h);
        GLES31.glTexSubImage2D(GLES31.GL_TEXTURE_2D, 0, 0, 0, w, h, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, pixels);
        return id[0];
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
