package com.limelight.binding.video;

import android.app.Instrumentation;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.opengl.GLES31;
import android.os.Bundle;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Locale;

/**
 * DELOS Tide's own motion on this GPU, headless (docs/FRAME_GENERATION.md, "Own motion"): (1) the GL passes ([TideMotion]) against
 * their CPU reference ([TideFlow.Reference]) on pictures with a known motion; (2) a synthetic 30 fps stream on a 120 Hz plan
 * through [Tide] with the own motion (the debug switch forces it where the driver has its own): every step generated, and the
 * frame halfway between two pictures compared with the true one and with holding the picture. Run: {@code adb shell am
 * instrument -w io.github.meitoncz.delos.debug/com.limelight.binding.video.TideOwnMotionInstrumentation}.
 */
public final class TideOwnMotionInstrumentation extends Instrumentation {
    private static final int W = 480, H = 272;

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        StringBuilder report = new StringBuilder();
        EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface surface = EGL14.EGL_NO_SURFACE;
        boolean forced = TideMotionSwitch.forceOwnMotion();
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
            report.append("GPU: ").append(GLES31.glGetString(GLES31.GL_RENDERER)).append(", ").append(GLES31.glGetString(GLES31.GL_VERSION)).append('\n');
            String extensions = GLES31.glGetString(GLES31.GL_EXTENSIONS);
            report.append("QCOM motion estimation: ").append(extensions != null && extensions.contains("GL_QCOM_motion_estimation"))
                    .append(", frame extrapolation: ").append(extensions != null && extensions.contains("GL_QCOM_frame_extrapolation")).append('\n');
            for (double[] d : new double[][]{{2.5, -1.25}, {13, 6}, {-20, 9}}) report.append(compare(d[0], d[1]));
            TideMotionSwitch.set(true);
            report.append(stream());
            result.putString("stream", report.toString());
            finish(-1, result);
        } catch (Throwable e) {
            result.putString("stream", report + "FAIL: " + android.util.Log.getStackTraceString(e));
            finish(0, result);
        } finally {
            TideMotionSwitch.set(forced);
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                EGL14.eglTerminate(display);
            }
        }
    }

    /** The GL flow against the CPU reference on a luma pair moved by [dx], [dy] luma px. */
    private static String compare(double dx, double dy) {
        int lw = TideFlow.lumaWidth(W), lh = TideFlow.lumaHeight(H);
        float[] older = new float[lw * lh], newer = new float[lw * lh];
        for (int y = 0; y < lh; y++) for (int x = 0; x < lw; x++) {
            older[y * lw + x] = TideFlow.Reference.r8(scene(x, y));
            newer[y * lw + x] = TideFlow.Reference.r8(scene(x - dx, y - dy));
        }
        float[] cpu = TideFlow.Reference.estimate(TideFlow.Reference.pyramid(newer, lw, lh), TideFlow.Reference.pyramid(older, lw, lh), lw, lh);
        TideMotion motion = new TideMotion(lw, lh);
        int[] textures = {lumaTexture(older, lw, lh), lumaTexture(newer, lw, lh), 0};
        TideMotion.Pyramid a = motion.pyramid(), b = motion.pyramid();
        float[] gpu;
        try {
            int[] id = new int[1];
            GLES31.glGenTextures(1, id, 0);
            textures[2] = id[0];
            GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, textures[2]);
            GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, GLES30.GL_RGBA16F, motion.motionWidth, motion.motionHeight);
            motion.build(textures[0], a);
            motion.build(textures[1], b);
            motion.estimate(b, a, textures[2]);
            gpu = readField(textures[2], motion.motionWidth, motion.motionHeight);
        } finally {
            a.close();
            b.close();
            motion.close();
            GLES31.glDeleteTextures(3, textures, 0);
        }
        int cells = cpu.length / 2, far = 0, innerFar = 0, truth = 0, inner = 0;
        double sum = 0, max = 0;
        int cw = lw / TideFlow.BLOCK, ch = lh / TideFlow.BLOCK;
        for (int i = 0; i < cells; i++) {
            double e = Math.hypot(gpu[i * 2] - cpu[i * 2], gpu[i * 2 + 1] - cpu[i * 2 + 1]);
            sum += e;
            max = Math.max(max, e);
            if (e > 0.25) far++;
            int cx = i % cw, cy = i / cw;
            if (cx >= 3 && cy >= 3 && cx < cw - 3 && cy < ch - 3) {
                inner++;
                if (e > 0.25) innerFar++;
                if (Math.hypot(gpu[i * 2] * TideFlow.SIGN - dx, gpu[i * 2 + 1] * TideFlow.SIGN - dy) < 0.5) truth++;
            }
        }
        // The GPU's bilinear filter weights are coarser than the CPU's: a few cells settle elsewhere in a flat cost valley, mostly at
        // the edges, where content leaves the picture and no vector is right (the Mac's GL: 1.5 % of the inner cells at most)
        check(innerFar <= inner / 20, "GPU flow differs from the CPU reference by more than 0.25 luma px in " + innerFar + " of " + inner + " inner cells");
        return String.format(Locale.ROOT, "motion %.2f,%.2f: GPU vs CPU mean %.3f max %.3f luma px, over 0.25 px %d of %d cells (%d of %d inner); "
                + "within 0.5 px of the truth %d of %d inner cells%n", dx, dy, sum / cells, max, far, cells, innerFar, inner, truth, inner);
    }

    /**
     * A 30 fps synthetic stream panning 9 picture px per frame (4.5 luma px) on a 120 Hz plan through Tide with the own motion: each pair's three
     * steps, then the frame halfway between pictures 6 and 7 against the true halfway picture and against holding picture 7.
     */
    private static String stream() {
        Tide tide = Tide.create(4);
        check(tide != null && tide.ownMotion(), "Tide did not take the own motion");
        final double pan = 9;
        final int frames = 8;
        int[] pictures = new int[frames];
        for (int k = 0; k < frames; k++) pictures[k] = picture(k * pan);
        int truth = picture((frames - 1.5) * pan);
        long clock = 1_000_000_000L, generated = 0;
        double interpError, holdError;
        try {
            for (int k = 0; k < frames; k++) {
                clock += 33_333_333L;
                check(tide.onRealFrame(tide.classify(pictures[k]), pictures[k], W, H, clock, 8_333_333L) == Tide.NEW_PICTURE, "picture " + k + " not taken as new");
                if (k < frames - 1) {
                    if (tide.interpolates()) {
                        tide.generateAnchor();
                        tide.countAnchorPresented();
                        generated++;
                    }
                    while (tide.hasStep()) {
                        tide.generate();
                        if (!tide.stepWasPicture()) generated++;
                    }
                }
            }
            check(tide.interpolates() && tide.plannedRefreshes() == 4, "plan: interpolates " + tide.interpolates() + ", refreshes " + tide.plannedRefreshes());
            int middle = tide.benchInterp(0.5f);
            byte[] want = read(truth), got = read(middle), held = read(pictures[frames - 1]);
            interpError = meanError(got, want);
            holdError = meanError(held, want);
        } finally {
            tide.close();
            GLES31.glDeleteTextures(frames, pictures, 0);
            GLES31.glDeleteTextures(1, new int[]{truth}, 0);
        }
        check(generated > 0, "no step generated");
        check(interpError < holdError * 0.5, "interpolation error " + interpError + " not under half of holding's " + holdError);
        return String.format(Locale.ROOT, "stream %dx%d 30 fps on 120 Hz, own motion: %d frames generated; halfway frame mean error %.2f of 255 (holding the picture %.2f)%n",
                W, H, generated, interpError, holdError);
    }

    private static double meanError(byte[] a, byte[] b) {
        // Inner pixels: the picture's edges have no content to bring in
        long sum = 0, n = 0;
        for (int y = 32; y < H - 32; y++) for (int x = 32; x < W - 32; x++) for (int c = 0; c < 3; c++) {
            int i = (y * W + x) * 4 + c;
            sum += Math.abs((a[i] & 0xFF) - (b[i] & 0xFF));
            n++;
        }
        return sum / (double) n;
    }

    private static byte[] read(int texture) {
        int[] id = new int[1];
        GLES31.glGenFramebuffers(1, id, 0);
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, id[0]);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, texture, 0);
        ByteBuffer pixels = ByteBuffer.allocateDirect(W * H * 4);
        GLES31.glReadPixels(0, 0, W, H, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, pixels);
        GLES31.glDeleteFramebuffers(1, id, 0);
        byte[] out = new byte[W * H * 4];
        pixels.get(out);
        return out;
    }

    private static float[] readField(int texture, int w, int h) {
        int[] id = new int[1];
        GLES31.glGenFramebuffers(1, id, 0);
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, id[0]);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, texture, 0);
        FloatBuffer pixels = ByteBuffer.allocateDirect(w * h * 16).order(ByteOrder.nativeOrder()).asFloatBuffer();
        GLES31.glReadPixels(0, 0, w, h, GLES31.GL_RGBA, GLES31.GL_FLOAT, pixels);
        int error = GLES31.glGetError();
        GLES31.glDeleteFramebuffers(1, id, 0);
        check(error == GLES31.GL_NO_ERROR, "field read 0x" + Integer.toHexString(error));
        float[] out = new float[w * h * 2];
        for (int i = 0; i < w * h; i++) {
            out[i * 2] = pixels.get(i * 4);
            out[i * 2 + 1] = pixels.get(i * 4 + 1);
        }
        return out;
    }

    /** An R8 luma texture of [luma] (0-1, rows from the first texture row). */
    private static int lumaTexture(float[] luma, int w, int h) {
        ByteBuffer pixels = ByteBuffer.allocateDirect(w * h);
        for (float v : luma) pixels.put((byte) Math.round(v * 255f));
        pixels.position(0);
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, id[0]);
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, GLES30.GL_R8, w, h);
        GLES31.glPixelStorei(GLES31.GL_UNPACK_ALIGNMENT, 1);
        GLES31.glTexSubImage2D(GLES31.GL_TEXTURE_2D, 0, 0, 0, w, h, GLES30.GL_RED, GLES31.GL_UNSIGNED_BYTE, pixels);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_LINEAR);
        return id[0];
    }

    /** An RGBA picture of the scene moved right by [dx] picture px (the luma scene at twice its size, tinted). */
    private static int picture(double dx) {
        ByteBuffer pixels = ByteBuffer.allocateDirect(W * H * 4);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            float v = scene((x - dx) / 2.0, y / 2.0);
            pixels.put((byte) Math.round(v * 255f)).put((byte) Math.round(v * 200f + 30f)).put((byte) Math.round((1f - v) * 255f)).put((byte) 255);
        }
        pixels.position(0);
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, id[0]);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, GLES31.GL_RGBA8, W, H);
        GLES31.glTexSubImage2D(GLES31.GL_TEXTURE_2D, 0, 0, 0, W, H, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, pixels);
        return id[0];
    }

    /** Smooth value noise at three scales (TideFlowTest's scene). */
    private static float scene(double x, double y) {
        return 0.15f + 0.45f * noise(x, y, 9, 1) + 0.3f * noise(x, y, 4, 2) + 0.1f * noise(x, y, 23, 3);
    }

    private static float noise(double x, double y, int cell, int seed) {
        double fx = x / cell, fy = y / cell;
        int ix = (int) Math.floor(fx), iy = (int) Math.floor(fy);
        double tx = fx - ix, ty = fy - iy;
        tx = tx * tx * (3 - 2 * tx);
        ty = ty * ty * (3 - 2 * ty);
        return (float) ((hash(ix, iy, seed) * (1 - tx) + hash(ix + 1, iy, seed) * tx) * (1 - ty)
                + (hash(ix, iy + 1, seed) * (1 - tx) + hash(ix + 1, iy + 1, seed) * tx) * ty);
    }

    private static double hash(int x, int y, int seed) {
        int n = x * 374761393 + y * 668265263 + seed * 1442695041;
        n = (n ^ (n >>> 13)) * 1274126177;
        n ^= n >>> 16;
        return (n & 1023) / 1023.0;
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
