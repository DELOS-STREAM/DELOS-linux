package com.limelight.binding.video;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES31;
import android.opengl.GLUtils;
import android.os.Bundle;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The DELOS Tide bench's dump tool (#171, stage 0): runs today's {@link Tide} headlessly over pictures pushed from the
 * bench and writes what it makes, so today's Tide is measured exactly, including the Qualcomm driver's closed parts.
 *
 * <p>Input in the app's external files folder: {@code tide/frames/<n>.png} and {@code tide/cases.txt}, one case per line:
 * {@code id z a b intervalMs t} (z, a, b picture names: the pair (a, b) with z before it, so the pre-shift has a previous field).
 * Output in {@code tide/out/}: {@code <id>_driver.png}, {@code <id>_warp.png} (the newest pair extrapolated by t times the pair's
 * damping, as the device would), {@code <id>_interp.png} (the interpolation between a and b at t), {@code <id>_field.bin} (the warp's field: int width, int height, then x, y floats per block in
 * luma px, row by row from the first texture row, which is the top row of the uploaded picture) and {@code meta.csv}. Run: {@code adb shell am instrument -w
 * io.github.meitoncz.delos.debug/com.limelight.binding.video.TideDumpInstrumentation}.
 */
public final class TideDumpInstrumentation extends Instrumentation {
    private static final long PERIOD_NS = 8_333_333L;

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
            report.append(dump(new File(getTargetContext().getExternalFilesDir(null), "tide")));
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

    private static String dump(File dir) throws IOException {
        File frames = new File(dir, "frames"), out = new File(dir, "out");
        check(out.isDirectory() || out.mkdirs(), "output folder");
        Tide generator = Tide.create(2);
        check(generator != null, "the driver offers neither frame extrapolation nor motion estimation");
        int[] fb = new int[1];
        GLES31.glGenFramebuffers(1, fb, 0);
        int cases = 0;
        long clock = 1_000_000_000L;
        try (BufferedReader in = new BufferedReader(new FileReader(new File(dir, "cases.txt")));
             PrintWriter meta = new PrintWriter(new File(out, "meta.csv"))) {
            meta.println("id,damping,t_used,field_w,field_h,luma_w,luma_h,block_x,block_y,preshift,driver,warp");
            for (String line; (line = in.readLine()) != null; ) {
                String[] f = line.trim().split("\\s+");
                if (f.length < 6) continue;
                String id = f[0];
                long interval = (long) (Double.parseDouble(f[4]) * 1e6);
                float t = Float.parseFloat(f[5]);
                clock += 10_000_000_000L; // a gap: the generator starts a new pair
                int z = load(new File(frames, f[1] + ".png")), a = load(new File(frames, f[2] + ".png")), b = load(new File(frames, f[3] + ".png"));
                int w = width, h = height;
                generator.onRealFrame(generator.classify(z), z, w, h, clock, PERIOD_NS);
                generator.onRealFrame(generator.classify(a), a, w, h, clock + interval, PERIOD_NS);
                if (generator.benchHasWarp()) generator.benchWarp(1f); // the field of (z, a): the pre-shift of the next pair
                generator.onRealFrame(generator.classify(b), b, w, h, clock + interval * 2, PERIOD_NS);
                float used = t * generator.benchDamping();
                if (generator.benchHasDriver()) save(generator.benchDriver(used), w, h, fb[0], new File(out, id + "_driver.png"));
                int[] info = {0, 0, 0, 0, 0, 0, 0};
                if (generator.benchHasWarp()) {
                    save(generator.benchWarp(used), w, h, fb[0], new File(out, id + "_warp.png"));
                    save(generator.benchInterp(t), w, h, fb[0], new File(out, id + "_interp.png"));
                    float[] field = generator.benchField();
                    info = generator.benchFieldInfo();
                    try (DataOutputStream s = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(new File(out, id + "_field.bin"))))) {
                        s.writeInt(info[0]);
                        s.writeInt(info[1]);
                        for (float v : field) s.writeFloat(v);
                    }
                }
                meta.println(id + "," + generator.benchDamping() + "," + used + "," + info[0] + "," + info[1] + "," + info[2] + "," + info[3]
                        + "," + info[4] + "," + info[5] + "," + info[6] + "," + (generator.benchHasDriver() ? 1 : 0) + "," + (generator.benchHasWarp() ? 1 : 0));
                GLES31.glDeleteTextures(3, new int[]{z, a, b}, 0);
                cases++;
            }
        } finally {
            generator.close();
            GLES31.glDeleteFramebuffers(1, fb, 0);
        }
        return "Tide dump: " + cases + " cases\n";
    }

    private static int width, height;

    private static int load(File png) {
        Bitmap bitmap = BitmapFactory.decodeFile(png.getPath());
        check(bitmap != null, "picture " + png);
        width = bitmap.getWidth();
        height = bitmap.getHeight();
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, id[0]);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        // Immutable RGBA8 storage like the output stage's SDR texture, so the generator's copies match its format
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, GLES31.GL_RGBA8, width, height);
        GLUtils.texSubImage2D(GLES31.GL_TEXTURE_2D, 0, 0, 0, bitmap);
        bitmap.recycle();
        return id[0];
    }

    private static void save(int texture, int w, int h, int fb, File png) throws IOException {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, fb);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, texture, 0);
        ByteBuffer pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
        GLES31.glReadPixels(0, 0, w, h, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, pixels);
        check(GLES31.glGetError() == GLES31.GL_NO_ERROR, "read back " + png.getName());
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        pixels.position(0);
        bitmap.copyPixelsFromBuffer(pixels);
        try (FileOutputStream s = new FileOutputStream(png)) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, s); }
        bitmap.recycle();
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
