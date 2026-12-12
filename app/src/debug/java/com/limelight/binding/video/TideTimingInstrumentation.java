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
 * estimation (driver estimate, median, still mask) once per pair, then the warp per step. Run: {@code adb shell am instrument -w
 * io.github.meitoncz.delos.debug/com.limelight.binding.video.TideTimingInstrumentation}.
 */
public final class TideTimingInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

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
        check(generator != null && generator.benchHasWarp(), "the driver offers no motion estimation");
        int[] pictures = new int[4];
        for (int k = 0; k < pictures.length; k++) pictures[k] = picture(w, h, k * pan);
        final int pairs = 40;
        double[] pairMs = new double[pairs], stepMs = new double[pairs], interpMs = new double[pairs];
        long clock = 1_000_000_000L;
        try {
            for (int i = 0; i < pairs + 4; i++) {
                clock += 33_333_333L;
                generator.onRealFrame(pictures[i % pictures.length], w, h, clock, 8_333_333L);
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
        return label + ": " + String.format(java.util.Locale.ROOT, "Tide %dx%d: first step of a pair (estimation + still mask + warp) median %.2f ms, p95 %.2f ms; "
                + "further step (warp) median %.2f ms, p95 %.2f ms; interpolated step median %.2f ms, p95 %.2f ms%n", w, h, pairMs[pairs / 2],
                pairMs[pairs * 95 / 100], stepMs[pairs / 2], stepMs[pairs * 95 / 100], interpMs[pairs / 2], interpMs[pairs * 95 / 100]);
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
