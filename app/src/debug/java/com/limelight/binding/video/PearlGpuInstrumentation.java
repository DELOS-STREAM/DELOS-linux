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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Runs DELOS Pearl ({@link Pearl}) headlessly on a device and reports its GPU time per frame for the usual stream sizes,
 * without an Activity, decoder or stream: {@code adb shell am instrument -w <app>/com.limelight.binding.video.PearlGpuInstrumentation},
 * at Sharpness 0 and 100 (the same passes; only their strengths differ), and each pass's GPU time at Sharpness 0, with
 * every step of {@link PearlSteps} running ({@link #STEPS}).
 * {@link PearlDumpInstrumentation} writes its pictures.
 */
public final class PearlGpuInstrumentation extends Instrumentation {
    private static final int WARMUP = 10, FRAMES = 60;
    /**
     * Every step on, as in a stream at QP 28 (Qstep 16) with DELOS Tide running: the same picture again each frame, so
     * the still blend and the detail carry (without motion) run on every frame after the first.
     */
    private static final Pearl.Frame STEPS = new Pearl.Frame();

    static {
        STEPS.meanQstep = 16f;
        STEPS.qstep = 16f;
        STEPS.tide = true;
        STEPS.samePicture = true;
    }
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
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
            Pearl pearl = new Pearl(getTargetContext(), false, PearlNetSwitch.oldNet());
            try {
                benchmark(report, pearl, 960, 540, 1920, 1080);
                benchmark(report, pearl, 1280, 720, 1920, 1080);
                benchmark(report, pearl, 1280, 720, 2560, 1440);
                benchmark(report, pearl, 1920, 1080, 2560, 1440);
            } finally {
                pearl.release();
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

    /** Median and 95th percentile of the wall time of one Pearl frame, the GPU drained after each (glFinish), per Sharpness. */
    private static void benchmark(StringBuilder report, Pearl pearl, int w, int h, int ow, int oh) {
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        int source = id[0];
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, source);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        ByteBuffer pixels = ByteBuffer.allocateDirect(w * h * 4);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int v = ((x / 8 + y / 8) & 1) * 200 + (x * 31 + y * 17) % 55;
            pixels.put((byte) v).put((byte) (255 - v)).put((byte) ((x ^ y) & 255)).put((byte) 255);
        }
        pixels.position(0);
        GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, GLES31.GL_RGBA8, w, h, 0, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, pixels);
        GLES31.glGenTextures(1, id, 0);
        int output = id[0];
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, output);
        GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, GLES31.GL_RGBA8, ow, oh, 0, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, null);
        GLES31.glGenFramebuffers(1, id, 0);
        int framebuffer = id[0];
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, output, 0);
        check(GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER) == GLES31.GL_FRAMEBUFFER_COMPLETE, "output framebuffer");
        for (float sharpness : new float[]{0f, 1f}) {
            double[] ms = new double[FRAMES];
            for (int i = 0; i < WARMUP + FRAMES; i++) {
                long start = System.nanoTime();
                pearl.render(source, w, h, false, framebuffer, ow, oh, sharpness, 1f, false, PearlQuality.normalised(0.16f), STEPS);
                GLES31.glFinish();
                if (i >= WARMUP) ms[i - WARMUP] = (System.nanoTime() - start) / 1e6;
            }
            check(GLES31.glGetError() == GLES31.GL_NO_ERROR, "GL error");
            Arrays.sort(ms);
            report.append(String.format(java.util.Locale.ROOT, "Pearl %dx%d -> %dx%d, Sharpness %d: median %.2f ms, p95 %.2f ms%n",
                    w, h, ow, oh, Math.round(sharpness * 100), ms[FRAMES / 2], ms[FRAMES * 95 / 100]));
        }
        // Frames back to back, the GPU drained once: the GPU's time per frame without the wait for each frame
        for (int i = 0; i < WARMUP; i++) pearl.render(source, w, h, false, framebuffer, ow, oh, 0f, 1f, false, PearlQuality.normalised(0.16f), STEPS);
        GLES31.glFinish();
        long start = System.nanoTime();
        for (int i = 0; i < FRAMES; i++) pearl.render(source, w, h, false, framebuffer, ow, oh, 0f, 1f, false, PearlQuality.normalised(0.16f), STEPS);
        GLES31.glFinish();
        double backToBack = (System.nanoTime() - start) / 1e6 / FRAMES;
        // The CPU's time to issue one frame's calls (the GPU drained before each)
        double[] cpu = new double[FRAMES];
        Map<String, List<Double>> perPass = new LinkedHashMap<>();
        long[] last = new long[1];
        String[] current = new String[1];
        pearl.marks = name -> {
            long now = System.nanoTime();
            if (current[0] != null) perPass.computeIfAbsent(current[0], k -> new ArrayList<>()).add((now - last[0]) / 1e6);
            current[0] = name;
            last[0] = now;
        };
        for (int i = 0; i < FRAMES; i++) {
            GLES31.glFinish();
            current[0] = null;
            long t = System.nanoTime();
            pearl.render(source, w, h, false, framebuffer, ow, oh, 0f, 1f, false, PearlQuality.normalised(0.16f), STEPS);
            cpu[i] = (System.nanoTime() - t) / 1e6;
        }
        pearl.marks = null;
        GLES31.glFinish();
        Arrays.sort(cpu);
        StringBuilder each = new StringBuilder();
        for (Map.Entry<String, List<Double>> e : perPass.entrySet()) {
            Collections.sort(e.getValue());
            each.append(String.format(Locale.ROOT, ", %s %.3f", e.getKey(), e.getValue().get(e.getValue().size() / 2)));
        }
        report.append(String.format(Locale.ROOT, "  back to back: %.2f ms per frame; issuing a frame: median %.3f ms%s%n",
                backToBack, cpu[FRAMES / 2], each));
        passes(report, pearl, source, w, h, framebuffer, ow, oh);
        GLES31.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
        GLES31.glDeleteTextures(2, new int[]{source, output}, 0);
    }

    /**
     * Median GPU time of each pass at Sharpness 0 over {@link #FRAMES} frames: GL_EXT_disjoint_timer_query's elapsed time
     * around each pass where the driver has it (frames the driver marks disjoint are dropped), else the wall time
     * between glFinish calls around each pass (which adds each drain's latency).
     */
    private static void passes(StringBuilder report, Pearl pearl, int source, int w, int h, int framebuffer, int ow, int oh) {
        String extensions = GLES31.glGetString(GLES31.GL_EXTENSIONS);
        boolean queries = extensions != null && extensions.contains("GL_EXT_disjoint_timer_query");
        List<String> names = new ArrayList<>();
        Map<String, List<Double>> times = new LinkedHashMap<>();
        int[] ids = new int[16];
        if (queries) GLES31.glGenQueries(ids.length, ids, 0);
        long[] wall = new long[1];
        pearl.marks = name -> {
            if (queries) {
                if (!names.isEmpty() && names.get(names.size() - 1) != null) GLES31.glEndQuery(TIME_ELAPSED);
                if (name != null) GLES31.glBeginQuery(TIME_ELAPSED, ids[names.size()]);
            } else {
                GLES31.glFinish();
                long now = System.nanoTime();
                if (!names.isEmpty()) times.computeIfAbsent(names.get(names.size() - 1), k -> new ArrayList<>())
                        .add((now - wall[0]) / 1e6);
                wall[0] = now;
            }
            names.add(name);
        };
        try {
            for (int i = 0; i < WARMUP + FRAMES; i++) {
                names.clear();
                if (!queries) GLES31.glFinish();
                pearl.render(source, w, h, false, framebuffer, ow, oh, 0f, 1f, false, PearlQuality.normalised(0.16f), STEPS);
                GLES31.glFinish();
                if (i < WARMUP) {
                    times.clear();
                    continue;
                }
                if (!queries) continue;
                int[] disjoint = new int[1];
                GLES31.glGetIntegerv(GPU_DISJOINT, disjoint, 0);
                if (disjoint[0] != 0) continue;
                int[] ns = new int[1];
                for (int k = 0; k < names.size() - 1; k++) {
                    GLES31.glGetQueryObjectuiv(ids[k], GLES31.GL_QUERY_RESULT, ns, 0);
                    times.computeIfAbsent(names.get(k), key -> new ArrayList<>()).add((ns[0] & 0xffffffffL) / 1e6);
                }
            }
        } finally {
            pearl.marks = null;
            if (queries) GLES31.glDeleteQueries(ids.length, ids, 0);
        }
        check(GLES31.glGetError() == GLES31.GL_NO_ERROR, "GL error");
        StringBuilder line = new StringBuilder();
        double total = 0;
        for (Map.Entry<String, List<Double>> e : times.entrySet()) {
            List<Double> t = e.getValue();
            Collections.sort(t);
            double median = t.get(t.size() / 2);
            total += median;
            line.append(String.format(Locale.ROOT, ", %s %.3f", e.getKey(), median));
        }
        report.append(String.format(Locale.ROOT, "  passes (%s, median ms): sum %.3f%s%n",
                queries ? "GPU timer" : "glFinish", total, line));
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }

    // GL_EXT_disjoint_timer_query
    private static final int TIME_ELAPSED = 0x88BF, GPU_DISJOINT = 0x8FBB;
}
