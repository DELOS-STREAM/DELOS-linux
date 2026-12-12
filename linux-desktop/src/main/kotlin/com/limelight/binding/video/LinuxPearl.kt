// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.desktop.nativeapi.LinuxGl

/**
 * DELOS Pearl on the desktop's GL, ported 1:1 from Android's Pearl.java (its passes, sizes, formats, uniforms and flushes; the
 * line references below are Pearl.java's). The shaders are Android's assets ([LinuxGlPrograms] swaps only their version line), the
 * net's weights become their constants as on Android ([PearlNet.glsl]), and layer 1's bias carries the frame's bit rate and scale
 * ([PearlNet.l1Bias]). [PearlFilter] and [PearlNet] are the CPU references, shared with Android unchanged. Runs in the GL context
 * current on the calling thread; every texture and program belongs to it.
 */
internal class LinuxPearl(private val tenBit: Boolean) {
    private val net: PearlNet = PearlNet.parse(LinuxGlPrograms.asset(PearlNet.WEIGHTS))
    // Layer 1's bias of this frame (PearlNet.l1Bias)
    private val l1Bias = FloatArray(net.channels)
    private val programs = IntArray(9)
    private val deblockProgram: Int
    private val meanProgram: Int
    private val featuresProgram: Int
    private val contextProgram: Int
    private val headsProgram: Int
    private val mixProgram: Int
    private val smoothProgram: Int
    private val detailProgram: Int
    private val upscaleProgram: Int
    private val deblockTopRowLast: Int
    private val featuresTopRowLast: Int
    private val featuresHdr: Int
    private val featuresL1Bias: Int
    private val mixTopRowLast: Int
    private val smoothTopRowLast: Int
    private val detailTopRowLast: Int
    private val detailSharpness: Int
    private val detailNetStrength: Int
    private val upscaleScale: Int
    // A framebuffer per picture drawn into (the net's with all their textures), attached once per stream size (Pearl.java:61-64)
    private val framebuffers = IntArray(8)
    private var deblocked = 0
    private var mixed = 0
    private var smoothed = 0
    private var detailed = 0
    private var mean = 0
    private var features0 = 0
    private var features1 = 0
    private var context0 = 0
    private var context1 = 0
    private var parameters = 0
    private var clarity = 0
    private var residual = 0
    private var streamWidth = 0
    private var streamHeight = 0
    private var meanWidth = 0
    private var meanHeight = 0
    // An attribute-less draw needs a vertex array of its own in a core context (Android's GLES draws without one)
    private val vertexArray: Int

    /** Told each pass's name before it runs and null after the last (Pearl.java:72-77): the bench's per-pass timing. */
    var marks: ((String?) -> Unit)? = null

    private fun mark(name: String?) { marks?.invoke(name) }

    init {
        requireFloatColorBuffers()
        val weights = net.glsl()
        val names = arrayOf(DEBLOCK, MEAN, NET_FEATURES, NET_CONTEXT, NET_HEADS, MIX, SMOOTH, DETAIL, UPSCALE)
        try {
            for (i in names.indices) programs[i] = LinuxGlPrograms.program(VERTEX, LinuxGlPrograms.asset(names[i]).replace(PearlNet.MARKER, weights))
        } catch (e: RuntimeException) {
            for (p in programs) if (p != 0) LinuxGl.glDeleteProgram(p)
            throw e
        }
        deblockProgram = programs[0]
        meanProgram = programs[1]
        featuresProgram = programs[2]
        contextProgram = programs[3]
        headsProgram = programs[4]
        mixProgram = programs[5]
        smoothProgram = programs[6]
        detailProgram = programs[7]
        upscaleProgram = programs[8]
        samplers(deblockProgram, "source")
        samplers(meanProgram, "picture")
        samplers(featuresProgram, "deblocked", "mean")
        samplers(contextProgram, "layer0", "layer1")
        samplers(headsProgram, "layer0", "layer1")
        samplers(mixProgram, "source", "deblocked", "parameters")
        samplers(smoothProgram, "mixed", "parameters")
        samplers(detailProgram, "source", "parameters", "clarity", "residual", "mean")
        samplers(upscaleProgram, "source")
        deblockTopRowLast = LinuxGl.glGetUniformLocation(deblockProgram, "topRowLast")
        featuresTopRowLast = LinuxGl.glGetUniformLocation(featuresProgram, "topRowLast")
        featuresHdr = LinuxGl.glGetUniformLocation(featuresProgram, "hdr")
        featuresL1Bias = LinuxGl.glGetUniformLocation(featuresProgram, "l1Bias")
        mixTopRowLast = LinuxGl.glGetUniformLocation(mixProgram, "topRowLast")
        smoothTopRowLast = LinuxGl.glGetUniformLocation(smoothProgram, "topRowLast")
        detailTopRowLast = LinuxGl.glGetUniformLocation(detailProgram, "topRowLast")
        detailSharpness = LinuxGl.glGetUniformLocation(detailProgram, "sharpness")
        detailNetStrength = LinuxGl.glGetUniformLocation(detailProgram, "netStrength")
        upscaleScale = LinuxGl.glGetUniformLocation(upscaleProgram, "scale")
        for (i in framebuffers.indices) framebuffers[i] = LinuxGl.glGenFramebuffer()
        vertexArray = LinuxGl.glGenVertexArray()
    }

