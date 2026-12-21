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
 *
 * A run of several sizes ({@link #runAll}) keeps two speeds apart (owner, 2026-12-16: the fanless iPad Pro M5 halves its GPU speed
 * after about 20 s flat out, and one factor over everything turned the whole result red). Every size is measured at full speed: a
 * short Pearl probe at the first size comes before it, and while the probe is more than {@link #PROBE_SLOWER} slower than the first
 * one the chip rests ({@link #REST_CAP_MS} at most). After the sizes the chip holds full load until its speed settles (at most until
 * {@link #SUSTAIN_NS} of load since the last rest), and the first size is measured again: each pass's slow-down
 * ({@link GpuFit.Result#slowdown}).
 */
public final class GpuBenchmark {
    private static final long WARMUP_NS = 1_000_000_000L, PASS_NS = 1_000_000_000L, PRESENT_NS = 500_000_000L;
    private static final int IN_FLIGHT = 2, MIN_PASSES = 8;
    /** The probe's window: Pearl at the first size, the same pass each time. */
    private static final long PROBE_NS = 150_000_000L;
    /** A probe this much slower than the first one: the chip slowed down, and it rests before the next size. */
    private static final float PROBE_SLOWER = 1.10f;
    /** Rests are this long between probes and this long in total at most (a chip that never recovers is measured as it is). */
    private static final long REST_STEP_MS = 1_000L, REST_CAP_MS = 20_000L;
    /** A rest at least this long lets the chip recover: the hold after the sizes counts its load from there. */
    private static final long REST_RECOVERS_MS = 5_000L;
    /**
     * How long the chip holds full load after the sizes, counted from the last rest: the iPad Pro M5 slows down after about 22 s from
     * cold. The hold ends sooner once the chip has slowed and two holds in a row agree within {@link #SETTLED}.
     */
    private static final long SUSTAIN_NS = 25_000_000_000L, HOLD_NS = 1_000_000_000L;
    private static final float SETTLED = 1.03f;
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
        if (sizes.isEmpty()) return new GpuFit.Result(new HashMap<>(), GpuFit.Slowdown.NONE);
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
            Probe probe = new Probe(context, first, fb[0]);
            textures.add(probe.internal);
            for (int t : probe.stream) textures.add(t);
            // The first probe, right after the first size: what the chip does at full speed
            float reference = 0f;
            // When the chip last rested (or the run started): the hold after the sizes counts its full load from here
            long rested = System.nanoTime();
            for (int i = 0; i < sizes.size(); i++) {
                GpuFit.Size size = sizes.get(i);
                if (costs.containsKey(size.key())) continue;
                if (reference > 0f && restUntilBack(probe, reference, progress, size, i, sizes.size()) >= REST_RECOVERS_MS) {
                    rested = System.nanoTime();
                }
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
                    LimeLog.info("GPU benchmark " + size.key() + " on " + renderer + ": " + cost);
                } catch (Stopped e) {
                    throw e;
                } catch (Exception e) {
                    LimeLog.warning("GPU benchmark " + size.key() + " failed: " + e);
                }
                if (i == 0 && costs.containsKey(first.key())) reference = probe.run();
            }
            GpuFit.Slowdown slowdown = GpuFit.Slowdown.NONE;
            GpuFit.Cost full = costs.get(first.key());
            if (sizes.size() > 1 && full != null) {
                step(progress, GpuFit.Step.HEAT, first, sizes.size() - 1, sizes.size());
                hold(probe, reference, rested, () -> step(progress, GpuFit.Step.HEAT, first, sizes.size() - 1, sizes.size()));
                String shownKey = first.outputWidth + "x" + first.outputHeight;
                GpuFit.Cost slowed = measure(context, first, shownPictures.get(shownKey), copy, fb, false, sizes.size() - 1,
                        sizes.size(), null);
                if (slowed.pearlMs * GpuFit.Slowdown.NOISE < full.pearlMs) {
                    // The start was slower than the chip after the sizes: something else loaded the GPU then (owner, 2026-12-14: one
                    // disturbed measurement turned Pearl and Tide red together), so the second result is kept
                    costs.put(first.key(), slowed);
                    LimeLog.info("GPU benchmark " + first.key() + " measured again (disturbed start): " + slowed);
                } else {
                    slowdown = GpuFit.Slowdown.of(full, slowed);
                    LimeLog.info("GPU benchmark sustained: " + slowed + " (" + slowdown + ")");
                }
            }
            LimeLog.info("GPU benchmark of " + sizes.size() + " sizes in " + (System.nanoTime() - started) / 1_000_000 + " ms");
            return new GpuFit.Result(costs, slowdown);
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

    /** Pearl at the first size with targets of its own: the probe of the chip's speed between sizes and the hold after them. */
    private static final class Probe {
        final Context context;
        final GpuFit.Size size;
        final int framebuffer, internal;
        final int[] stream;

        Probe(Context context, GpuFit.Size size, int framebuffer) {
            this.context = context;
            this.size = size;
            this.framebuffer = framebuffer;
            internal = target(size.tenBit ? GLES31.GL_RGBA16F : GLES31.GL_RGBA8, size.internalWidth, size.internalHeight);
            stream = new int[]{picture(size.streamWidth, size.streamHeight, 0), picture(size.streamWidth, size.streamHeight, 24)};
        }

        /** Pearl's ms under full load for [windowNs]. */
        float run(long windowNs) throws Exception {
            attach(framebuffer, internal);
            return pearlAt(context, size, stream, framebuffer, windowNs);
        }

        float run() throws Exception {
            return run(PROBE_NS);
        }
    }

    /**
     * Rests until the [probe] is back within {@link #PROBE_SLOWER} of [reference] ({@link #REST_CAP_MS} at most), asking [progress]
     * (the coming size's first step) whether to go on; how long it rested, in ms.
     */
    private static long restUntilBack(Probe probe, float reference, GpuFit.Progress progress, GpuFit.Size size, int index,
                                      int count) throws Exception {
        long rest = 0;
        float now = probe.run();
        while (now > reference * PROBE_SLOWER && rest < REST_CAP_MS) {
            step(progress, GpuFit.Step.PEARL, size, index, count);
            Thread.sleep(REST_STEP_MS);
            rest += REST_STEP_MS;
            now = probe.run();
        }
        if (rest > 0) LimeLog.info("GPU benchmark rested " + rest + " ms before " + size.key() + ": Pearl " + now + " ms, " + reference + " ms at full speed");
        return rest;
    }

    /**
     * Full load on the [probe] until the chip's speed settles after the sizes: until {@link #SUSTAIN_NS} of load since [rested], or
     * sooner once it is slower than [reference] and two holds agree. [goOn] runs before every hold (it throws to stop).
     */
    private static void hold(Probe probe, float reference, long rested, Runnable goOn) throws Exception {
        float last = 0f;
        while (System.nanoTime() - rested < SUSTAIN_NS) {
            goOn.run();
            float now = probe.run(HOLD_NS);
            if (reference > 0f && now > reference * PROBE_SLOWER && last > 0f && Math.max(now, last) <= Math.min(now, last) * SETTLED) break;
            last = now;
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
