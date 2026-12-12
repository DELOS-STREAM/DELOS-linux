package com.limelight.binding.video;

import android.content.Context;
import android.opengl.GLES31;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * DELOS Pearl, the upscaler (#116; owner 2026-12-11: our own edge-adaptive upscaler, steered per pixel by a tiny net).
 * Nine GLES passes, each the GLSL twin of a step of {@link PearlFilter} or {@link PearlNet}, the CPU references that
 * explain them:
 * <ol>
 *     <li>{@link #DEBLOCK} at the stream's size: smooths the decoder's 8 px block borders on flat content; {@link #MEAN}
 *     then makes the luma of its mip level {@link PearlFilter#CLARITY_LEVEL} for the net's features;</li>
 *     <li>{@link #NET_FEATURES}, {@link #NET_CONTEXT} and {@link #NET_HEADS} at half the stream's size: the net, which
 *     looks at a few pixels around each 2x2 block and writes Pearl's parameters there (RGBA16F);</li>
 *     <li>{@link #MIX} and {@link #SMOOTH} at the stream's size: the deblocking and a light smoothing, as much as the
 *     net picks; {@link #MEAN} then makes the clarity's local mean of the smoothed picture;</li>
 *     <li>{@link #DETAIL} at the stream's size: the sharpen and the clarity lift behind the noise gate, at the net's
 *     strengths plus what the Sharpness setting adds, and the net's residual;</li>
 *     <li>{@link #UPSCALE} into the caller's framebuffer: the edge-adaptive 12-tap upscale.</li>
 * </ol>
 * The net's weights are {@link PearlNet#WEIGHTS}: they become the net shaders' constants here, when Pearl starts; layer
 * 1's bias, with the stream's bit rate and the upscale's scale folded in, is set every frame.
 * Values stay in the stream's encoding (SDR gamma or HDR PQ/HLG code values); the stream-size pictures are RGBA8 for SDR,
 * as the study's measurements used, and RGBA16F for ten-bit video, like the stream copy. The deblock mix keeps two more
 * bits (RGB10_A2; the mix falls between code values), the local means are R16F and the net's half-size textures RGBA16F, so Pearl needs
 * float colour buffers (OpenGL ES 3.2 or EXT_color_buffer_half_float / _float).
 */
final class Pearl {
    static final String DEBLOCK = "delos/pearl_deblock.frag";
    static final String MEAN = "delos/pearl_mean.frag";
    static final String NET_FEATURES = "delos/pearl_net_features.frag";
    static final String NET_CONTEXT = "delos/pearl_net_context.frag";
    static final String NET_HEADS = "delos/pearl_net_heads.frag";
    static final String MIX = "delos/pearl_mix.frag";
    static final String SMOOTH = "delos/pearl_smooth.frag";
    static final String DETAIL = "delos/pearl_detail.frag";
    static final String UPSCALE = "delos/pearl_upscale.frag";

    private static final String VERTEX = "#version 310 es\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); }";

    // The textures' formats: the stream pictures' (RGBA8, RGBA16F for ten-bit video); the deblock mix's (RGB10_A2, two
    // more bits: the mix falls between code values; RGBA16F for ten-bit video); RGBA16F; R16F
    private static final int FORMAT_STREAM = 0, FORMAT_MIX = 1, FORMAT_RGBA16F = 2, FORMAT_R16F = 3;

    private final boolean tenBit;
    private final PearlNet net;
    // Layer 1's bias of this frame (PearlNet.l1Bias)
    private final float[] l1Bias;
    private final int[] programs = new int[9];
    private final int deblockProgram, meanProgram, featuresProgram, contextProgram, headsProgram, mixProgram, smoothProgram,
            detailProgram, upscaleProgram;
    private final int deblockTopRowLast, featuresTopRowLast, featuresHdr, featuresL1Bias, mixTopRowLast, smoothTopRowLast,
            detailTopRowLast, detailSharpness, detailNetStrength;
    private final int upscaleScale;
    // A framebuffer per picture drawn into (the net's with all their textures), attached once per stream size
    private final int[] framebuffers = new int[8];
    private final int deblockedTarget, meanTarget, mixedTarget, smoothedTarget, detailedTarget, featuresTarget, contextTarget,
            headsTarget;
    private int deblocked, mixed, smoothed, detailed;
    // The luma of mip level CLARITY_LEVEL of the deblocked picture for the net, then of the smoothed one for the clarity
    private int mean;
    // The net's half-size textures: two layers of up to eight channels, the heads (deblock, smoothing, detail, gate), the
    // clarity head and the residual heads
    private int features0, features1, context0, context1, parameters, clarity, residual;
    private int streamWidth, streamHeight, meanWidth, meanHeight;
    // Told each pass's name before it runs and null after the last: PearlGpuInstrumentation's per-pass timing; null in
    // the app
    interface PassMarks { void pass(String name); }
    PassMarks marks;

    private void mark(String name) { if (marks != null) marks.pass(name); }

    /** {@code tenBit}: the stream copy is ten-bit video (RGBA16F), so the stream-size pictures keep that precision. */
    Pearl(Context app, boolean tenBit) throws IOException {
        this.tenBit = tenBit;
        requireFloatColorBuffers();
        net = PearlNet.parse(asset(app, PearlNet.WEIGHTS));
        l1Bias = new float[net.channels];
        String weights = net.glsl();
        String[] names = {DEBLOCK, MEAN, NET_FEATURES, NET_CONTEXT, NET_HEADS, MIX, SMOOTH, DETAIL, UPSCALE};
        try {
            for (int i = 0; i < names.length; i++)
                programs[i] = DelosOutput.program(VERTEX, asset(app, names[i]).replace(PearlNet.MARKER, weights));
        } catch (IOException | RuntimeException e) {
            for (int p : programs) if (p != 0) GLES31.glDeleteProgram(p);
            throw e;
        }
        deblockProgram = programs[0];
        meanProgram = programs[1];
        featuresProgram = programs[2];
        contextProgram = programs[3];
        headsProgram = programs[4];
        mixProgram = programs[5];
        smoothProgram = programs[6];
        detailProgram = programs[7];
        upscaleProgram = programs[8];
        samplers(deblockProgram, "source");
        samplers(meanProgram, "picture");
        samplers(featuresProgram, "deblocked", "mean");
        samplers(contextProgram, "layer0", "layer1");
        samplers(headsProgram, "layer0", "layer1");
        samplers(mixProgram, "source", "deblocked", "parameters");
        samplers(smoothProgram, "mixed", "parameters");
        samplers(detailProgram, "source", "parameters", "clarity", "residual", "mean");
        samplers(upscaleProgram, "source");
        deblockTopRowLast = GLES31.glGetUniformLocation(deblockProgram, "topRowLast");
        featuresTopRowLast = GLES31.glGetUniformLocation(featuresProgram, "topRowLast");
        featuresHdr = GLES31.glGetUniformLocation(featuresProgram, "hdr");
        featuresL1Bias = GLES31.glGetUniformLocation(featuresProgram, "l1Bias");
        mixTopRowLast = GLES31.glGetUniformLocation(mixProgram, "topRowLast");
        smoothTopRowLast = GLES31.glGetUniformLocation(smoothProgram, "topRowLast");
        detailTopRowLast = GLES31.glGetUniformLocation(detailProgram, "topRowLast");
        detailSharpness = GLES31.glGetUniformLocation(detailProgram, "sharpness");
        detailNetStrength = GLES31.glGetUniformLocation(detailProgram, "netStrength");
        upscaleScale = GLES31.glGetUniformLocation(upscaleProgram, "scale");
        GLES31.glGenFramebuffers(framebuffers.length, framebuffers, 0);
        deblockedTarget = framebuffers[0];
        meanTarget = framebuffers[1];
        mixedTarget = framebuffers[2];
        smoothedTarget = framebuffers[3];
        detailedTarget = framebuffers[4];
        featuresTarget = framebuffers[5];
        contextTarget = framebuffers[6];
        headsTarget = framebuffers[7];
    }

    /** The net and the means render into RGBA16F and R16F: core in OpenGL ES 3.2, an extension before. */
    private static void requireFloatColorBuffers() {
        int[] version = new int[2];
        GLES31.glGetIntegerv(GLES31.GL_MAJOR_VERSION, version, 0);
        GLES31.glGetIntegerv(GLES31.GL_MINOR_VERSION, version, 1);
        String extensions = GLES31.glGetString(GLES31.GL_EXTENSIONS);
        boolean core = version[0] > 3 || (version[0] == 3 && version[1] >= 2);
        if (!core && (extensions == null || !(extensions.contains("GL_EXT_color_buffer_half_float")
                || extensions.contains("GL_EXT_color_buffer_float"))))
            throw new IllegalStateException("DELOS Pearl needs float colour buffers");
    }

    /** Binds the program's samplers, in order, to texture units 0, 1, ... */
    private static void samplers(int program, String... names) {
        GLES31.glUseProgram(program);
        for (int i = 0; i < names.length; i++) GLES31.glUniform1i(GLES31.glGetUniformLocation(program, names[i]), i);
    }

    private static String asset(Context app, String name) throws IOException {
        try (InputStream input = app.getAssets().open(name); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int n; (n = input.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
            return bytes.toString(StandardCharsets.UTF_8.name());
        }
    }

    /**
     * (Re)allocates {@code texture} (0: a new one) at the given size in {@code format} ({@link #FORMAT_STREAM},
     * {@link #FORMAT_MIX}, {@link #FORMAT_RGBA16F}, {@link #FORMAT_R16F}), read linearly between its texels when
     * {@code linear}. texelFetch reads ignore the filter.
     */
    private int texture(int texture, int w, int h, int format, boolean linear) {
        if (texture == 0) {
            int[] id = new int[1];
            GLES31.glGenTextures(1, id, 0);
            texture = id[0];
        }
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, texture);
        int filter = linear ? GLES31.GL_LINEAR : GLES31.GL_NEAREST;
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, filter);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, filter);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAX_LEVEL, 0);
        if (format == FORMAT_R16F)
            GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, GLES31.GL_R16F, w, h, 0, GLES31.GL_RED, GLES31.GL_HALF_FLOAT, null);
        else if (format == FORMAT_MIX && !tenBit)
            GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, GLES31.GL_RGB10_A2, w, h, 0, GLES31.GL_RGBA,
                    GLES31.GL_UNSIGNED_INT_2_10_10_10_REV, null);
        else if (format == FORMAT_RGBA16F || tenBit)
            GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, GLES31.GL_RGBA16F, w, h, 0, GLES31.GL_RGBA, GLES31.GL_HALF_FLOAT, null);
        else
            GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, GLES31.GL_RGBA8, w, h, 0, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, null);
        return texture;
    }

    /** Attaches {@code textures} to {@code target}'s colour attachments 0, 1, ... and checks it can be drawn into. */
    private static void attach(int target, int... textures) {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, target);
        int[] buffers = new int[textures.length];
        for (int i = 0; i < textures.length; i++) {
            buffers[i] = GLES31.GL_COLOR_ATTACHMENT0 + i;
            GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, buffers[i], GLES31.GL_TEXTURE_2D, textures[i], 0);
        }
        GLES31.glDrawBuffers(textures.length, buffers, 0);
        if (GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER) != GLES31.GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("DELOS Pearl framebuffer");
    }

    private void allocate(int w, int h) {
        deblocked = texture(deblocked, w, h, FORMAT_STREAM, true);
        mixed = texture(mixed, w, h, FORMAT_MIX, true);
        smoothed = texture(smoothed, w, h, FORMAT_STREAM, true);
        detailed = texture(detailed, w, h, FORMAT_STREAM, false);
        // Mip level CLARITY_LEVEL's size: each level half the last, rounded down, at least 1
        meanWidth = w;
        meanHeight = h;
        for (int k = 0; k < PearlFilter.CLARITY_LEVEL; k++) {
            meanWidth = Math.max(1, meanWidth / 2);
            meanHeight = Math.max(1, meanHeight / 2);
        }
        mean = texture(mean, meanWidth, meanHeight, FORMAT_R16F, true);
        int hw = PearlNet.half(w), hh = PearlNet.half(h);
        features0 = texture(features0, hw, hh, FORMAT_RGBA16F, false);
        features1 = texture(features1, hw, hh, FORMAT_RGBA16F, false);
        context0 = texture(context0, hw, hh, FORMAT_RGBA16F, false);
        context1 = texture(context1, hw, hh, FORMAT_RGBA16F, false);
        parameters = texture(parameters, hw, hh, FORMAT_RGBA16F, true);
        clarity = texture(clarity, hw, hh, FORMAT_R16F, true);
        residual = texture(residual, hw, hh, FORMAT_RGBA16F, false);
        attach(deblockedTarget, deblocked);
        attach(meanTarget, mean);
        attach(mixedTarget, mixed);
        attach(smoothedTarget, smoothed);
        attach(detailedTarget, detailed);
        attach(featuresTarget, features0, features1);
        attach(contextTarget, context0, context1);
        attach(headsTarget, parameters, clarity, residual);
    }

    private static void drawInto(int target, int w, int h) {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, target);
        GLES31.glViewport(0, 0, w, h);
    }

    /** Binds {@code textures} to texture units 0, 1, ... */
    private static void bind(int... textures) {
        for (int i = textures.length - 1; i >= 0; i--) {
            GLES31.glActiveTexture(GLES31.GL_TEXTURE0 + i);
            GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, textures[i]);
        }
    }

    private static void draw() { GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4); }

    /** The luma of mip level CLARITY_LEVEL of {@code picture} into {@link #mean}. */
    private void mean(int picture) {
        drawInto(meanTarget, meanWidth, meanHeight);
        GLES31.glUseProgram(meanProgram);
        bind(picture);
        draw();
    }

    /**
     * Upscales the stream picture {@code source} ({@code w} x {@code h}) into the framebuffer {@code outputFramebuffer} of
     * {@code outW} x {@code outH}. {@code topRowLast}: the picture's top row is the texture's last row (where the decoder's
     * block grid starts). {@code sharpness}: the Sharpness setting, 0..1. {@code strength}: the net's strength
     * ({@link PearlNet#strength} of the stream's and the display's heights). {@code hdr}: the stream is HDR video.
     * {@code qn}: the net's bit-rate input ({@link PearlQuality#qn}); the scale input follows from the sizes.
     */
    void render(int source, int w, int h, boolean topRowLast, int outputFramebuffer, int outW, int outH, float sharpness,
                float strength, boolean hdr, float qn) {
        if (w != streamWidth || h != streamHeight) {
            allocate(w, h);
            streamWidth = w;
            streamHeight = h;
        }
        int flipped = topRowLast ? 1 : 0;
        int hw = PearlNet.half(w), hh = PearlNet.half(h);
        GLES31.glDisable(GLES31.GL_BLEND);

        mark("deblock");
        drawInto(deblockedTarget, w, h);
        GLES31.glUseProgram(deblockProgram);
        bind(source);
        GLES31.glUniform1i(deblockTopRowLast, flipped);
        draw();
        // Three flushes hand the passes so far to the GPU while the next ones are issued: each pass costs the driver
        // about as much CPU time as a small pass costs the GPU, and without them the GPU would start only when the frame
        // is complete (Adreno 740: a frame's latency 0.5-1.1 ms shorter, PearlGpuInstrumentation, 2026-12-12)
        GLES31.glFlush();

        mark("deblock mean");
        mean(deblocked);

        mark("net features");
        drawInto(featuresTarget, hw, hh);
        GLES31.glUseProgram(featuresProgram);
        bind(deblocked, mean);
        GLES31.glUniform1i(featuresTopRowLast, flipped);
        GLES31.glUniform1f(featuresHdr, hdr ? 1f : 0f);
        GLES31.glUniform1fv(featuresL1Bias, l1Bias.length, net.l1Bias(qn, PearlNet.sn(outH, h), l1Bias), 0);
        draw();

        mark("net context");
        drawInto(contextTarget, hw, hh);
        GLES31.glUseProgram(contextProgram);
        bind(features0, features1);
        draw();

        mark("net heads");
        drawInto(headsTarget, hw, hh);
        GLES31.glUseProgram(headsProgram);
        bind(context0, context1);
        draw();
        GLES31.glFlush();

        mark("mix");
        drawInto(mixedTarget, w, h);
        GLES31.glUseProgram(mixProgram);
        bind(source, deblocked, parameters);
        GLES31.glUniform1i(mixTopRowLast, flipped);
        draw();

        mark("smooth");
        drawInto(smoothedTarget, w, h);
        GLES31.glUseProgram(smoothProgram);
        bind(mixed, parameters);
        GLES31.glUniform1i(smoothTopRowLast, flipped);
        draw();
        GLES31.glFlush();

        mark("smooth mean");
        mean(smoothed);

        mark("detail");
        drawInto(detailedTarget, w, h);
        GLES31.glUseProgram(detailProgram);
        bind(smoothed, parameters, clarity, residual, mean);
        GLES31.glUniform1i(detailTopRowLast, flipped);
        GLES31.glUniform1f(detailSharpness, Math.max(0f, Math.min(1f, sharpness)));
        GLES31.glUniform1f(detailNetStrength, strength);
        draw();

        mark("upscale");
        drawInto(outputFramebuffer, outW, outH);
        GLES31.glUseProgram(upscaleProgram);
        bind(detailed);
        GLES31.glUniform2f(upscaleScale, (float) w / outW, (float) h / outH);
        draw();
        mark(null);
    }

    void release() {
        for (int p : programs) GLES31.glDeleteProgram(p);
        int[] textures = {deblocked, mixed, smoothed, detailed, mean, features0, features1, context0, context1, parameters,
                clarity, residual};
        if (deblocked != 0) GLES31.glDeleteTextures(textures.length, textures, 0);
        GLES31.glDeleteFramebuffers(framebuffers.length, framebuffers, 0);
    }
}
