package com.limelight.binding.video;

import android.content.Context;
import android.opengl.GLES31;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * DELOS Pearl, the upscaler (#116; owner 2026-12-11: our own edge-adaptive upscaler, which replaced the FSRCNNX network).
 * Three GLES passes, each the GLSL twin of a step of {@link PearlFilter}, the CPU reference that explains them:
 * <ol>
 *     <li>{@link #DEBLOCK} at the stream's size: smooths the decoder's 8 px block borders on flat content; its mip
 *     levels up to {@link PearlFilter#CLARITY_LEVEL} are then generated for the clarity's local mean;</li>
 *     <li>{@link #DETAIL} at the stream's size: Sharpen only's filter and the clarity lift behind the noise gate, at the
 *     strengths the Sharpness setting picks;</li>
 *     <li>{@link #UPSCALE} into the caller's framebuffer: the edge-adaptive 12-tap upscale.</li>
 * </ol>
 * Values stay in the stream's encoding (SDR gamma or HDR PQ/HLG code values); the two intermediate pictures are RGBA8 for
 * SDR, as the study's measurements used, and RGBA16F for ten-bit video, like the stream copy.
 */
final class Pearl {
    static final String DEBLOCK = "delos/pearl_deblock.frag";
    static final String DETAIL = "delos/pearl_detail.frag";
    static final String UPSCALE = "delos/pearl_upscale.frag";

    private static final String VERTEX = "#version 310 es\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); }";

    private final boolean tenBit;
    private final int deblockProgram, deblockSource, deblockTopRowLast;
    private final int detailProgram, detailSource, detailStrength, detailClarity;
    private final int upscaleProgram, upscaleSource, upscaleScale;
    private final int framebuffer;
    private int deblocked, detailed;
    private int streamWidth, streamHeight;

    /** {@code tenBit}: the stream copy is ten-bit video (RGBA16F), so the intermediates keep that precision. */
    Pearl(Context app, boolean tenBit) throws IOException {
        this.tenBit = tenBit;
        int deblock = 0, detail = 0, upscale;
        try {
            deblock = DelosOutput.program(VERTEX, asset(app, DEBLOCK));
            detail = DelosOutput.program(VERTEX, asset(app, DETAIL));
            upscale = DelosOutput.program(VERTEX, asset(app, UPSCALE));
        } catch (IOException | RuntimeException e) {
            if (deblock != 0) GLES31.glDeleteProgram(deblock);
            if (detail != 0) GLES31.glDeleteProgram(detail);
            throw e;
        }
        deblockProgram = deblock;
        detailProgram = detail;
        upscaleProgram = upscale;
        deblockSource = GLES31.glGetUniformLocation(deblockProgram, "source");
        deblockTopRowLast = GLES31.glGetUniformLocation(deblockProgram, "topRowLast");
        detailSource = GLES31.glGetUniformLocation(detailProgram, "source");
        detailStrength = GLES31.glGetUniformLocation(detailProgram, "strength");
        detailClarity = GLES31.glGetUniformLocation(detailProgram, "clarity");
        upscaleSource = GLES31.glGetUniformLocation(upscaleProgram, "source");
        upscaleScale = GLES31.glGetUniformLocation(upscaleProgram, "scale");
        int[] id = new int[1];
        GLES31.glGenFramebuffers(1, id, 0);
        framebuffer = id[0];
    }

    private static String asset(Context app, String name) throws IOException {
        try (InputStream input = app.getAssets().open(name); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int n; (n = input.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
            return bytes.toString(StandardCharsets.UTF_8.name());
        }
    }

    /**
     * (Re)allocates {@code texture} (0: a new one) at the given size in the intermediates' format. {@code mipmapped}:
     * the texture gets mip levels up to {@link PearlFilter#CLARITY_LEVEL} (made by glGenerateMipmap) and is read
     * linearly between their texels; texelFetch reads ignore that.
     */
    private int intermediate(int texture, int w, int h, boolean mipmapped) {
        if (texture == 0) {
            int[] id = new int[1];
            GLES31.glGenTextures(1, id, 0);
            texture = id[0];
        }
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, texture);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER,
                mipmapped ? GLES31.GL_LINEAR_MIPMAP_NEAREST : GLES31.GL_NEAREST);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, mipmapped ? GLES31.GL_LINEAR : GLES31.GL_NEAREST);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAX_LEVEL, mipmapped ? PearlFilter.CLARITY_LEVEL : 0);
        GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, tenBit ? GLES31.GL_RGBA16F : GLES31.GL_RGBA8, w, h, 0,
                GLES31.GL_RGBA, tenBit ? GLES31.GL_HALF_FLOAT : GLES31.GL_UNSIGNED_BYTE, null);
        return texture;
    }

    private void drawInto(int texture, int w, int h) {
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0, GLES31.GL_TEXTURE_2D, texture, 0);
        GLES31.glViewport(0, 0, w, h);
    }

    /**
     * Upscales the stream picture {@code source} ({@code w} x {@code h}) into the framebuffer {@code outputFramebuffer} of
     * {@code outW} x {@code outH}. {@code topRowLast}: the picture's top row is the texture's last row (where the decoder's
     * block grid starts). {@code sharpness}: the Sharpness setting, 0..1.
     */
    void render(int source, int w, int h, boolean topRowLast, int outputFramebuffer, int outW, int outH, float sharpness) {
        if (w != streamWidth || h != streamHeight) {
            deblocked = intermediate(deblocked, w, h, true);
            detailed = intermediate(detailed, w, h, false);
            streamWidth = w;
            streamHeight = h;
        }
        GLES31.glDisable(GLES31.GL_BLEND);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);

        drawInto(deblocked, w, h);
        GLES31.glUseProgram(deblockProgram);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, source);
        GLES31.glUniform1i(deblockSource, 0);
        GLES31.glUniform1i(deblockTopRowLast, topRowLast ? 1 : 0);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);

        drawInto(detailed, w, h);
        GLES31.glUseProgram(detailProgram);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, deblocked);
        GLES31.glGenerateMipmap(GLES31.GL_TEXTURE_2D);
        GLES31.glUniform1i(detailSource, 0);
        GLES31.glUniform1f(detailStrength, PearlFilter.detailStrength(sharpness));
        GLES31.glUniform1f(detailClarity, PearlFilter.clarityAmount(sharpness));
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);

        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, outputFramebuffer);
        GLES31.glViewport(0, 0, outW, outH);
        GLES31.glUseProgram(upscaleProgram);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, detailed);
        GLES31.glUniform1i(upscaleSource, 0);
        GLES31.glUniform2f(upscaleScale, (float) w / outW, (float) h / outH);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4);
    }

    void release() {
        GLES31.glDeleteProgram(deblockProgram);
        GLES31.glDeleteProgram(detailProgram);
        GLES31.glDeleteProgram(upscaleProgram);
        if (deblocked != 0) GLES31.glDeleteTextures(1, new int[]{deblocked}, 0);
        if (detailed != 0) GLES31.glDeleteTextures(1, new int[]{detailed}, 0);
        GLES31.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
    }
}