    private val deblockedTarget get() = framebuffers[0]
    private val meanTarget get() = framebuffers[1]
    private val mixedTarget get() = framebuffers[2]
    private val smoothedTarget get() = framebuffers[3]
    private val detailedTarget get() = framebuffers[4]
    private val featuresTarget get() = framebuffers[5]
    private val contextTarget get() = framebuffers[6]
    private val headsTarget get() = framebuffers[7]

    /**
     * The upscaled picture: [source] ([w] × [h], a GL_TEXTURE_2D) into [outputFramebuffer] ([outW] × [outH]), as Pearl.render
     * (Pearl.java:261-341). [topRowLast]: the picture's top row is the texture's last row (where the decoder's block grid starts).
     * [sharpness]: the Sharpness setting, 0..1. [strength]: the net's strength ([PearlNet.strength] of the stream's and the
     * display's heights). [hdr]: HDR video. [qn]: the net's bit-rate input ([PearlQuality.qn]).
     */
    fun render(source: Int, w: Int, h: Int, topRowLast: Boolean, outputFramebuffer: Int, outW: Int, outH: Int, sharpness: Float,
               strength: Float, hdr: Boolean, qn: Float) {
        if (w != streamWidth || h != streamHeight) {
            allocate(w, h)
            streamWidth = w
            streamHeight = h
        }
        val flipped = if (topRowLast) 1 else 0
        val hw = PearlNet.half(w)
        val hh = PearlNet.half(h)
        LinuxGl.glBindVertexArray(vertexArray)
        LinuxGl.glDisable(LinuxGl.GL_BLEND)

        mark("deblock")
        drawInto(deblockedTarget, w, h)
        LinuxGl.glUseProgram(deblockProgram)
        bind(source)
        LinuxGl.glUniform1i(deblockTopRowLast, flipped)
        draw()
        // Pearl.java:278-281: hand the passes so far to the GPU while the next ones are issued
        LinuxGl.glFlush()

        mark("deblock mean")
        mean(deblocked)

        mark("net features")
        drawInto(featuresTarget, hw, hh)
        LinuxGl.glUseProgram(featuresProgram)
        bind(deblocked, mean)
        LinuxGl.glUniform1i(featuresTopRowLast, flipped)
        LinuxGl.glUniform1f(featuresHdr, if (hdr) 1f else 0f)
        LinuxGl.glUniform1fv(featuresL1Bias, l1Bias.size, net.l1Bias(qn, PearlNet.sn(outH, h), l1Bias))
        draw()

        mark("net context")
        drawInto(contextTarget, hw, hh)
        LinuxGl.glUseProgram(contextProgram)
        bind(features0, features1)
        draw()

        mark("net heads")
        drawInto(headsTarget, hw, hh)
        LinuxGl.glUseProgram(headsProgram)
        bind(context0, context1)
        draw()
        LinuxGl.glFlush()

        mark("mix")
        drawInto(mixedTarget, w, h)
        LinuxGl.glUseProgram(mixProgram)
        bind(source, deblocked, parameters)
        LinuxGl.glUniform1i(mixTopRowLast, flipped)
        draw()

        mark("smooth")
        drawInto(smoothedTarget, w, h)
        LinuxGl.glUseProgram(smoothProgram)
        bind(mixed, parameters)
        LinuxGl.glUniform1i(smoothTopRowLast, flipped)
        draw()
        LinuxGl.glFlush()

        mark("smooth mean")
        mean(smoothed)

        mark("detail")
        drawInto(detailedTarget, w, h)
        LinuxGl.glUseProgram(detailProgram)
        bind(smoothed, parameters, clarity, residual, mean)
        LinuxGl.glUniform1i(detailTopRowLast, flipped)
        LinuxGl.glUniform1f(detailSharpness, sharpness.coerceIn(0f, 1f))
        LinuxGl.glUniform1f(detailNetStrength, strength)
        draw()

        mark("upscale")
        drawInto(outputFramebuffer, outW, outH)
        LinuxGl.glUseProgram(upscaleProgram)
        bind(detailed)
        LinuxGl.glUniform2f(upscaleScale, w.toFloat() / outW, h.toFloat() / outH)
        draw()
        mark(null)
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
    }

