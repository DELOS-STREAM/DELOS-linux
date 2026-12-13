// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.desktop.nativeapi.LinuxGl

/**
 * DELOS Pearl on the desktop's GL, ported 1:1 from Android's Pearl.java (its passes, sizes, formats, uniforms, history and flushes):
 * the net and the steps around it ([PearlSteps]: the CDEF-like smoothing next to edges, the still blend, the detail carry along DELOS
 * Tide's motion, deband and grain while their strengths are above 0). The shaders are Android's assets ([LinuxGlPrograms] swaps only
 * their version line), the net's weights become their constants as on Android ([NacreNet.glsl]: Nacre, or in a debug build gq1 while
 * [LinuxPearlNetSwitch] asks for it), and layer 1's bias carries the frame's bit rate, scale and Pearl's own output height
 * ([NacreNet.l1Bias]). [PearlFilter], [NacreNet] and [PearlSteps] are the CPU references, shared with
 * Android unchanged. Pearl keeps its last stream-size result and the deblocked picture's 4 px means for the next picture's still blend
 * and carry (two of each, in turn), and forgets them when the stream's size, its orientation, the HDR state, the Sharpness or the
 * net's strength changes. Runs in the GL context current on the calling thread; every texture and program belongs to it.
 */
internal class LinuxPearl(private val tenBit: Boolean, private val net: NacreNet = load(LinuxPearlNetSwitch.NACRE)) {
    /** One picture's inputs of Pearl's steps (Pearl.Frame), filled by the caller before each [render]. */
    class Frame {
        /** The stream's mean quantiser step ([StreamQp.meanQstep]; 0: unknown, the quantiser's steps off). */
        var meanQstep = 0f
        /** The drawn picture's own quantiser step (0: unknown); used only by [PearlSteps.PEARL_QP_GATE_EXP]. */
        var qstep = 0f
        /** DELOS Tide runs: the result's luma is kept, so the next picture can carry detail. */
        var tide = false
        /** The same game picture as Pearl's last one (Tide's refinement): the carry runs without motion. */
        var samePicture = false
        /**
         * Tide's motion field of its newest pair (0: none, no carry unless [samePicture]): x, y per cell in Tide's luma pixels, times
         * [motionScaleX], [motionScaleY] the motion back to Pearl's last picture in stream pixels ([LinuxTide.pearlMotion]).
         */
        var motion = 0
        var motionScaleX = 0f
        var motionScaleY = 0f

        /** Steps without the stream's quantiser or Tide. */
        fun clear() {
            meanQstep = 0f
            qstep = 0f
            tide = false
            samePicture = false
            motion = 0
            motionScaleX = 0f
            motionScaleY = 0f
        }
    }

    // Layer 1's bias of this frame (NacreNet.l1Bias)
    private val l1Bias = FloatArray(net.channels)
    private val names = arrayOf(DEBLOCK, MEAN, NET_FEATURES, NET_CONTEXT, NET_HEADS, MIX, CDEF_STATS, CDEF_DIR, SMOOTH, CHANGE, DETAIL,
        CARRY, GRAIN_MEASURE, GRAIN_DETECT, UPSCALE)
    private val programs = IntArray(names.size)
    private val deblockProgram: Int
    private val meanProgram: Int
    private val featuresProgram: Int
    private val contextProgram: Int
    private val headsProgram: Int
    private val mixProgram: Int
    private val statsProgram: Int
    private val cdefProgram: Int
    private val smoothProgram: Int
    private val changeProgram: Int
    private val detailProgram: Int
    private val carryProgram: Int
    private val measureProgram: Int
    private val detectProgram: Int
    private val upscaleProgram: Int
    private val deblockTopRowLast: Int
    private val deblockQpScale: Int
    private val featuresTopRowLast: Int
    private val featuresHdr: Int
    private val featuresL1Bias: Int
    private val mixTopRowLast: Int
    private val statsTopRowLast: Int
    private val smoothTopRowLast: Int
    private val smoothCdefStrength: Int
    private val detailTopRowLast: Int
    private val detailSharpness: Int
    private val detailNetStrength: Int
    private val detailQpScale: Int
    private val detailDeband: Int
    private val detailStillBlend: Int
    private val detailStillT: Int
    private val carryMotionOn: Int
    private val carryMotionScale: Int
    private val carryWeight: Int
    private val carryT: Int
    private val detectGrainQ: Int
    private val upscaleScale: Int
    private val upscaleGrainAmplitude: Int
    private val upscaleGrainOffset: Int
    // A framebuffer per picture drawn into (the net's with all their textures), attached once per stream size (Pearl.java's list)
    private val framebuffers = IntArray(19)
    private val meanDeblockedTarget = IntArray(2)
    private val pictureTarget = IntArray(2)
    private val pictureLumaTarget = IntArray(2)
    private var deblocked = 0
    private var mixed = 0
    private var smoothed = 0
    private var codes = 0
    private var cellStats = 0
    private var cellCross = 0
    private var change = 0
    private var scratch = 0
    private var scratchLuma = 0
    private var measures = 0
    private var smear = 0
    private var grainTile = 0
    private val pictures = IntArray(2)
    private val lumas = IntArray(2)
    private val meansDeblocked = IntArray(2)
    // The luma of mip level CLARITY_LEVEL of the smoothed picture for the clarity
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
    // The history: which of the two results is the last one, whether it (with its means) and its luma may be used, and what it was
    // drawn with
    private var last = 0
    private var history = false
    private var historyLuma = false
    private var lastTopRowLast = false
    private var lastHdr = false
    private var lastSharpness = 0f
    private var lastStrength = 0f
    // Pearl's picture number: the grain's offset
    private var picture = 0
    // An attribute-less draw needs a vertex array of its own in a core context (Android's GLES draws without one)
    private val vertexArray: Int

