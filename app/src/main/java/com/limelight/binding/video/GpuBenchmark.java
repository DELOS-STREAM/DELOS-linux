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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The GPU benchmark behind {@link GpuFit} (owner, 2026-12-13; under full load 2026-12-14): DELOS Pearl's and DELOS Tide's real
 * passes on moving synthetic pictures, headless in a context of its own, on the calling thread. The chip first runs Pearl flat out
 * for {@link #WARMUP_NS} so its clocks are up as in a stream; then each pass runs back to back for a while with {@link #IN_FLIGHT}
 * of them queued (never drained in between, which lets a chip idle and clock down), and its cost is the wall time over the passes:
 * Pearl's picture from the stream to its internal size with every step on, Tide's first frame of a pair (the new picture, motion
 * estimation and its frame) and a further interpolated step at the display's size, and the presentation's pass to the display.
 * A run of several sizes ({@link #runAll}) measures Pearl at the first size again at the end; when the chip got slower as it warmed
 * up, every cost is scaled by that ({@link GpuFit.Result#heat}).
 */
public final class GpuBenchmark {
    private static final long WARMUP_NS = 3_000_000_000L, PASS_NS = 1_000_000_000L, PRESENT_NS = 500_000_000L;
    private static final int IN_FLIGHT = 2, MIN_PASSES = 8;
    /** A slow-down by heat below this is noise, not heat. */
    private static final float HEAT_NOISE = 1.05f;
    private static final String VERTEX = "#version 310 es\nlayout(location=0) out highp vec4 uv;\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); uv=vec4(p,0,0); }";
    private static final String COPY = "#version 310 es\nprecision highp float; uniform sampler2D src;\n" +
            "layout(location=0) in highp vec4 uv; out vec4 color; void main(){ color=texture(src,uv.xy); }";

    private GpuBenchmark() {}

    /**
     * The cost at [size] (warm-up included, no heat check), or null when the benchmark could not run (no GL ES 3.1 context, a pass
     * failed) or [progress] stopped it.
     */
    public static GpuFit.Cost run(Context context, GpuFit.Size size, GpuFit.Progress progress) {
        GpuFit.Result result = runAll(context, java.util.Collections.singletonList(size), progress);
        return result == null ? null : result.costs.get(size.key());
    }

    /** [progress] said stop. */
    private static final class Stopped extends RuntimeException {
        Stopped() {
            super(null, null, false, false);
        }
    }

    private static void step(GpuFit.Progress progress, GpuFit.Step step, GpuFit.Size size, int index, int count) {
        if (progress != null && !progress.onStep(step, size, index, count)) throw new Stopped();
    }

    /**
     * Every size of [sizes] in one context: the warm-up, each size's passes, and with more than one size the heat check; null when
     * no GL ES 3.1 context could be made or [progress] stopped it. A size whose passes failed is missing from the result.
     */
    public static GpuFit.Result runAll(Context context, List<GpuFit.Size> sizes, GpuFit.Progress progress) {
        if (sizes.isEmpty()) return new GpuFit.Result(new HashMap<>(), 1f);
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
            return measureAll(context, sizes, progress);
        } catch (Stopped e) {
            LimeLog.info("GPU benchmark stopped");
            return null;
        } catch (Exception | LinkageError e) {
            LimeLog.warning("GPU benchmark failed: " + e);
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

    private static GpuFit.Result measureAll(Context context, List<GpuFit.Size> sizes, GpuFit.Progress progress) throws Exception {
        long started = System.nanoTime();
        String renderer = GLES31.glGetString(GLES31.GL_RENDERER);
        Map<String, GpuFit.Cost> costs = new HashMap<>();
        Map<String, int[]> shownPictures = new HashMap<>();
        List<Integer> textures = new ArrayList<>();
        int copy = DelosOutput.program(VERTEX, COPY);
        int[] fb = new int[2];
        GLES31.glGenFramebuffers(2, fb, 0);
        try {
            GpuFit.Size first = sizes.get(0);
            Float firstPearl = null;
            for (int i = 0; i < sizes.size(); i++) {
                GpuFit.Size size = sizes.get(i);
                if (costs.containsKey(size.key())) continue;
                String shownKey = size.outputWidth + "x" + size.outputHeight;
                int[] shown = shownPictures.get(shownKey);
                if (shown == null) {
                    shown = new int[]{picture(size.outputWidth, size.outputHeight, 0), picture(size.outputWidth, size.outputHeight, 16),
                            picture(size.outputWidth, size.outputHeight, 32)};
                    shownPictures.put(shownKey, shown);
                    for (int t : shown) textures.add(t);
                }
                try {
                    GpuFit.Cost cost = measure(context, size, shown, copy, fb, i == 0, i, sizes.size(), progress);
                    costs.put(size.key(), cost);
                    if (i == 0) firstPearl = cost.pearlMs;
                    LimeLog.info("GPU benchmark " + size.key() + " on " + renderer + ": " + cost);
                } catch (Stopped e) {
                    throw e;
                } catch (Exception e) {
                    LimeLog.warning("GPU benchmark " + size.key() + " failed: " + e);
                }
            }
            float heat = 1f;
            if (sizes.size() > 1 && firstPearl != null) {
                step(progress, GpuFit.Step.HEAT, first, sizes.size() - 1, sizes.size());
                float again = pearlAgain(context, first, fb[0]);
                float ratio = again / firstPearl;
                if (ratio > HEAT_NOISE) heat = ratio;
                LimeLog.info("GPU benchmark heat check: Pearl " + firstPearl + " ms at the start, " + again + " ms warm");
                if (ratio * HEAT_NOISE < 1f) {
                    // The start was slower than the warm chip: something else loaded the GPU then (owner, 2026-12-14: one disturbed
                    // measurement turned Pearl and Tide red together), so the first size is measured again and the second result kept.
                    String shownKey = first.outputWidth + "x" + first.outputHeight;
                    GpuFit.Cost cost = measure(context, first, shownPictures.get(shownKey), copy, fb, false, sizes.size() - 1,
                            sizes.size(), null);
                    costs.put(first.key(), cost);
                    LimeLog.info("GPU benchmark " + first.key() + " measured again (disturbed start): " + cost);
                }
            }
            if (heat > 1f) for (Map.Entry<String, GpuFit.Cost> e : costs.entrySet()) e.setValue(GpuFit.slower(e.getValue(), heat));
            LimeLog.info("GPU benchmark of " + sizes.size() + " sizes in " + (System.nanoTime() - started) / 1_000_000 + " ms");
            return new GpuFit.Result(costs, heat);
        } finally {
            GLES31.glDeleteProgram(copy);
            GLES31.glDeleteFramebuffers(2, fb, 0);
            int[] ids = new int[textures.size()];
            for (int i = 0; i < ids.length; i++) ids[i] = textures.get(i);
            if (ids.length > 0) GLES31.glDeleteTextures(ids.length, ids, 0);
        }
    }

    private static GpuFit.Cost measure(Context context, GpuFit.Size size, int[] shown, int copy, int[] fb, boolean warmUp, int index,
                                       int count, GpuFit.Progress progress) throws Exception {
        final int format = size.tenBit ? GLES31.GL_RGBA16F : GLES31.GL_RGBA8;
        int internal = target(format, size.internalWidth, size.internalHeight);
        int output = target(format, size.outputWidth, size.outputHeight);
        int[] stream = {picture(size.streamWidth, size.streamHeight, 0), picture(size.streamWidth, size.streamHeight, 24)};
        try {
            attach(fb[0], internal);
            attach(fb[1], output);
            if (warmUp) {
                step(progress, GpuFit.Step.WARMUP, size, index, count);
                pearlAt(context, size, stream, fb[0], WARMUP_NS);
            }
            step(progress, GpuFit.Step.PEARL, size, index, count);
            float pearlMs = pearlAt(context, size, stream, fb[0], PASS_NS);
            step(progress, GpuFit.Step.TIDE, size, index, count);
            float[] tide = tide(size, shown);
            step(progress, GpuFit.Step.PRESENT, size, index, count);
            float presentMs = present(copy, fb[1], size.outputWidth, size.outputHeight, shown[0]);
            if (GLES31.glGetError() != GLES31.GL_NO_ERROR) throw new IllegalStateException("GL error");
            return new GpuFit.Cost(pearlMs, tide[0], tide[1], presentMs);
        } finally {
            GLES31.glDeleteTextures(2, new int[]{internal, output}, 0);
            GLES31.glDeleteTextures(stream.length, stream, 0);
        }
    }

    /** Pearl at [size] once more, with targets of its own (the heat check, after every size ran). */
    private static float pearlAgain(Context context, GpuFit.Size size, int framebuffer) throws Exception {
        int internal = target(size.tenBit ? GLES31.GL_RGBA16F : GLES31.GL_RGBA8, size.internalWidth, size.internalHeight);
        int[] stream = {picture(size.streamWidth, size.streamHeight, 0), picture(size.streamWidth, size.streamHeight, 24)};
        try {
            attach(framebuffer, internal);
            return pearlAt(context, size, stream, framebuffer, PASS_NS);
        } finally {
            GLES31.glDeleteTextures(1, new int[]{internal}, 0);
            GLES31.glDeleteTextures(stream.length, stream, 0);
        }
    }

    /**
     * Pearl's picture at [size] under full load for [windowNs] with every step on (the carry of a stream with Tide, QP 28), the two
     * [stream] pictures alternating, into [framebuffer].
     */
    private static float pearlAt(Context context, GpuFit.Size size, int[] stream, int framebuffer, long windowNs) throws Exception {
        Pearl pearl = new Pearl(context, size.tenBit, PearlNet.DEFAULT);
        Pearl.Frame steps = new Pearl.Frame();
        try {
            return sustained(i -> {
                steps.clear();
                steps.meanQstep = 16f;
                steps.qstep = 16f;
                steps.tide = true;
                steps.samePicture = i % 2 == 1;
                pearl.render(stream[i % stream.length], size.streamWidth, size.streamHeight, false, framebuffer, size.internalWidth,
                        size.internalHeight, 0f, size.tenBit, PearlQuality.normalised(0.16f), steps);
            }, windowNs);
        } finally {
            pearl.release();
        }
    }

    /**
     * Tide's first frame of a pair (the new picture, motion estimation and the frame) and a further interpolated step at the display's
     * size, each under full load; -1 each when Tide cannot run here.
     */
    private static float[] tide(GpuFit.Size size, int[] shown) throws Exception {
        Tide generator = Tide.create(2);
        if (generator == null) return new float[]{-1f, -1f};
        long[] clock = {1_000_000_000L};
        try {
            if (!generator.benchHasWarp()) return new float[]{-1f, -1f};
            for (int i = 0; i < 2; i++) realFrame(generator, size, shown, i, clock);
            float first = sustained(i -> {
                realFrame(generator, size, shown, i, clock);
                generator.benchWarp(0.5f);
            }, PASS_NS);
            float step = sustained(i -> generator.benchInterp(0.75f), PASS_NS);
            return new float[]{first, step};
        } finally {
            generator.close();
        }
    }

    private static void realFrame(Tide generator, GpuFit.Size size, int[] shown, int i, long[] clock) {
        clock[0] += 33_333_333L;
        int picture = shown[i % shown.length];
        generator.onRealFrame(generator.classify(picture), picture, size.outputWidth, size.outputHeight, clock[0], 8_333_333L);
    }

    /** The presentation's pass under full load: one sample of the picture per pixel of the display. */
    private static float present(int program, int framebuffer, int w, int h, int source) throws Exception {
        return sustained(i -> {
            GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
            GLES31.glViewport(0, 0, w, h);
            GLES31.glUseProgram(program);
            GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
            GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, source);
            GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
        }, PRESENT_NS);
    }

    private interface Pass {
        void run(int index) throws Exception;
    }

    /**
     * [pass] back to back for at least [windowNs] (and {@link #MIN_PASSES} times), at most {@link #IN_FLIGHT} queued: the wall time
     * per pass with the chip kept busy, in ms.
     */
    private static float sustained(Pass pass, long windowNs) throws Exception {
        long[] fences = new long[IN_FLIGHT];
        long start = System.nanoTime();
        int n = 0;
        try {
            while (n < MIN_PASSES || System.nanoTime() - start < windowNs) {
                int slot = n % IN_FLIGHT;
                if (fences[slot] != 0) {
                    GLES31.glClientWaitSync(fences[slot], GLES31.GL_SYNC_FLUSH_COMMANDS_BIT, 2_000_000_000L);
                    GLES31.glDeleteSync(fences[slot]);
                    fences[slot] = 0;
                }
                pass.run(n);
                fences[slot] = GLES31.glFenceSync(GLES31.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
                n++;
            }
            GLES31.glFinish();
            return (System.nanoTime() - start) / 1e6f / n;
        } finally {
            for (long fence : fences) if (fence != 0) GLES31.glDeleteSync(fence);
        }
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