    fun release() {
        for (p in programs) LinuxGl.glDeleteProgram(p)
        for (texture in intArrayOf(deblocked, mixed, smoothed, detailed, mean, features0, features1, context0, context1, parameters, clarity, residual)) {
            if (texture != 0) LinuxGl.glDeleteTexture(texture)
        }
        for (framebuffer in framebuffers) LinuxGl.glDeleteFramebuffer(framebuffer)
        LinuxGl.glDeleteVertexArray(vertexArray)
    }

    /**
     * (Re)allocates [texture] (0: a new one) at the given size in [format], read linearly between its texels when [linear]
     * (Pearl.java:158-186).
     */
    private fun texture(texture: Int, w: Int, h: Int, format: Int, linear: Boolean): Int {
        val id = if (texture == 0) LinuxGl.glGenTexture() else texture
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, id)
        val filter = if (linear) LinuxGl.GL_LINEAR else LinuxGl.GL_NEAREST
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MIN_FILTER, filter)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAG_FILTER, filter)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_S, LinuxGl.GL_CLAMP_TO_EDGE)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_T, LinuxGl.GL_CLAMP_TO_EDGE)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAX_LEVEL, 0)
        when {
            format == FORMAT_R16F ->
                LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_R16F, w, h, LinuxGl.GL_RED, LinuxGl.GL_HALF_FLOAT)
            format == FORMAT_MIX && !tenBit ->
                LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGB10_A2, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_INT_2_10_10_10_REV)
            format == FORMAT_RGBA16F || tenBit ->
                LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA16F, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_HALF_FLOAT)
            else -> LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA8, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_BYTE)
        }
        return id
    }

    /** Attaches [textures] to [target]'s colour attachments 0, 1, ... and checks it can be drawn into (Pearl.java:188-199). */
    private fun attach(target: Int, vararg textures: Int) {
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, target)
        val buffers = IntArray(textures.size) { LinuxGl.GL_COLOR_ATTACHMENT0 + it }
        for (i in textures.indices) LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, buffers[i], LinuxGl.GL_TEXTURE_2D, textures[i], 0)
        LinuxGl.glDrawBuffers(buffers)
        check(LinuxGl.glCheckFramebufferStatus(LinuxGl.GL_FRAMEBUFFER) == LinuxGl.GL_FRAMEBUFFER_COMPLETE) { "DELOS Pearl framebuffer" }
    }

    private fun allocate(w: Int, h: Int) {
        deblocked = texture(deblocked, w, h, FORMAT_STREAM, true)
        mixed = texture(mixed, w, h, FORMAT_MIX, true)
        smoothed = texture(smoothed, w, h, FORMAT_STREAM, true)
        detailed = texture(detailed, w, h, FORMAT_STREAM, false)
        // Mip level CLARITY_LEVEL's size: each level half the last, rounded down, at least 1
        meanWidth = w
        meanHeight = h
        repeat(PearlFilter.CLARITY_LEVEL) {
            meanWidth = maxOf(1, meanWidth / 2)
            meanHeight = maxOf(1, meanHeight / 2)
        }
        mean = texture(mean, meanWidth, meanHeight, FORMAT_R16F, true)
        val hw = PearlNet.half(w)
        val hh = PearlNet.half(h)
        features0 = texture(features0, hw, hh, FORMAT_RGBA16F, false)
        features1 = texture(features1, hw, hh, FORMAT_RGBA16F, false)
        context0 = texture(context0, hw, hh, FORMAT_RGBA16F, false)
        context1 = texture(context1, hw, hh, FORMAT_RGBA16F, false)
        parameters = texture(parameters, hw, hh, FORMAT_RGBA16F, true)
        clarity = texture(clarity, hw, hh, FORMAT_R16F, true)
        residual = texture(residual, hw, hh, FORMAT_RGBA16F, false)
        attach(deblockedTarget, deblocked)
        attach(meanTarget, mean)
        attach(mixedTarget, mixed)
        attach(smoothedTarget, smoothed)
        attach(detailedTarget, detailed)
        attach(featuresTarget, features0, features1)
        attach(contextTarget, context0, context1)
        attach(headsTarget, parameters, clarity, residual)
    }

    /** The luma of mip level CLARITY_LEVEL of [picture] into [mean]. */
    private fun mean(picture: Int) {
        drawInto(meanTarget, meanWidth, meanHeight)
        LinuxGl.glUseProgram(meanProgram)
        bind(picture)
        draw()
    }

    companion object {
        const val DEBLOCK = "delos/pearl_deblock.frag"
        const val MEAN = "delos/pearl_mean.frag"
        const val NET_FEATURES = "delos/pearl_net_features.frag"
        const val NET_CONTEXT = "delos/pearl_net_context.frag"
        const val NET_HEADS = "delos/pearl_net_heads.frag"
        const val MIX = "delos/pearl_mix.frag"
        const val SMOOTH = "delos/pearl_smooth.frag"
        const val DETAIL = "delos/pearl_detail.frag"
        const val UPSCALE = "delos/pearl_upscale.frag"

        /** Pearl.java:44-45. */
        const val VERTEX = "#version 310 es\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); }"

        // The textures' formats (Pearl.java:47-49)
        private const val FORMAT_STREAM = 0
        private const val FORMAT_MIX = 1
        private const val FORMAT_RGBA16F = 2
        private const val FORMAT_R16F = 3

        /** RGBA16F and R16F colour buffers: core since OpenGL 3.0 (Pearl.java:132-142 asks the same of OpenGL ES). */
        private fun requireFloatColorBuffers() {
            check(LinuxGl.glGetInteger(LinuxGl.GL_MAJOR_VERSION) >= 3) { "DELOS Pearl needs float colour buffers" }
        }

        /** Binds the program's samplers, in order, to texture units 0, 1, ... */
        private fun samplers(program: Int, vararg names: String) {
            LinuxGl.glUseProgram(program)
            for (i in names.indices) LinuxGl.glUniform1i(LinuxGl.glGetUniformLocation(program, names[i]), i)
        }

        private fun drawInto(target: Int, w: Int, h: Int) {
            LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, target)
            LinuxGl.glViewport(0, 0, w, h)
        }

        /** Binds [textures] to texture units 0, 1, ... (no sampler objects: the textures' own filters, as on Android). */
        private fun bind(vararg textures: Int) {
            for (i in textures.indices.reversed()) {
                LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0 + i)
                LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, textures[i])
                LinuxGl.glBindSampler(i, 0)
            }
        }

        private fun draw() = LinuxGl.glDrawArrays(LinuxGl.GL_TRIANGLE_STRIP, 0, 4)
    }
}
