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
 * Runs DELOS Pearl ({@link Pearl}) headlessly on a device and reports its GPU time per frame for the usual stream sizes,
 * without an Activity, decoder or stream: {@code adb shell am instrument -w <app>/com.limelight.binding.video.PearlGpuInstrumentation}.
 * With {@code -e image <name>.png} it also upscales that picture from the app's external files folder 2x into
 * {@code <name>.pearl.png} beside it, to compare the device's output with the reference implementation.
 */
public final class PearlGpuInstrumentation extends Instrumentation {
    private static final int WARMUP = 10, FRAMES = 60;
    private String image;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        image = arguments != null ? arguments.getString("image") : null;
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
            Pearl pearl = new Pearl(getTargetContext());
            try {
                if (image != null) upscaleImage(report, pearl, new java.io.File(getTargetContext().getExternalFilesDir(null), image));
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

    /** Median and 95th percentile of the wall time of one Pearl frame, the GPU drained after each (glFinish). */
    private static void benchmark(StringBuilder report, Pearl pearl, int w, int h, int ow, int oh) {
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        int source = id[0];
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, source);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_LINEAR);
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
        double[] ms = new double[FRAMES];
        for (int i = 0; i < WARMUP + FRAMES; i++) {
            long start = System.nanoTime();
            pearl.render(source, w, h, framebuffer, ow, oh);
            GLES31.glFinish();
            if (i >= WARMUP) ms[i - WARMUP] = (System.nanoTime() - start) / 1e6;
        }
        check(GLES31.glGetError() == GLES31.GL_NO_ERROR, "GL error");
        Arrays.sort(ms);
        report.append(String.format(java.util.Locale.ROOT, "Pearl %dx%d -> %dx%d: median %.2f ms, p95 %.2f ms%n",
                w, h, ow, oh, ms[FRAMES / 2], ms[FRAMES * 95 / 100]));
        GLES31.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
        GLES31.glDeleteTextures(2, new int[]{source, output}, 0);
    }

    private static void upscaleImage(StringBuilder report, Pearl pearl, java.io.File input) throws java.io.IOException {
        android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeFile(input.getPath());
        check(bitmap != null, "image " + input);
        int w = bitmap.getWidth(), h = bitmap.getHeight(), ow = w * 2, oh = h * 2;
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        int source = id[0];
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, source);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        android.opengl.GLUtils.texImage2D(GLES31.GL_TEXTURE_2D, 0, bitmap, 0);
        GLES31.glGenTextures(1, id, 0);
        int output = id[0];
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, output);
        GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, GLES31.GL_RGBA8, ow, oh, 0, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, null);
        GLES31.glGenFramebuffers(1, id, 0);
        int framebuffer = id[0];
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, output, 0);
        pearl.render(source, w, h, framebuffer, ow, oh);
        ByteBuffer pixels = ByteBuffer.allocateDirect(ow * oh * 4);
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glReadPixels(0, 0, ow, oh, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, pixels);
        check(GLES31.glGetError() == GLES31.GL_NO_ERROR, "GL error");
        android.graphics.Bitmap result = android.graphics.Bitmap.createBitmap(ow, oh, android.graphics.Bitmap.Config.ARGB_8888);
        pixels.position(0);
        result.copyPixelsFromBuffer(pixels);
        java.io.File out = new java.io.File(input.getParent(), input.getName().replace(".png", ".pearl.png"));
        try (java.io.FileOutputStream stream = new java.io.FileOutputStream(out)) {
            result.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream);
        }
        report.append("Pearl image ").append(out.getName()).append(' ').append(ow).append('x').append(oh).append('\n');
        GLES31.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
        GLES31.glDeleteTextures(2, new int[]{source, output}, 0);
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
