package com.limelight.binding.video;

import android.content.Context;
import android.opengl.GLES31;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * DELOS Pearl, the upscaler (#116; owner 2026-12-11: our own edge-adaptive upscaler, steered per pixel by a tiny net).
 * GLES passes, each the GLSL twin of a step of {@link PearlFilter}, {@link NacreNet} or {@link PearlSteps}, the CPU
 * references that explain them:
 * <ol>
 *     <li>{@link #DEBLOCK} at the stream's size: smooths the decoder's 8 px block borders on flat content; {@link #MEAN}
 *     then makes the luma of its mip level {@link PearlFilter#CLARITY_LEVEL} for the net's features and the still
 *     blend;</li>
 *     <li>{@link #NET_FEATURES}, {@link #NET_CONTEXT} and {@link #NET_HEADS} at half the stream's size: the net, which
 *     looks at a few pixels around each 2x2 block and writes Pearl's parameters there (RGBA16F);</li>
 *     <li>{@link #MIX}, {@link #CDEF_STATS}, {@link #CDEF_DIR} and {@link #SMOOTH} at the stream's size: the deblocking, the CDEF-like
 *     smoothing next to edges and a light smoothing, as much as the net picks; {@link #MEAN} then makes the clarity's
 *     local mean of the smoothed picture, {@link #CHANGE} where the picture stayed still;</li>
 *     <li>{@link #DETAIL} at the stream's size: the sharpen and the clarity lift behind the noise gate, at the net's
 *     strengths plus what the Sharpness setting adds, the net's residual and the still blend; {@link #CARRY} the detail
 *     carry while DELOS Tide's motion is there;</li>
 *     <li>{@link #UPSCALE} into the caller's framebuffer: the edge-adaptive 12-tap upscale (with {@link #GRAIN_MEASURE}
 *     and {@link #GRAIN_DETECT} before it while the grain is on).</li>
 * </ol>
 * The net's weights are {@link NacreNet#WEIGHTS} (in a debug build gq1's while {@link PearlNetSwitch} asks for it): they
 * become the net shaders' constants here, when Pearl starts; layer 1's bias, with the stream's bit rate, the upscale's
 * scale and Pearl's output height folded in, is set every frame. Pearl keeps its last
 * stream-size result and the deblocked picture's 4 px means for the next picture's still blend and carry (two of each,
 * in turn), and forgets them when the stream's size, its orientation, the HDR state, the Sharpness or the net's strength
 * changes.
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
    static final String CDEF_STATS = "delos/pearl_cdef_stats.frag";
    static final String CDEF_DIR = "delos/pearl_cdef_dir.frag";
    static final String SMOOTH = "delos/pearl_smooth.frag";
    static final String CHANGE = "delos/pearl_change.frag";
    static final String DETAIL = "delos/pearl_detail.frag";
    static final String CARRY = "delos/pearl_carry.frag";
    static final String GRAIN_MEASURE = "delos/pearl_grain_measure.frag";
    static final String GRAIN_DETECT = "delos/pearl_grain_detect.frag";
    static final String UPSCALE = "delos/pearl_upscale.frag";

    /** The line of the detail and upscale shaders where the steps that are on define their code (PearlSteps). */
    static final String OPTIONS = "// PEARL_STEP_OPTIONS";

    private static final String VERTEX = "#version 310 es\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); }";

    // The textures' formats: the stream pictures' (RGBA8, RGBA16F for ten-bit video); the deblock mix's (RGB10_A2, two
    // more bits: the mix falls between code values; RGBA16F for ten-bit video); RGBA16F; R16F; RGBA8 (the CDEF codes)
    private static final int FORMAT_STREAM = 0, FORMAT_MIX = 1, FORMAT_RGBA16F = 2, FORMAT_R16F = 3, FORMAT_RGBA8 = 4;

    /**
     * One picture's inputs of Pearl's steps ({@link PearlSteps}), filled by the caller before each {@link #render}: the
     * stream's quantiser and DELOS Tide's motion.
     */
    static final class Frame {
        /** The stream's mean quantiser step ({@link StreamQp#meanQstep}; 0: unknown, the quantiser's steps off). */
        float meanQstep;
        /** The drawn picture's own quantiser step (0: unknown); used only by {@link PearlSteps#PEARL_QP_GATE_EXP}. */
        float qstep;
        /** DELOS Tide runs: the result's luma is kept, so the next picture can carry detail. */
        boolean tide;
        /** The same game picture as Pearl's last one (Tide's refinement): the carry runs without motion. */
        boolean samePicture;
        /**
         * Tide's motion field of its newest pair (0: none, no carry unless {@link #samePicture}): x, y per cell in
         * Tide's luma pixels, times {@link #motionScaleX}, {@link #motionScaleY} the motion back to Pearl's last
         * picture in stream pixels (Tide.pearlMotion).
         */
        int motion;
        float motionScaleX, motionScaleY;

        /** Steps without the stream's quantiser or Tide (the dump and the bench of a headless picture). */
        void clear() {
            meanQstep = qstep = 0f;
            tide = samePicture = false;
            motion = 0;
            motionScaleX = motionScaleY = 0f;
        }
    }

    private final boolean tenBit;
    private final NacreNet net;
    /** The net this Pearl runs ({@link PearlNetSwitch}: Nacre 2, or in a debug build its faithful variant or gq1). */
    final int netChoice;
    // Layer 1's bias of this frame (NacreNet.l1Bias)
    private final float[] l1Bias;
    private final String[] names = {DEBLOCK, MEAN, NET_FEATURES, NET_CONTEXT, NET_HEADS, MIX, CDEF_STATS, CDEF_DIR, SMOOTH,
            CHANGE, DETAIL, CARRY, GRAIN_MEASURE, GRAIN_DETECT, UPSCALE};
    private final int[] programs = new int[names.length];
    private final int deblockProgram, meanProgram, featuresProgram, contextProgram, headsProgram, mixProgram, statsProgram,
            cdefProgram, smoothProgram, changeProgram, detailProgram, carryProgram, measureProgram, detectProgram, upscaleProgram;
    private final int deblockTopRowLast, deblockQpScale, featuresTopRowLast, featuresHdr, featuresL1Bias, mixTopRowLast,
            statsTopRowLast, smoothTopRowLast, smoothCdefStrength, detailTopRowLast, detailSharpness, detailNetStrength,
            detailQpScale, detailDeband, detailStillBlend, detailStillT, carryMotionOn, carryMotionScale, carryWeight,
            carryT, detectGrainQ, upscaleScale, upscaleGrainAmplitude, upscaleGrainOffset;
    // A framebuffer per picture drawn into (the net's with all their textures), attached once per stream size: the
    // deblocked picture, the smoothed one's mean, the deblocked one's (two, in turn), the mix, the smoothed picture, the
    // CDEF codes and cell statistics, the change, the net's three, the result (two, in turn; alone and with its luma), the detail pass's
    // picture before the carry, the grain's two
    private final int[] framebuffers = new int[19];
    private final int deblockedTarget, meanTarget, mixedTarget, smoothedTarget, cdefTarget, statsTarget, changeTarget, featuresTarget,
            contextTarget, headsTarget, scratchTarget, measureTarget, smearTarget;
    private final int[] meanDeblockedTarget = new int[2], pictureTarget = new int[2], pictureLumaTarget = new int[2];
    private int deblocked, mixed, smoothed, codes, cellStats, cellCross, change, scratch, scratchLuma, measures, smear, grainTile;
    private final int[] pictures = new int[2], lumas = new int[2], meansDeblocked = new int[2];
    // The luma of mip level CLARITY_LEVEL of the smoothed picture for the clarity
    private int mean;
    // The net's half-size textures: two layers of up to eight channels, the heads (deblock, smoothing, detail, gate), the
    // clarity head and the residual heads
    private int features0, features1, context0, context1, parameters, clarity, residual;
    private int streamWidth, streamHeight, meanWidth, meanHeight;
    // The history: which of the two results is the last one, whether it (with its means) and its luma may be used, and
    // what it was drawn with
    private int last;
    private boolean history, historyLuma;
    private boolean lastTopRowLast, lastHdr;
    private float lastSharpness, lastStrength;
    // Pearl's picture number: the grain's offset
    private int picture;
    // Told each pass's name before it runs and null after the last: PearlGpuInstrumentation's per-pass timing; null in
    // the app
    interface PassMarks { void pass(String name); }
    PassMarks marks;

    private void mark(String name) { if (marks != null) marks.pass(name); }

    /**
     * {@code tenBit}: the stream copy is ten-bit video (RGBA16F), so the stream-size pictures keep that precision.
     * {@code netChoice}: the net to run ({@link PearlNetSwitch#NACRE}; the faithful variant and gq1 in debug builds only).
     */
    Pearl(Context app, boolean tenBit, int netChoice) throws IOException {
        this.tenBit = tenBit;
        this.netChoice = netChoice;
        requireFloatColorBuffers();
        net = NacreNet.parse(asset(app, PearlNetSwitch.weights(netChoice)));
        l1Bias = new float[net.channels];
        String weights = net.glsl();
        // The deband's and the grain's code only while they are on: unused, it still costs the detail pass registers
        String options = OPTIONS + (PearlSteps.DEBAND_K > 0f ? "\n#define PEARL_DEBAND" : "")
                + (PearlSteps.GRAIN_AMPLITUDE > 0f ? "\n#define PEARL_GRAIN" : "");
        try {
            for (int i = 0; i < names.length; i++)
                programs[i] = DelosOutput.program(VERTEX, asset(app, names[i]).replace(NacreNet.MARKER, weights)
                        .replace(OPTIONS, options));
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
        statsProgram = programs[6];
        cdefProgram = programs[7];
        smoothProgram = programs[8];
        changeProgram = programs[9];
        detailProgram = programs[10];
        carryProgram = programs[11];
        measureProgram = programs[12];
        detectProgram = programs[13];
        upscaleProgram = programs[14];
        samplers(deblockProgram, "source");
        samplers(meanProgram, "picture");
        samplers(featuresProgram, "deblocked", "mean");
        samplers(contextProgram, "layer0", "layer1");
        samplers(headsProgram, "layer0", "layer1");
        samplers(mixProgram, "source", "deblocked", "parameters");
        samplers(statsProgram, "mixed");
        samplers(cdefProgram, "stats", "crossTerm");
        samplers(smoothProgram, "mixed", "parameters", "cdef");
        samplers(changeProgram, "now", "before");
        samplers(detailProgram, "source", "parameters", "clarity", "residual", "mean", "previous", "change");
        samplers(carryProgram, "detailed", "lumaNow", "lumaBefore", "motion");
        samplers(measureProgram, "picture");
        samplers(detectProgram, "measures");
        samplers(upscaleProgram, "source", "grainTile", "smear");
        deblockTopRowLast = GLES31.glGetUniformLocation(deblockProgram, "topRowLast");
        deblockQpScale = GLES31.glGetUniformLocation(deblockProgram, "qpScale");
        featuresTopRowLast = GLES31.glGetUniformLocation(featuresProgram, "topRowLast");
        featuresHdr = GLES31.glGetUniformLocation(featuresProgram, "hdr");
        featuresL1Bias = GLES31.glGetUniformLocation(featuresProgram, "l1Bias");
        mixTopRowLast = GLES31.glGetUniformLocation(mixProgram, "topRowLast");
        statsTopRowLast = GLES31.glGetUniformLocation(statsProgram, "topRowLast");
        smoothTopRowLast = GLES31.glGetUniformLocation(smoothProgram, "topRowLast");
        smoothCdefStrength = GLES31.glGetUniformLocation(smoothProgram, "cdefStrength");
        detailTopRowLast = GLES31.glGetUniformLocation(detailProgram, "topRowLast");
        detailSharpness = GLES31.glGetUniformLocation(detailProgram, "sharpness");
        detailNetStrength = GLES31.glGetUniformLocation(detailProgram, "netStrength");
        detailQpScale = GLES31.glGetUniformLocation(detailProgram, "qpScale");
        detailDeband = GLES31.glGetUniformLocation(detailProgram, "debandThreshold");
        detailStillBlend = GLES31.glGetUniformLocation(detailProgram, "stillBlend");
        detailStillT = GLES31.glGetUniformLocation(detailProgram, "stillT");
        carryMotionOn = GLES31.glGetUniformLocation(carryProgram, "motionOn");
        carryMotionScale = GLES31.glGetUniformLocation(carryProgram, "motionScale");
        carryWeight = GLES31.glGetUniformLocation(carryProgram, "carryWeight");
        carryT = GLES31.glGetUniformLocation(carryProgram, "carryT");
        detectGrainQ = GLES31.glGetUniformLocation(detectProgram, "grainQ");
        upscaleScale = GLES31.glGetUniformLocation(upscaleProgram, "scale");
        upscaleGrainAmplitude = GLES31.glGetUniformLocation(upscaleProgram, "grainAmplitude");
        upscaleGrainOffset = GLES31.glGetUniformLocation(upscaleProgram, "grainOffset");
        GLES31.glGenFramebuffers(framebuffers.length, framebuffers, 0);
        deblockedTarget = framebuffers[0];
        meanTarget = framebuffers[1];
        meanDeblockedTarget[0] = framebuffers[2];
        meanDeblockedTarget[1] = framebuffers[3];
        mixedTarget = framebuffers[4];
        smoothedTarget = framebuffers[5];
        cdefTarget = framebuffers[6];
        changeTarget = framebuffers[7];
        featuresTarget = framebuffers[8];
        contextTarget = framebuffers[9];
        headsTarget = framebuffers[10];
        pictureTarget[0] = framebuffers[11];
        pictureTarget[1] = framebuffers[12];
        pictureLumaTarget[0] = framebuffers[13];
        pictureLumaTarget[1] = framebuffers[14];
        scratchTarget = framebuffers[15];
        measureTarget = framebuffers[16];
        smearTarget = framebuffers[17];
        statsTarget = framebuffers[18];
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
     * {@link #FORMAT_MIX}, {@link #FORMAT_RGBA16F}, {@link #FORMAT_R16F}, {@link #FORMAT_RGBA8}), read linearly between
     * its texels when {@code linear}. texelFetch reads ignore the filter.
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
        else if (format == FORMAT_RGBA8)
            GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, GLES31.GL_RGBA8, w, h, 0, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, null);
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
        scratch = texture(scratch, w, h, FORMAT_STREAM, false);
        scratchLuma = texture(scratchLuma, w, h, FORMAT_R16F, false);
        for (int i = 0; i < 2; i++) {
            pictures[i] = texture(pictures[i], w, h, FORMAT_STREAM, false);
            lumas[i] = texture(lumas[i], w, h, FORMAT_R16F, false);
        }
        int wb = (w + PearlSteps.CDEF_BLOCK - 1) / PearlSteps.CDEF_BLOCK, hb = (h + PearlSteps.CDEF_BLOCK - 1) / PearlSteps.CDEF_BLOCK;
        codes = texture(codes, wb, hb, FORMAT_RGBA8, false);
        cellStats = texture(cellStats, 2 * wb, 2 * hb, FORMAT_RGBA16F, false);
        cellCross = texture(cellCross, 2 * wb, 2 * hb, FORMAT_R16F, false);
        // Mip level CLARITY_LEVEL's size: each level half the last, rounded down, at least 1
        meanWidth = w;
        meanHeight = h;
        for (int k = 0; k < PearlFilter.CLARITY_LEVEL; k++) {
            meanWidth = Math.max(1, meanWidth / 2);
            meanHeight = Math.max(1, meanHeight / 2);
        }
        mean = texture(mean, meanWidth, meanHeight, FORMAT_R16F, true);
        for (int i = 0; i < 2; i++) meansDeblocked[i] = texture(meansDeblocked[i], meanWidth, meanHeight, FORMAT_R16F, true);
        change = texture(change, meanWidth, meanHeight, FORMAT_R16F, true);
        int hw = NacreNet.half(w), hh = NacreNet.half(h);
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
        attach(cdefTarget, codes);
        attach(statsTarget, cellStats, cellCross);
        attach(changeTarget, change);
        attach(featuresTarget, features0, features1);
        attach(contextTarget, context0, context1);
        attach(headsTarget, parameters, clarity, residual);
        attach(scratchTarget, scratch, scratchLuma);
        for (int i = 0; i < 2; i++) {
            attach(meanDeblockedTarget[i], meansDeblocked[i]);
            attach(pictureTarget[i], pictures[i]);
            attach(pictureLumaTarget[i], pictures[i], lumas[i]);
        }
        if (PearlSteps.GRAIN_AMPLITUDE > 0f) {
            measures = texture(measures, hw, hh, FORMAT_RGBA16F, false);
            smear = texture(smear, hw, hh, FORMAT_R16F, true);
            attach(measureTarget, measures);
            attach(smearTarget, smear);
            if (grainTile == 0) grainTile = grainTile();
        }
        history = historyLuma = false;
    }

    /** The grain tile ({@link PearlSteps#grainTile}) as an R16F texture. */
    private int grainTile() {
        int tile = texture(0, PearlSteps.GRAIN_TILE, PearlSteps.GRAIN_TILE, FORMAT_R16F, false);
        float[] values = PearlSteps.grainTile();
        ByteBuffer data = ByteBuffer.allocateDirect(values.length * 4).order(ByteOrder.nativeOrder());
        for (float v : values) data.putFloat(v);
        data.position(0);
        GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D, 0, GLES31.GL_R16F, PearlSteps.GRAIN_TILE, PearlSteps.GRAIN_TILE, 0,
                GLES31.GL_RED, GLES31.GL_FLOAT, data);
        return tile;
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

    /** The luma of mip level CLARITY_LEVEL of {@code picture} into {@code target}. */
    private void mean(int target, int picture) {
        drawInto(target, meanWidth, meanHeight);
        GLES31.glUseProgram(meanProgram);
        bind(picture);
        draw();
    }

    /**
     * Upscales the stream picture {@code source} ({@code w} x {@code h}) into the framebuffer {@code outputFramebuffer} of
     * {@code outW} x {@code outH}. {@code topRowLast}: the picture's top row is the texture's last row (where the decoder's
     * block grid starts). {@code sharpness}: the Sharpness setting, 0..1. {@code strength}: the net's strength
     * ({@link NacreNet#strength} of the stream's and the display's heights). {@code hdr}: the stream is HDR video.
     * {@code qn}: the net's bit-rate input ({@link PearlQuality#qn}); the scale input follows from the sizes.
     * {@code frame}: the steps' inputs of this picture.
     */
    void render(int source, int w, int h, boolean topRowLast, int outputFramebuffer, int outW, int outH, float sharpness,
                float strength, boolean hdr, float qn, Frame frame) {
        if (w != streamWidth || h != streamHeight) {
            allocate(w, h);
            streamWidth = w;
            streamHeight = h;
        }
        sharpness = Math.max(0f, Math.min(1f, sharpness));
        // The previous result is this picture's history only while what Pearl draws did not change
        if (topRowLast != lastTopRowLast || hdr != lastHdr || sharpness != lastSharpness || strength != lastStrength)
            history = historyLuma = false;
        lastTopRowLast = topRowLast;
        lastHdr = hdr;
        lastSharpness = sharpness;
        lastStrength = strength;
        int next = 1 - last;
        float sigma = PearlSteps.sigma(frame.meanQstep);
        float qpScale = PearlSteps.qpScale(frame.qstep, frame.meanQstep, PearlSteps.PEARL_QP_GATE_EXP);
        float cdefStrength = PearlSteps.cdefStrength(frame.meanQstep, PearlSteps.CDEF_STRENGTH);
        boolean still = history && sigma > 0f && PearlSteps.STILL_BLEND > 0f;
        boolean carry = frame.tide && history && historyLuma && sigma > 0f && PearlSteps.CARRY_WEIGHT > 0f
                && (frame.samePicture || frame.motion != 0);
        int flipped = topRowLast ? 1 : 0;
        int hw = NacreNet.half(w), hh = NacreNet.half(h);
        GLES31.glDisable(GLES31.GL_BLEND);

        mark("deblock");
        drawInto(deblockedTarget, w, h);
        GLES31.glUseProgram(deblockProgram);
        bind(source);
        GLES31.glUniform1i(deblockTopRowLast, flipped);
        GLES31.glUniform1f(deblockQpScale, qpScale);
        draw();
        // Three flushes hand the passes so far to the GPU while the next ones are issued: each pass costs the driver
        // about as much CPU time as a small pass costs the GPU, and without them the GPU would start only when the frame
        // is complete (Adreno 740: a frame's latency 0.5-1.1 ms shorter, PearlGpuInstrumentation, 2026-12-12)
        GLES31.glFlush();

        mark("deblock mean");
        mean(meanDeblockedTarget[next], deblocked);

        mark("net features");
        drawInto(featuresTarget, hw, hh);
        GLES31.glUseProgram(featuresProgram);
        bind(deblocked, meansDeblocked[next]);
        GLES31.glUniform1i(featuresTopRowLast, flipped);
        GLES31.glUniform1f(featuresHdr, hdr ? 1f : 0f);
        GLES31.glUniform1fv(featuresL1Bias, l1Bias.length, net.l1Bias(qn, NacreNet.sn(outH, h), NacreNet.on(outH), l1Bias), 0);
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

        if (cdefStrength > 0f) {
            int wb = (w + PearlSteps.CDEF_BLOCK - 1) / PearlSteps.CDEF_BLOCK, hb = (h + PearlSteps.CDEF_BLOCK - 1) / PearlSteps.CDEF_BLOCK;
            mark("cdef cells");
            drawInto(statsTarget, 2 * wb, 2 * hb);
            GLES31.glUseProgram(statsProgram);
            bind(mixed);
            GLES31.glUniform1i(statsTopRowLast, flipped);
            draw();
            mark("cdef directions");
            drawInto(cdefTarget, wb, hb);
            GLES31.glUseProgram(cdefProgram);
            bind(cellStats, cellCross);
            draw();
        }

        mark("smooth");
        drawInto(smoothedTarget, w, h);
        GLES31.glUseProgram(smoothProgram);
        bind(mixed, parameters, codes);
        GLES31.glUniform1i(smoothTopRowLast, flipped);
        GLES31.glUniform1f(smoothCdefStrength, cdefStrength);
        draw();
        GLES31.glFlush();

        mark("smooth mean");
        mean(meanTarget, smoothed);

        if (still) {
            mark("change");
            drawInto(changeTarget, meanWidth, meanHeight);
            GLES31.glUseProgram(changeProgram);
            bind(meansDeblocked[next], meansDeblocked[last]);
            draw();
        }

        mark("detail");
        // The detail pass draws the result, with its luma while Tide runs, or the carry's input
        if (carry) drawInto(scratchTarget, w, h);
        else drawInto(frame.tide ? pictureLumaTarget[next] : pictureTarget[next], w, h);
        GLES31.glUseProgram(detailProgram);
        bind(smoothed, parameters, clarity, residual, mean, pictures[last], change);
        GLES31.glUniform1i(detailTopRowLast, flipped);
        GLES31.glUniform1f(detailSharpness, sharpness);
        GLES31.glUniform1f(detailNetStrength, strength);
        GLES31.glUniform1f(detailQpScale, qpScale);
        GLES31.glUniform1f(detailDeband, PearlSteps.debandThreshold(frame.meanQstep, PearlSteps.DEBAND_K));
        GLES31.glUniform1f(detailStillBlend, still ? PearlSteps.STILL_BLEND : 0f);
        GLES31.glUniform1f(detailStillT, PearlSteps.STILL_T * sigma);
        draw();

        if (carry) {
            mark("carry");
            drawInto(pictureLumaTarget[next], w, h);
            GLES31.glUseProgram(carryProgram);
            bind(scratch, scratchLuma, lumas[last], frame.motion != 0 ? frame.motion : scratchLuma);
            GLES31.glUniform1i(carryMotionOn, frame.samePicture || frame.motion == 0 ? 0 : 1);
            GLES31.glUniform2f(carryMotionScale, frame.motionScaleX, frame.motionScaleY);
            GLES31.glUniform1f(carryWeight, PearlSteps.CARRY_WEIGHT);
            GLES31.glUniform1f(carryT, PearlSteps.CARRY_AGREE * sigma);
            draw();
        }

        boolean grain = PearlSteps.GRAIN_AMPLITUDE > 0f;
        if (grain) {
            mark("grain");
            drawInto(measureTarget, hw, hh);
            GLES31.glUseProgram(measureProgram);
            bind(pictures[next]);
            draw();
            drawInto(smearTarget, hw, hh);
            GLES31.glUseProgram(detectProgram);
            bind(measures);
            GLES31.glUniform1f(detectGrainQ, PearlSteps.grainQ(frame.meanQstep));
            draw();
        }

        mark("upscale");
        drawInto(outputFramebuffer, outW, outH);
        GLES31.glUseProgram(upscaleProgram);
        bind(pictures[next], grainTile, smear);
        GLES31.glUniform2f(upscaleScale, (float) w / outW, (float) h / outH);
        GLES31.glUniform1f(upscaleGrainAmplitude, grain ? PearlSteps.GRAIN_AMPLITUDE : 0f);
        int[] offset = PearlSteps.grainOffset(picture);
        GLES31.glUniform2i(upscaleGrainOffset, offset[0], offset[1]);
        draw();
        mark(null);
        last = next;
        history = true;
        historyLuma = frame.tide;
        picture++;
    }

    /** The net's strength for a stream of {@code streamHeight} shown {@code outputHeight} tall ({@link NacreNet#strength}). */
    float strength(int streamHeight, int outputHeight) { return net.strength(streamHeight, outputHeight); }

    void release() {
        for (int p : programs) GLES31.glDeleteProgram(p);
        int[] textures = {deblocked, mixed, smoothed, codes, cellStats, cellCross, change, scratch, scratchLuma, measures, smear, grainTile, mean,
                pictures[0], pictures[1], lumas[0], lumas[1], meansDeblocked[0], meansDeblocked[1], features0, features1,
                context0, context1, parameters, clarity, residual};
        GLES31.glDeleteTextures(textures.length, textures, 0);
        GLES31.glDeleteFramebuffers(framebuffers.length, framebuffers, 0);
    }
}
