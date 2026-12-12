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

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Locale;

/**
 * DELOS Pearl's dump tool (#116): runs {@link Pearl} headlessly over pictures pushed to the device and writes what it makes,
 * so the device's output can be compared with the CPU reference ({@link PearlFilter#run}) and the PyTorch Pearl the net
 * was trained through ({@code tools/pearl/pearlnet.py}, {@code run(net, x, hdr, H, W, bpp)}; the net at full strength, 1; Sharpness as NacreNet.params
 * adds it), without the steps of {@link PearlSteps} (no stream quantiser).
 *
 * <p>Input: {@code pearl/in/<name>.png} in the app's external files folder (8-bit RGB, the picture's top row first). Output:
 * {@code pearl/out/<name>_s<sharpness>.png} per Sharpness. Arguments: {@code -e size WxH} (the target size; default twice
 * the picture's), {@code -e sharpness 0,100} (the Sharpness values, percent; this is the default) and {@code -e bpp 0.16}
 * (the stream's bits per pixel the net is told, kept within NacreNet's bounds as in a stream; default 0.16, 20 Mbps at
 * 1080p60). Run: {@code adb shell am instrument -w [-e size 1920x1080] [-e sharpness 0,50,100] [-e bpp 0.3]
 * io.github.meitoncz.delos.debug/com.limelight.binding.video.PearlDumpInstrumentation}.
 */
public final class PearlDumpInstrumentation extends Instrumentation {
    private String size, sharpness;
    private float qn;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        size = arguments != null ? arguments.getString("size") : null;
        sharpness = arguments != null ? arguments.getString("sharpness") : null;
        String bpp = arguments != null ? arguments.getString("bpp") : null;
        qn = PearlQuality.normalised(bpp != null ? Float.parseFloat(bpp) : 0.16f);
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
                report.append(dump(pearl, new File(getTargetContext().getExternalFilesDir(null), "pearl")));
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

    private String dump(Pearl pearl, File dir) throws IOException {
        // A headless picture has no stream quantiser and no frame generation: the steps of PearlSteps stay off
        Pearl.Frame steps = new Pearl.Frame();
        File in = new File(dir, "in"), out = new File(dir, "out");
        check(out.isDirectory() || out.mkdirs(), "output folder");
        File[] pictures = in.listFiles((folder, name) -> name.endsWith(".png"));
        check(pictures != null && pictures.length > 0, "no pictures in " + in);
        Arrays.sort(pictures);
        String[] levels = (sharpness != null ? sharpness : "0,100").split(",");
        StringBuilder report = new StringBuilder();
        int[] id = new int[1];
        GLES31.glGenFramebuffers(1, id, 0);
        int framebuffer = id[0];
        try {
            for (File picture : pictures) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                options.inScaled = false;
                Bitmap bitmap = BitmapFactory.decodeFile(picture.getPath(), options);
                check(bitmap != null, "picture " + picture);
                int w = bitmap.getWidth(), h = bitmap.getHeight(), ow = w * 2, oh = h * 2;
                if (size != null) {
                    String[] wh = size.split("x");
                    ow = Integer.parseInt(wh[0]);
                    oh = Integer.parseInt(wh[1]);
                }
                int source = texture(w, h);
                // The picture's top row is the texture's first row: the block grid starts there
                GLUtils.texSubImage2D(GLES31.GL_TEXTURE_2D, 0, 0, 0, bitmap);
                bitmap.recycle();
                int output = texture(ow, oh);
                GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
                GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, output, 0);
                check(GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER) == GLES31.GL_FRAMEBUFFER_COMPLETE, "output framebuffer");
                String name = picture.getName().substring(0, picture.getName().length() - 4);
                for (String level : levels) {
                    int percent = Integer.parseInt(level.trim());
                    pearl.render(source, w, h, false, framebuffer, ow, oh, percent / 100f, 1f, false, qn, steps);
                    File png = new File(out, String.format(Locale.ROOT, "%s_s%d.png", name, percent));
                    save(framebuffer, ow, oh, png);
                    report.append("Pearl ").append(picture.getName()).append(' ').append(w).append('x').append(h).append(" -> ")
                            .append(png.getName()).append(' ').append(ow).append('x').append(oh).append('\n');
                }
                GLES31.glDeleteTextures(2, new int[]{source, output}, 0);
            }
        } finally {
            GLES31.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
        }
        return report.toString();
    }

    /** RGBA8 storage like the output stage's SDR stream copy. */
    private static int texture(int w, int h) {
        int[] id = new int[1];
        GLES31.glGenTextures(1, id, 0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, id[0]);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_LINEAR);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, GLES31.GL_RGBA8, w, h);
        return id[0];
    }

    private static void save(int framebuffer, int w, int h, File png) throws IOException {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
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
