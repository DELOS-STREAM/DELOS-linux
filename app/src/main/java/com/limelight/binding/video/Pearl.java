package com.limelight.binding.video;

import android.content.Context;
import android.opengl.GLES31;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * DELOS Pearl, the upscaler (#116; owner 2026-12-11: our own edge-adaptive upscaler, steered per pixel by a tiny net).
 * Seven GLES passes, each the GLSL twin of a step of {@link PearlFilter} or {@link PearlNet}, the CPU references that
 * explain them:
 * <ol>
 *     <li>{@link #DEBLOCK} at the stream's size: smooths the decoder's 8 px block borders on flat content; its mip
 *     levels up to {@link PearlFilter#CLARITY_LEVEL} are then generated for the net's features;</li>
 *     <li>{@link #NET_FEATURES}, {@link #NET_CONTEXT} and {@link #NET_HEADS} at half the stream's size: the net, which
 *     looks at a few pixels around each 2x2 block and writes Pearl's parameters there (RGBA16F);</li>
 *     <li>{@link #SMOOTH} at the stream's size: the deblocking and a light smoothing, as much as the net picks; its mip
 *     levels are generated for the clarity's local mean;</li>
 *     <li>{@link #DETAIL} at the stream's size: the sharpen and the clarity lift behind the noise gate, at the net's
 *     strengths plus what the Sharpness setting adds, and the net's residual;</li>
 *     <li>{@link #UPSCALE} into the caller's framebuffer: the edge-adaptive 12-tap upscale.</li>
 * </ol>
 * The net's weights are {@link PearlNet#WEIGHTS}: they become the net shaders' constants here, when Pearl starts.
 * Values stay in the stream's encoding (SDR gamma or HDR PQ/HLG code values); the stream-size pictures are RGBA8 for SDR,
 * as the study's measurements used, and RGBA16F for ten-bit video, like the stream copy. The net's half-size textures
 * are RGBA16F, so Pearl needs float colour buffers (OpenGL ES 3.2 or EXT_color_buffer_half_float / _float).
 */
final class Pearl {
    static final String DEBLOCK = "delos/pearl_deblock.frag";
    static final String NET_FEATURES = "delos/pearl_net_features.frag";
    static final String NET_CONTEXT = "delos/pearl_net_context.frag";
    static final String NET_HEADS = "delos/pearl_net_heads.frag";
    static final String SMOOTH = "delos/pearl_smooth.frag";
    static final String DETAIL = "delos/pearl_detail.frag";
    static final String UPSCALE = "delos/pearl_upscale.frag";

    private static final String VERTEX = "#version 310 es\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); }";

    private final boolean tenBit;
    private final int[] programs = new int[7];
    private final int deblockProgram, featuresProgram, contextProgram, headsProgram, smoothProgram, detailProgram, upscaleProgram;
    private final int deblockTopRowLast, featuresTopRowLast, featuresHdr, smoothTopRowLast, detailTopRowLast, detailSharpness;
    private final int upscaleScale;
    private final int framebuffer, featuresFramebuffer, contextFramebuffer, headsFramebuffer;
    private int deblocked, smoothed, detailed;
    // The net's half-size textures: two layers of up to eight channels, the heads (deblock, smoothing, detail, gate), the
    // clarity head and the residual heads
    private int features0, features1, context0, context1, parameters, clarity, residual;
    private int streamWidth, streamHeight;

    /** {@code tenBit}: the stream copy is ten-bit video (RGBA16F), so the stream-size pictures keep that precision. */
    Pearl(Context app, boolean tenBit) throws IOException {
        this.tenBit = tenBit;
        requireFloatColorBuffers();
        String weights = PearlNet.parse(asset(app, PearlNet.WEIGHTS)).glsl();
        String[] names = {DEBLOCK, NET_FEATURES, NET_CONTEXT, NET_HEADS, SMOOTH, DETAIL, UPSCALE};
        try {
            for (int i = 0; i < names.length; i++)
                programs[i] = DelosOutput.program(VERTEX, asset(app, names[i]).replace(PearlNet.MARKER, weights));
        } catch (IOException | RuntimeException e) {
            for (int p : programs) if (p != 0) GLES31.glDeleteProgram(p);
            throw e;
        }
        deblockProgram = programs[0];
        featuresProgram = programs[1];
        contextProgram = programs[2];
        headsProgram = programs[3];
        smoothProgram = programs[4];
        detailProgram = programs[5];
        upscaleProgram = programs[6];
        samplers(deblockProgram, "source");
        samplers(featuresProgram, "deblocked");
        samplers(contextProgram, "layer0", "layer1");
        samplers(headsProgram, "layer0", "layer1");
        samplers(smoothProgram, "source", "deblocked", "parameters");
        samplers(detailProgram, "source", "parameters", "clarity", "residual");
        samplers(upscaleProgram, "source");
        deblockTopRowLast = GLES31.glGetUniformLocation(deblockProgram, "topRowLast");
        featuresTopRowLast = GLES31.glGetUniformLocation(featuresProgram, "topRowLast");
        featuresHdr = GLES31.glGetUniformLocation(featuresProgram, "hdr");
        smoothTopRowLast = GLES31.glGetUniformLocation(smoothProgram, "topRowLast");
        detailTopRowLast = GLES31.glGetUniformLocation(detailProgram, "topRowLast");
        detailSharpness = GLES31.glGetUniformLocation(detailProgram, "sharpness");
        upscaleScale = GLES31.glGetUniformLocation(upscaleProgram, "scale");
        int[] id = new int[4];
        GLES31.glGenFramebuffers(4, id, 0);
        framebuffer = id[0];
        featuresFramebuffer = id[1];
        contextFramebuffer = id[2];
        headsFramebuffer = id[3];
    }

    /** The net renders into RGBA16F: core in OpenGL ES 3.2, an extension before. */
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
     * (Re)allocates {@code texture} (0: a new one) at the given size: {@code half} textures are the net's RGBA16F,
     * read linearly between their texels when {@code linear}; the others the stream pictures' format, with mip levels up
     * to {@link PearlFilter#CLARITY_LEVEL} (made by glGenerateMipmap, read linearly between their texels) when
     * {@code mipmapped}. texelFetch reads ignore the filters.
     */
    private int texture(int texture, int w, int h, boolean half, boolean linear, boolean mipmapped) {
        if (texture == 0) {
            int[] id = new int[1];
            GLES31.glGenTextures(1, id, 0);
            texture = id[0];
        }
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, texture);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER,
                mipmapped ? GLES31.GL_LINEAR_MIPMAP_NEAREST : linear ? GLES31.GL_LINEAR : GLES31.GL_NEAREST);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER,
                mipmapped || linear ? GLES31.GL_LINEAR : GLES31.GL_NEAREST);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAX_LEVEL, mipmapped ? PearlFilter.CLARITY_LEVEL : 0);
        boolean float16 = half || tenBit;
        GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, float16 ? GLES31.GL_RGBA16F : GLES31.GL_RGBA8, w, h, 0,
                GLES31.GL_RGBA, float16 ? GLES31.GL_HALF_FLOAT : GLES31.GL_UNSIGNED_BYTE, null);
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
        deblocked = texture(deblocked, w, h, false, false, true);
        smoothed = texture(smoothed, w, h, false, false, true);
        detailed = texture(detailed, w, h, false, false, false);
        int hw = PearlNet.half(w), hh = PearlNet.half(h);
        features0 = texture(features0, hw, hh, true, false, false);
        features1 = texture(features1, hw, hh, true, false, false);
        context0 = texture(context0, hw, hh, true, false, false);
        context1 = texture(context1, hw, hh, true, false, false);
        parameters = texture(parameters, hw, hh, true, true, false);
        clarity = texture(clarity, hw, hh, true, true, false);
        residual = texture(residual, hw, hh, true, false, false);
        attach(featuresFramebuffer, features0, features1);
        attach(contextFramebuffer, context0, context1);
        attach(headsFramebuffer, parameters, clarity, residual);
    }

    private void drawInto(int texture, int w, int h) {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, texture, 0);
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

    /**
     * Upscales the stream picture {@code source} ({@code w} x {@code h}) into the framebuffer {@code outputFramebuffer} of
     * {@code outW} x {@code outH}. {@code topRowLast}: the picture's top row is the texture's last row (where the decoder's
     * block grid starts). {@code sharpness}: the Sharpness setting, 0..1. {@code hdr}: the stream is HDR video.
     */
    void render(int source, int w, int h, boolean topRowLast, int outputFramebuffer, int outW, int outH, float sharpness,
                boolean hdr) {
        if (w != streamWidth || h != streamHeight) {
            allocate(w, h);
            streamWidth = w;
            streamHeight = h;
        }
        int flipped = topRowLast ? 1 : 0;
        int hw = PearlNet.half(w), hh = PearlNet.half(h);
        GLES31.glDisable(GLES31.GL_BLEND);

        drawInto(deblocked, w, h);
        GLES31.glUseProgram(deblockProgram);
        bind(source);
        GLES31.glUniform1i(deblockTopRowLast, flipped);
        draw();

        bind(deblocked);
        GLES31.glGenerateMipmap(GLES31.GL_TEXTURE_2D);
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, featuresFramebuffer);
        GLES31.glViewport(0, 0, hw, hh);
        GLES31.glUseProgram(featuresProgram);
        GLES31.glUniform1i(featuresTopRowLast, flipped);
        GLES31.glUniform1f(featuresHdr, hdr ? 1f : 0f);
        draw();

        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, contextFramebuffer);
        GLES31.glUseProgram(contextProgram);
        bind(features0, features1);
        draw();

        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, headsFramebuffer);
        GLES31.glUseProgram(headsProgram);
        bind(context0, context1);
        draw();

        drawInto(smoothed, w, h);
        GLES31.glUseProgram(smoothProgram);
        bind(source, deblocked, parameters);
        GLES31.glUniform1i(smoothTopRowLast, flipped);
        draw();

        bind(smoothed);
        GLES31.glGenerateMipmap(GLES31.GL_TEXTURE_2D);
        drawInto(detailed, w, h);
        GLES31.glUseProgram(detailProgram);
        bind(smoothed, parameters, clarity, residual);
        GLES31.glUniform1i(detailTopRowLast, flipped);
        GLES31.glUniform1f(detailSharpness, Math.max(0f, Math.min(1f, sharpness)));
        draw();

        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, outputFramebuffer);
        GLES31.glViewport(0, 0, outW, outH);
        GLES31.glUseProgram(upscaleProgram);
        bind(detailed);
        GLES31.glUniform2f(upscaleScale, (float) w / outW, (float) h / outH);
        draw();
    }

    void release() {
        for (int p : programs) GLES31.glDeleteProgram(p);
        int[] textures = {deblocked, smoothed, detailed, features0, features1, context0, context1, parameters, clarity, residual};
        if (deblocked != 0) GLES31.glDeleteTextures(textures.length, textures, 0);
        GLES31.glDeleteFramebuffers(4, new int[]{framebuffer, featuresFramebuffer, contextFramebuffer, headsFramebuffer}, 0);
    }
}