    /** Told each pass's name before it runs and null after the last (Pearl.java's marks): the bench's per-pass timing. */
    var marks: ((String?) -> Unit)? = null

    private fun mark(name: String?) { marks?.invoke(name) }

    init {
        requireFloatColorBuffers()
        val weights = net.glsl()
        // The deband's and the grain's code only while they are on: unused, it still costs the detail pass registers
        val options = OPTIONS + (if (PearlSteps.DEBAND_K > 0f) "\n#define PEARL_DEBAND" else "") +
            (if (PearlSteps.GRAIN_AMPLITUDE > 0f) "\n#define PEARL_GRAIN" else "")
        try {
            for (i in names.indices) {
                programs[i] = LinuxGlPrograms.program(VERTEX, LinuxGlPrograms.asset(names[i]).replace(NacreNet.MARKER, weights)
                    .replace(OPTIONS, options))
            }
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
        statsProgram = programs[6]
        cdefProgram = programs[7]
        smoothProgram = programs[8]
        changeProgram = programs[9]
        detailProgram = programs[10]
        carryProgram = programs[11]
        measureProgram = programs[12]
        detectProgram = programs[13]
        upscaleProgram = programs[14]
        samplers(deblockProgram, "source")
        samplers(meanProgram, "picture")
        samplers(featuresProgram, "deblocked", "mean")
        samplers(contextProgram, "layer0", "layer1")
        samplers(headsProgram, "layer0", "layer1")
        samplers(mixProgram, "source", "deblocked", "parameters")
        samplers(statsProgram, "mixed")
        samplers(cdefProgram, "stats", "crossTerm")
        samplers(smoothProgram, "mixed", "parameters", "cdef")
        samplers(changeProgram, "now", "before")
        samplers(detailProgram, "source", "parameters", "clarity", "residual", "mean", "previous", "change")
        samplers(carryProgram, "detailed", "lumaNow", "lumaBefore", "motion")
        samplers(measureProgram, "picture")
        samplers(detectProgram, "measures")
        samplers(upscaleProgram, "source", "grainTile", "smear")
        deblockTopRowLast = uniform(deblockProgram, "topRowLast")
        deblockQpScale = uniform(deblockProgram, "qpScale")
        featuresTopRowLast = uniform(featuresProgram, "topRowLast")
        featuresHdr = uniform(featuresProgram, "hdr")
        featuresL1Bias = uniform(featuresProgram, "l1Bias")
        mixTopRowLast = uniform(mixProgram, "topRowLast")
        statsTopRowLast = uniform(statsProgram, "topRowLast")
        smoothTopRowLast = uniform(smoothProgram, "topRowLast")
        smoothCdefStrength = uniform(smoothProgram, "cdefStrength")
        detailTopRowLast = uniform(detailProgram, "topRowLast")
        detailSharpness = uniform(detailProgram, "sharpness")
        detailNetStrength = uniform(detailProgram, "netStrength")
        detailQpScale = uniform(detailProgram, "qpScale")
        detailDeband = uniform(detailProgram, "debandThreshold")
        detailStillBlend = uniform(detailProgram, "stillBlend")
        detailStillT = uniform(detailProgram, "stillT")
        carryMotionOn = uniform(carryProgram, "motionOn")
        carryMotionScale = uniform(carryProgram, "motionScale")
        carryWeight = uniform(carryProgram, "carryWeight")
        carryT = uniform(carryProgram, "carryT")
        detectGrainQ = uniform(detectProgram, "grainQ")
        upscaleScale = uniform(upscaleProgram, "scale")
        upscaleGrainAmplitude = uniform(upscaleProgram, "grainAmplitude")
        upscaleGrainOffset = uniform(upscaleProgram, "grainOffset")
        for (i in framebuffers.indices) framebuffers[i] = LinuxGl.glGenFramebuffer()
        meanDeblockedTarget[0] = framebuffers[2]
        meanDeblockedTarget[1] = framebuffers[3]
        pictureTarget[0] = framebuffers[11]
        pictureTarget[1] = framebuffers[12]
        pictureLumaTarget[0] = framebuffers[13]
        pictureLumaTarget[1] = framebuffers[14]
        vertexArray = LinuxGl.glGenVertexArray()
    }

    private val deblockedTarget get() = framebuffers[0]
    private val meanTarget get() = framebuffers[1]
    private val mixedTarget get() = framebuffers[4]
    private val smoothedTarget get() = framebuffers[5]
    private val cdefTarget get() = framebuffers[6]
    private val changeTarget get() = framebuffers[7]
    private val featuresTarget get() = framebuffers[8]
    private val contextTarget get() = framebuffers[9]
    private val headsTarget get() = framebuffers[10]
    private val scratchTarget get() = framebuffers[15]
    private val measureTarget get() = framebuffers[16]
    private val smearTarget get() = framebuffers[17]
    private val statsTarget get() = framebuffers[18]

    /**
     * The upscaled picture: [source] ([w] × [h], a GL_TEXTURE_2D) into [outputFramebuffer] ([outW] × [outH]), as Pearl.render.
     * [topRowLast]: the picture's top row is the texture's last row (where the decoder's block grid starts). [sharpness]: the Sharpness
     * setting, 0..1. [strength]: the net's strength ([strength] of the stream's and the display's heights). [hdr]: HDR video.
     * [qn]: the net's bit-rate input ([PearlQuality.qn]). [frame]: the steps' inputs of this picture.
     */
    fun render(source: Int, w: Int, h: Int, topRowLast: Boolean, outputFramebuffer: Int, outW: Int, outH: Int, sharpness: Float,
               strength: Float, hdr: Boolean, qn: Float, frame: Frame) {
        if (w != streamWidth || h != streamHeight) {
            allocate(w, h)
            streamWidth = w
            streamHeight = h
        }
        val sharp = sharpness.coerceIn(0f, 1f)
        // The previous result is this picture's history only while what Pearl draws did not change
        if (topRowLast != lastTopRowLast || hdr != lastHdr || sharp != lastSharpness || strength != lastStrength) {
            history = false
            historyLuma = false
        }
        lastTopRowLast = topRowLast
        lastHdr = hdr
        lastSharpness = sharp
        lastStrength = strength
        val next = 1 - last
        val sigma = PearlSteps.sigma(frame.meanQstep)
        val qpScale = PearlSteps.qpScale(frame.qstep, frame.meanQstep, PearlSteps.PEARL_QP_GATE_EXP)
        val cdefStrength = PearlSteps.cdefStrength(frame.meanQstep, PearlSteps.CDEF_STRENGTH)
        val still = history && sigma > 0f && PearlSteps.STILL_BLEND > 0f
        val carry = frame.tide && history && historyLuma && sigma > 0f && PearlSteps.CARRY_WEIGHT > 0f &&
            (frame.samePicture || frame.motion != 0)
        val flipped = if (topRowLast) 1 else 0
        val hw = NacreNet.half(w)
        val hh = NacreNet.half(h)
        LinuxGl.glBindVertexArray(vertexArray)
        LinuxGl.glDisable(LinuxGl.GL_BLEND)

        mark("deblock")
        drawInto(deblockedTarget, w, h)
        LinuxGl.glUseProgram(deblockProgram)
        bind(source)
        LinuxGl.glUniform1i(deblockTopRowLast, flipped)
        LinuxGl.glUniform1f(deblockQpScale, qpScale)
        draw()
        // Pearl.java: hand the passes so far to the GPU while the next ones are issued
        LinuxGl.glFlush()

        mark("deblock mean")
        mean(meanDeblockedTarget[next], deblocked)

        mark("net features")
        drawInto(featuresTarget, hw, hh)
        LinuxGl.glUseProgram(featuresProgram)
        bind(deblocked, meansDeblocked[next])
        LinuxGl.glUniform1i(featuresTopRowLast, flipped)
        LinuxGl.glUniform1f(featuresHdr, if (hdr) 1f else 0f)
        LinuxGl.glUniform1fv(featuresL1Bias, l1Bias.size, net.l1Bias(qn, NacreNet.sn(outH, h), NacreNet.on(outH), l1Bias))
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

        if (cdefStrength > 0f) {
            val wb = (w + PearlSteps.CDEF_BLOCK - 1) / PearlSteps.CDEF_BLOCK
            val hb = (h + PearlSteps.CDEF_BLOCK - 1) / PearlSteps.CDEF_BLOCK
            mark("cdef cells")
            drawInto(statsTarget, 2 * wb, 2 * hb)
            LinuxGl.glUseProgram(statsProgram)
            bind(mixed)
            LinuxGl.glUniform1i(statsTopRowLast, flipped)
            draw()
            mark("cdef directions")
            drawInto(cdefTarget, wb, hb)
            LinuxGl.glUseProgram(cdefProgram)
            bind(cellStats, cellCross)
            draw()
        }

        mark("smooth")
        drawInto(smoothedTarget, w, h)
        LinuxGl.glUseProgram(smoothProgram)
        bind(mixed, parameters, codes)
        LinuxGl.glUniform1i(smoothTopRowLast, flipped)
        LinuxGl.glUniform1f(smoothCdefStrength, cdefStrength)
        draw()
        LinuxGl.glFlush()

        mark("smooth mean")
        mean(meanTarget, smoothed)

        if (still) {
            mark("change")
            drawInto(changeTarget, meanWidth, meanHeight)
            LinuxGl.glUseProgram(changeProgram)
            bind(meansDeblocked[next], meansDeblocked[last])
            draw()
        }

        mark("detail")
        // The detail pass draws the result, with its luma while Tide runs, or the carry's input
        if (carry) drawInto(scratchTarget, w, h)
        else drawInto(if (frame.tide) pictureLumaTarget[next] else pictureTarget[next], w, h)
        LinuxGl.glUseProgram(detailProgram)
        bind(smoothed, parameters, clarity, residual, mean, pictures[last], change)
        LinuxGl.glUniform1i(detailTopRowLast, flipped)
        LinuxGl.glUniform1f(detailSharpness, sharp)
        LinuxGl.glUniform1f(detailNetStrength, strength)
        LinuxGl.glUniform1f(detailQpScale, qpScale)
        LinuxGl.glUniform1f(detailDeband, PearlSteps.debandThreshold(frame.meanQstep, PearlSteps.DEBAND_K))
        LinuxGl.glUniform1f(detailStillBlend, if (still) PearlSteps.STILL_BLEND else 0f)
        LinuxGl.glUniform1f(detailStillT, PearlSteps.STILL_T * sigma)
        draw()

        if (carry) {
            mark("carry")
            drawInto(pictureLumaTarget[next], w, h)
            LinuxGl.glUseProgram(carryProgram)
            bind(scratch, scratchLuma, lumas[last], if (frame.motion != 0) frame.motion else scratchLuma)
            LinuxGl.glUniform1i(carryMotionOn, if (frame.samePicture || frame.motion == 0) 0 else 1)
            LinuxGl.glUniform2f(carryMotionScale, frame.motionScaleX, frame.motionScaleY)
            LinuxGl.glUniform1f(carryWeight, PearlSteps.CARRY_WEIGHT)
            LinuxGl.glUniform1f(carryT, PearlSteps.CARRY_AGREE * sigma)
            draw()
        }

        val grain = PearlSteps.GRAIN_AMPLITUDE > 0f
        if (grain) {
            mark("grain")
            drawInto(measureTarget, hw, hh)
            LinuxGl.glUseProgram(measureProgram)
            bind(pictures[next])
            draw()
            drawInto(smearTarget, hw, hh)
            LinuxGl.glUseProgram(detectProgram)
            bind(measures)
            LinuxGl.glUniform1f(detectGrainQ, PearlSteps.grainQ(frame.meanQstep))
            draw()
        }

        mark("upscale")
        drawInto(outputFramebuffer, outW, outH)
        LinuxGl.glUseProgram(upscaleProgram)
        bind(pictures[next], grainTile, smear)
        LinuxGl.glUniform2f(upscaleScale, w.toFloat() / outW, h.toFloat() / outH)
        LinuxGl.glUniform1f(upscaleGrainAmplitude, if (grain) PearlSteps.GRAIN_AMPLITUDE else 0f)
        val offset = PearlSteps.grainOffset(picture)
        LinuxGl.glUniform2i(upscaleGrainOffset, offset[0], offset[1])
        draw()
        mark(null)
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
        last = next
        history = true
        historyLuma = frame.tide
        picture++
    }

    /** The net's strength for a stream of [streamHeight] shown [outputHeight] tall ([NacreNet.strength]: Nacre 1, gq1 its small-output rule). */
    fun strength(streamHeight: Int, outputHeight: Int): Float = net.strength(streamHeight, outputHeight)

    fun release() {
        for (p in programs) LinuxGl.glDeleteProgram(p)
        for (texture in intArrayOf(deblocked, mixed, smoothed, codes, cellStats, cellCross, change, scratch, scratchLuma, measures, smear,
                grainTile, mean, pictures[0], pictures[1], lumas[0], lumas[1], meansDeblocked[0], meansDeblocked[1], features0, features1,
                context0, context1, parameters, clarity, residual)) {
            if (texture != 0) LinuxGl.glDeleteTexture(texture)
        }
        for (framebuffer in framebuffers) LinuxGl.glDeleteFramebuffer(framebuffer)
        LinuxGl.glDeleteVertexArray(vertexArray)
    }

    /** (Re)allocates [texture] (0: a new one) at the given size in [format], read linearly between its texels when [linear]. */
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
            format == FORMAT_RGBA8 ->
                LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA8, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_BYTE)
            format == FORMAT_MIX && !tenBit ->
                LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGB10_A2, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_INT_2_10_10_10_REV)
            format == FORMAT_RGBA16F || tenBit ->
                LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA16F, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_HALF_FLOAT)
            else -> LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA8, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_BYTE)
        }
        return id
    }

    /** Attaches [textures] to [target]'s colour attachments 0, 1, ... and checks it can be drawn into. */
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
        scratch = texture(scratch, w, h, FORMAT_STREAM, false)
        scratchLuma = texture(scratchLuma, w, h, FORMAT_R16F, false)
        for (i in 0 until 2) {
            pictures[i] = texture(pictures[i], w, h, FORMAT_STREAM, false)
            lumas[i] = texture(lumas[i], w, h, FORMAT_R16F, false)
        }
        val wb = (w + PearlSteps.CDEF_BLOCK - 1) / PearlSteps.CDEF_BLOCK
        val hb = (h + PearlSteps.CDEF_BLOCK - 1) / PearlSteps.CDEF_BLOCK
        codes = texture(codes, wb, hb, FORMAT_RGBA8, false)
        cellStats = texture(cellStats, 2 * wb, 2 * hb, FORMAT_RGBA16F, false)
        cellCross = texture(cellCross, 2 * wb, 2 * hb, FORMAT_R16F, false)
        // Mip level CLARITY_LEVEL's size: each level half the last, rounded down, at least 1
        meanWidth = w
        meanHeight = h
        repeat(PearlFilter.CLARITY_LEVEL) {
            meanWidth = maxOf(1, meanWidth / 2)
            meanHeight = maxOf(1, meanHeight / 2)
        }
        mean = texture(mean, meanWidth, meanHeight, FORMAT_R16F, true)
        for (i in 0 until 2) meansDeblocked[i] = texture(meansDeblocked[i], meanWidth, meanHeight, FORMAT_R16F, true)
        change = texture(change, meanWidth, meanHeight, FORMAT_R16F, true)
        val hw = NacreNet.half(w)
        val hh = NacreNet.half(h)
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
        attach(cdefTarget, codes)
        attach(statsTarget, cellStats, cellCross)
        attach(changeTarget, change)
        attach(featuresTarget, features0, features1)
        attach(contextTarget, context0, context1)
        attach(headsTarget, parameters, clarity, residual)
        attach(scratchTarget, scratch, scratchLuma)
        for (i in 0 until 2) {
            attach(meanDeblockedTarget[i], meansDeblocked[i])
            attach(pictureTarget[i], pictures[i])
            attach(pictureLumaTarget[i], pictures[i], lumas[i])
        }
        if (PearlSteps.GRAIN_AMPLITUDE > 0f) {
            measures = texture(measures, hw, hh, FORMAT_RGBA16F, false)
            smear = texture(smear, hw, hh, FORMAT_R16F, true)
            attach(measureTarget, measures)
            attach(smearTarget, smear)
            if (grainTile == 0) grainTile = grainTile()
        }
        history = false
        historyLuma = false
    }

    /** The grain tile ([PearlSteps.grainTile]) as an R16F texture. */
    private fun grainTile(): Int {
        val tile = texture(0, PearlSteps.GRAIN_TILE, PearlSteps.GRAIN_TILE, FORMAT_R16F, false)
        LinuxGl.glTexSubImage2DFloat(LinuxGl.GL_TEXTURE_2D, 0, 0, 0, PearlSteps.GRAIN_TILE, PearlSteps.GRAIN_TILE, LinuxGl.GL_RED,
            PearlSteps.grainTile())
        return tile
    }

    /** The luma of mip level CLARITY_LEVEL of [picture] into [target]. */
    private fun mean(target: Int, picture: Int) {
        drawInto(target, meanWidth, meanHeight)
        LinuxGl.glUseProgram(meanProgram)
        bind(picture)
        draw()
    }

    companion object {
        /**
         * The net Pearl runs ([LinuxPearlNetSwitch]): Nacre 2, or its faithful variant or gq1 (their weights are in debug builds
         * only, `-PdelosDebug`).
         */
        fun load(net: Int): NacreNet = NacreNet.parse(LinuxGlPrograms.asset(when (net) {
            LinuxPearlNetSwitch.FAITHFUL -> NacreNet.FAITHFUL_WEIGHTS
            LinuxPearlNetSwitch.OLD -> NacreNet.OLD_WEIGHTS
            else -> NacreNet.WEIGHTS
        }))

        const val DEBLOCK = "delos/pearl_deblock.frag"
        const val MEAN = "delos/pearl_mean.frag"
        const val NET_FEATURES = "delos/pearl_net_features.frag"
        const val NET_CONTEXT = "delos/pearl_net_context.frag"
        const val NET_HEADS = "delos/pearl_net_heads.frag"
        const val MIX = "delos/pearl_mix.frag"
        const val CDEF_STATS = "delos/pearl_cdef_stats.frag"
        const val CDEF_DIR = "delos/pearl_cdef_dir.frag"
        const val SMOOTH = "delos/pearl_smooth.frag"
        const val CHANGE = "delos/pearl_change.frag"
        const val DETAIL = "delos/pearl_detail.frag"
        const val CARRY = "delos/pearl_carry.frag"
        const val GRAIN_MEASURE = "delos/pearl_grain_measure.frag"
        const val GRAIN_DETECT = "delos/pearl_grain_detect.frag"
        const val UPSCALE = "delos/pearl_upscale.frag"

        /** The line of the detail and upscale shaders where the steps that are on define their code (Pearl.OPTIONS). */
        const val OPTIONS = "// PEARL_STEP_OPTIONS"

        /** Pearl.java's VERTEX. */
        const val VERTEX = "#version 310 es\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); gl_Position=vec4(p*2.0-1.0,0,1); }"

        // The textures' formats (Pearl.java): the stream pictures', the deblock mix's, RGBA16F, R16F, RGBA8 (the CDEF codes)
        private const val FORMAT_STREAM = 0
        private const val FORMAT_MIX = 1
        private const val FORMAT_RGBA16F = 2
        private const val FORMAT_R16F = 3
        private const val FORMAT_RGBA8 = 4

        /** RGBA16F and R16F colour buffers: core since OpenGL 3.0 (Pearl.java asks the same of OpenGL ES). */
        private fun requireFloatColorBuffers() {
            check(LinuxGl.glGetInteger(LinuxGl.GL_MAJOR_VERSION) >= 3) { "DELOS Pearl needs float colour buffers" }
        }

        private fun uniform(program: Int, name: String) = LinuxGl.glGetUniformLocation(program, name)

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
