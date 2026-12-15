// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.desktop.nativeapi.LinuxGl

/**
 * DELOS Tide on the desktop's GL, ported 1:1 from Android's Tide.java (docs/FRAME_GENERATION.md; line references are Tide.java's):
 * the pair history, the repeat test ([TideDecisions], the DIFF grid), the cadence plan, and interpolation between the two newest
 * distinct pictures with Android's passes (the shared [TideShaders]: pre-shift and per-block choice, vector median, best of nine, the
 * fast camera's ladder ([LinuxTideCamera]), still mask, dense field, INTERP). Differences, each a technical limit: the block vectors
 * come from [LinuxTideMotion] (the own motion, which Android runs on every GPU without the Adreno driver's motion estimation)
 * because no desktop GL estimates motion, so their orientation is known and there is no `orient()` pass and no driver extrapolation; the log-only vector statistics (STATS) are not ported. Runs in the GL
 * context current on the calling thread.
 */
internal class LinuxTide(@Volatile private var multiplier: Int) : AutoCloseable {
    private val ring = IntArray(2)
    private var output = 0
    private var newest = -1
    private var frames = 0
    private var width = 0
    private var height = 0
    // The pictures' storage, the source's own (Tide.java's internalFormat): RGBA8 in SDR, RGBA16F for an HDR stream's PQ code values
    private var internalFormat = 0
    private var newestTimestampNs = 0L
    private var intervalNs = 0L
    private var lastIntervalNs = 0L
    private var steps = 1
    private var nextStep = 1
    private var refreshes = 1
    private var lastPictureCells = 0
    private var pairError = 0
    private var previousPairError = 0
    private var lastWasRepeat = false
    @Volatile var generated = 0L
        private set
    @Volatile var repeats = 0L
        private set
    @Volatile var pictures = 0L
        private set
    private var refinements = 0L
    private var framebuffer = 0
    // The repeat test ([classify]): the decoded frames' grids of samples and their comparison (Tide.java's PictureChange)
    private val vertexArray = LinuxGl.glGenVertexArray()
    private val change = LinuxPictureChange(vertexArray)
    // The warp: a luma copy per ring slot (sharp, as the passes read it) and its pyramid (the motion's), the motion between the pair
    private val luma = IntArray(2)
    private var pyramids: Array<LinuxTideMotion.Pyramid>? = null
    private var shiftedPyramid: LinuxTideMotion.Pyramid? = null
    private var motionSource: LinuxTideMotion? = null
    private var lumaWidth = 0
    private var lumaHeight = 0
    private var motion = 0
    private var lumaProgram = 0
    private var motionReady = false
    private val signX = TideFlow.SIGN
    private val signY = TideFlow.SIGN
    private var motionFiltered = 0
    private var motionWidth = 0
    private var motionHeight = 0
    private var medianProgram = 0
    private var medianOff = false
    private var shiftTexture = 0
    private var lumaShifted = 0
    private var motionShifted = 0
    private var motionChosen = 0
    private var shiftProgram = 0
    private var lumaShiftProgram = 0
    private var chooseProgram = 0
    private val blockX = TideFlow.BLOCK
    private val blockY = TideFlow.BLOCK
    private var preShiftOff = false
    private var shiftActive = false
    private var fieldPicture = -1L
    private var pearlPicture = -1L
    private var stillRaw = 0
    private var still = 0
    private var stillProgram = 0
    private var stillSoftProgram = 0
    private var stillOff = false
    private var motionBest = 0
    private var bestProgram = 0
    private var bestOff = false
    private var bestReady = false
    private var camera: LinuxTideCamera? = null
    private var cameraOff = false
    private var fastReady = false
    private var interpProgram = 0
    private var dense = 0
    private var denseProgram = 0
    private var denseOff = false
    private var denseTau = -1f
    private var stepWasPicture = false
    private var anchorReady = false
    // Tide.java: refreshes the newest picture's anchor waits after the picture's refresh ([delayAnchor]); whether the step just
    // generated was that waiting anchor
    private var anchorDelay = 0
    private var stepWasAnchor = false

    fun setMultiplier(multiplier: Int) { this.multiplier = multiplier }

    fun multiplier(): Int = multiplier

    /** Tide.java:295: with motion of its own, every pair with steps is interpolated. */
    fun interpolates(): Boolean = frames >= 2 && steps >= 2

    /** Tide.java:301-307. */
    fun prepareAnchor() {
        if (anchorReady || !interpolates()) return
        ensureMotion()
        drawInterp(TideDecisions.offset(1, refreshes, steps) / refreshes.toFloat())
        anchorReady = true
    }

    /** Tide.java:310-314: the first frame between the two newest pictures, shown on the refresh the newest one would take. */
    fun generateAnchor(): Int {
        prepareAnchor()
        anchorReady = false
        return output
    }

    fun countAnchorPresented() { generated++ }

    /** Refreshes the game's frame interval spans (the plan of the newest pair). */
    fun plannedRefreshes(): Int = refreshes

    /** The newest picture of the pair (for a refresh that shows it as it is). */
    fun newestPicture(): Int = if (newest >= 0) ring[newest] else 0

    /**
     * Tide.java classify: the repeat test of a decoded frame in [source], before the output's upscaler (any size: the test reads the
     * same fixed grid of samples, [LinuxPictureChange]): [NEW_PICTURE], an identical repeat of the newest picture ([REPEAT]: nothing to draw for
     * it, DELOS Pearl can skip it), or the same picture with changed details ([UPDATE]). Its result goes to [onRealFrame] unless it is
     * a repeat. Only the grid's samples of the newest kept frame are held, so it costs two small passes and one short read.
     */
    fun classify(source: Int): Int {
        val comparable = change.sample(source)
        if (frames > 0 && comparable) {
            // DIFF reads each cell's samples at the texel centres of these grids: the values the frames have there
            change.compareNewest()
            val changed = change.difference.changed
            val holdError = change.difference.error
            val refinement = TideDecisions.refinement(changed, lastWasRepeat, lastPictureCells)
            if (TideDecisions.repeated(changed, refinement)) {
                repeats++
                lastWasRepeat = true
                // An identical repeat keeps the reference it repeats
                if (changed == 0) return REPEAT
                change.keepNewest()
                if (refinement) refinements++
                return UPDATE
            }
            lastPictureCells = changed
            previousPairError = pairError
            pairError = holdError
            // A cut or a sudden start (three times the difference of the pair before): no pre-shift for the next pair
            if (previousPairError > 0 && pairError > previousPairError * 3L) {
                fieldPicture = -1
                pearlPicture = -1
            }
        }
        change.keepNewest()
        lastWasRepeat = false
        return NEW_PICTURE
    }

    /**
     * Tide.java onRealFrame: the output picture of a decoded frame that [classify] found to be [kind] was drawn into [source]
     * ([w] × [h], RGBA8, or RGBA16F for an HDR stream). A new picture becomes the newest of the pair and the steps until the next one
     * are planned from the interval to the previous picture and the display refresh ([periodNs]). An [UPDATE] replaces the newest
     * picture (its motion is estimated again), so a detail that changed is never held back until the next picture. After a new output
     * size or format every frame starts a new pair; the pair keeps the source's format (Tide.java:294-298).
     */
    fun onRealFrame(kind: Int, source: Int, w: Int, h: Int, timestampNs: Long, periodNs: Long): Int {
        LinuxGl.glBindVertexArray(vertexArray)
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, source)
        val format = LinuxGl.glGetTexLevelParameteri(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_TEXTURE_INTERNAL_FORMAT)
        if (w != width || h != height || format != internalFormat || ring[0] == 0) allocate(w, h, format)
        if (kind == REPEAT && frames > 0) return REPEAT
        if (kind == UPDATE && frames > 0) {
            LinuxGl.glCopyImageSubData(source, LinuxGl.GL_TEXTURE_2D, ring[newest], LinuxGl.GL_TEXTURE_2D, w, h)
            motionReady = false
            anchorReady = false
            return UPDATE
        }
        motionReady = false
        anchorReady = false
        anchorDelay = 0
        val slot = if (newest < 0) 0 else 1 - newest
        LinuxGl.glCopyImageSubData(source, LinuxGl.GL_TEXTURE_2D, ring[slot], LinuxGl.GL_TEXTURE_2D, w, h)
        val interval = if (frames > 0) timestampNs - newestTimestampNs else 0L
        newest = slot
        newestTimestampNs = timestampNs
        steps = 1
        refreshes = 1
        nextStep = 1
        if (TideDecisions.validPair(frames, interval, periodNs, intervalNs)) {
            intervalNs = TideDecisions.smoothInterval(intervalNs, interval, lastIntervalNs)
            lastIntervalNs = interval
            refreshes = TideDecisions.refreshes(intervalNs, periodNs)
            steps = TideDecisions.steps(refreshes, multiplier)
            frames++
        } else {
            frames = 1
            intervalNs = 0
            lastIntervalNs = 0
            fieldPicture = -1
            pearlPicture = -1
        }
        pictures++
        return NEW_PICTURE
    }

    /**
     * Tide.delayAnchor: the newest picture's anchor waits [hold] refreshes for its slot on the game's grid (LinuxDelosOutput's
     * planPicture) and [delay] more ([TideAnchorPacer]), the latter at most until the picture's own step falls on the refresh the
     * next picture is due at; without interpolation there is no anchor to wait. The picture's refresh then only prepares the pair
     * ([prepareAnchor], nothing new shown), the anchor becomes the pair's step 0 and every step moves as far.
     */
    fun delayAnchor(delay: Int, hold: Int = 0): Int {
        anchorDelay = if (interpolates()) hold + TideDecisions.anchorDelay(delay, true, refreshes, steps) else 0
        if (anchorDelay > 0) nextStep = 0
        return anchorDelay
    }

    fun anchorDelay(): Int = anchorDelay

    /** Whether a generated frame belongs before the next picture. */
    fun hasStep(): Boolean = frames >= 2 && nextStep < steps

    /** Whether the next step is the newest picture itself (interpolation's last step). */
    fun nextStepIsPicture(): Boolean = interpolates() && nextStep == steps - 1

    /** Whether the next step is a waiting anchor ([delayAnchor]). */
    fun nextStepIsAnchor(): Boolean = anchorDelay > 0 && nextStep == 0

    fun paired(): Boolean = frames >= 2

    /** The refresh after the newest picture the next step is shown on (1 .. refreshes − 1), moved by a waiting anchor's delay. */
    fun nextOffset(): Int = TideDecisions.offset(nextStep, refreshes, steps) + anchorDelay

    fun skipStep() {
        if (nextStep == 0) anchorReady = false
        nextStep++
    }

    /** Tide.java generate() without the driver's extrapolation: the next step, the newest picture itself as the last one. */
    fun generate(): Int {
        stepWasPicture = false
        stepWasAnchor = false
        if (interpolates() && nextStep == 0) {
            // The waiting anchor: drawn when its picture was prepared, unless a refinement replaced the picture since
            nextStep = 1
            stepWasAnchor = true
            if (!anchorReady) {
                ensureMotion()
                drawInterp(TideDecisions.offset(1, refreshes, steps) / refreshes.toFloat())
            }
            anchorReady = false
            return output
        }
        anchorReady = false
        val next = ++nextStep
        if (next >= steps) {
            stepWasPicture = true
            return ring[newest]
        }
        ensureMotion()
        drawInterp(TideDecisions.offset(next, refreshes, steps) / refreshes.toFloat())
        return output
    }

    fun countPresented() { if (!stepWasPicture) generated++ }

    fun stepWasPicture(): Boolean = stepWasPicture

    fun stepWasAnchor(): Boolean = stepWasAnchor

    /** Forgets the pair (Tide.java:555-563). */
    fun reset() {
        frames = 0
        newest = -1
        intervalNs = 0
        lastIntervalNs = 0
        steps = 1
        refreshes = 1
        nextStep = 1
        anchorDelay = 0
        motionReady = false
        anchorReady = false
        camera?.forget()
        fieldPicture = -1
        pearlPicture = -1
    }

    /** Tide.java:572-620. */
    private fun ensureMotion() {
        if (motionReady) return
        LinuxGl.glBindVertexArray(vertexArray)
        bestReady = false
        fastReady = false
        denseTau = -1f
        drawLuma(newest)
        drawLuma(1 - newest)
        shiftActive = prepareShift()
        if (shiftActive) drawShiftedLuma(1 - newest)
        val source = motionSource!!
        val pyramid = pyramids!!
        source.estimate(pyramid[newest], pyramid[1 - newest], motion)
        if (shiftActive) {
            source.estimate(pyramid[newest], shiftedPyramid!!, motionShifted)
            chooseVectors()
        }
        filterMotion()
        fieldPicture = if (medianOff) -1 else pictures
        motionReady = true
        drawBest()
        drawFast()
        drawStill()
        pearlPicture = pictures
    }

    /**
     * Tide.java pearlMotion: DELOS Pearl's detail carry (#116): the field the warp samples, as the motion from Pearl's last picture
     * back to it for the picture Pearl draws next (Pearl runs before this pair takes that picture: the same motion again), into
     * [frame] for a stream of [streamWidth] × [streamHeight]. False (nothing set) when the newest pair has no estimated field or a
     * cut came since (the own motion's orientation is always known here).
     */
    fun pearlMotion(frame: LinuxPearl.Frame, streamWidth: Int, streamHeight: Int): Boolean {
        if (!motionReady || pearlPicture != pictures || lumaWidth == 0) return false
        frame.motion = warpField()
        // The warp shows a pixel moved by v x sign / luma size (uv) a step on: its content was at -v x sign before
        frame.motionScaleX = -signX * streamWidth / lumaWidth
        frame.motionScaleY = -signY * streamHeight / lumaHeight
        return true
    }

    /** Tide.java:623-640. */
    private fun drawFast() {
        if (cameraOff) return
        try {
            val existing = camera ?: LinuxTideCamera(lumaWidth, lumaHeight, motionWidth, motionHeight, blockX, blockY, vertexArray).also {
                camera = it
                if (!it.usable()) {
                    cameraOff = true
                    return
                }
            }
            fastReady = existing.draw(warpField(), luma[1 - newest], luma[newest], signX, signY)
        } catch (e: RuntimeException) {
            cameraOff = true
            fastReady = false
            log("Frame generation: fast camera search off: ${e.message}")
        }
    }

    /** Tide.java:643. */
    private fun warpField(): Int = if (fastReady) camera!!.field() else if (bestReady) motionBest else if (medianOff) motion else motionFiltered

    /** Tide.java:646-666. */
    private fun drawBest() {
        if (bestOff) return
        try {
            if (bestProgram == 0) bestProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.BEST)
            val source = warpField()
            bindTarget(motionBest, motionWidth, motionHeight)
            LinuxGl.glUseProgram(bestProgram)
            sampler(bestProgram, 0, "motion", source)
            sampler(bestProgram, 1, "older", luma[1 - newest])
            sampler(bestProgram, 2, "newer", luma[newest])
            LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(bestProgram, "block"), blockX / lumaWidth.toFloat(), blockY / lumaHeight.toFloat())
            LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(bestProgram, "scale"), signX / lumaWidth, signY / lumaHeight)
            draw()
            LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
            bestReady = true
        } catch (e: RuntimeException) {
            bestOff = true
            log("Frame generation: best-of-nine off: ${e.message}")
        }
    }

    /** Tide.java:669-694. */
    private fun drawStill() {
        if (stillOff) return
        try {
            if (stillProgram == 0) {
                stillProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.STILL)
                stillSoftProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.STILL_SOFT)
            }
            bindTarget(stillRaw, lumaWidth, lumaHeight)
            LinuxGl.glUseProgram(stillProgram)
            sampler(stillProgram, 0, "newer", luma[newest])
            sampler(stillProgram, 1, "older", luma[1 - newest])
            sampler(stillProgram, 2, "motion", warpField())
            LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(stillProgram, "lumaSize"), lumaWidth.toFloat(), lumaHeight.toFloat())
            LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(stillProgram, "scale"), signX / lumaWidth, signY / lumaHeight)
            draw()
            bindTarget(still, lumaWidth, lumaHeight)
            LinuxGl.glUseProgram(stillSoftProgram)
            sampler(stillSoftProgram, 0, "raw", stillRaw)
            draw()
            LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
        } catch (e: RuntimeException) {
            stillOff = true
            log("Frame generation: still mask off: ${e.message}")
        }
    }

    /** Tide.java:700-720. */
    private fun filterMotion() {
        if (medianOff) return
        try {
            if (medianProgram == 0) medianProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.MEDIAN)
            bindTarget(motionFiltered, motionWidth, motionHeight)
            val status = LinuxGl.glCheckFramebufferStatus(LinuxGl.GL_FRAMEBUFFER)
            check(status == LinuxGl.GL_FRAMEBUFFER_COMPLETE) { "target 0x" + Integer.toHexString(status) }
        } catch (e: RuntimeException) {
            medianOff = true
            log("Frame generation: vector median off: $e")
            return
        }
        LinuxGl.glUseProgram(medianProgram)
        sampler(medianProgram, 0, "motion", if (shiftActive) motionChosen else motion)
        draw()
    }

    /** Tide.java:728-752: the pre-shift needs the median's field of this pair or the one right before (orientation is known here). */
    private fun prepareShift(): Boolean {
        if (preShiftOff || medianOff || fieldPicture < 0 || pictures - fieldPicture > 1) return false
        try {
            if (shiftProgram == 0) shiftProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.SHIFT)
            if (lumaShiftProgram == 0) lumaShiftProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.LUMA_SHIFT)
            if (chooseProgram == 0) chooseProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.CHOOSE)
            bindTarget(shiftTexture, 1, 1)
        } catch (e: RuntimeException) {
            preShiftOff = true
            log("Frame generation: pre-shift off: $e")
            return false
        }
        LinuxGl.glUseProgram(shiftProgram)
        sampler(shiftProgram, 0, "field", motionFiltered)
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(shiftProgram, "limit"), CAP_X.toFloat(), CAP_Y.toFloat())
        draw()
        return true
    }

    /** Tide.java:755-767. */
    private fun chooseVectors() {
        bindTarget(motionChosen, motionWidth, motionHeight)
        LinuxGl.glUseProgram(chooseProgram)
        sampler(chooseProgram, 0, "plain", motion)
        sampler(chooseProgram, 1, "shifted", motionShifted)
        sampler(chooseProgram, 2, "shift", shiftTexture)
        sampler(chooseProgram, 3, "older", luma[1 - newest])
        sampler(chooseProgram, 4, "newer", luma[newest])
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(chooseProgram, "block"), blockX / lumaWidth.toFloat(), blockY / lumaHeight.toFloat())
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(chooseProgram, "scale"), signX / lumaWidth, signY / lumaHeight)
        draw()
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
    }

    /** Tide.java:777-790, then the shifted luma's pyramid for the second estimate. */
    private fun drawShiftedLuma(slot: Int) {
        bindTarget(lumaShifted, lumaWidth, lumaHeight)
        LinuxGl.glUseProgram(lumaShiftProgram)
        sampler(lumaShiftProgram, 0, "src", ring[slot])
        sampler(lumaShiftProgram, 2, "shift", shiftTexture)
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(lumaShiftProgram, "outSize"), lumaWidth.toFloat(), lumaHeight.toFloat())
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(lumaShiftProgram, "scale"), signX / lumaWidth, signY / lumaHeight)
        draw()
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
        motionSource!!.build(lumaShifted, shiftedPyramid!!)
    }

    /** Tide.java:859-869: the luma of ring slot [slot] at the motion's size, then its pyramid. */
    private fun drawLuma(slot: Int) {
        if (lumaProgram == 0) lumaProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.LUMA)
        if (luma[0] == 0) allocateWarp()
        bindTarget(luma[slot], lumaWidth, lumaHeight)
        LinuxGl.glUseProgram(lumaProgram)
        sampler(lumaProgram, 0, "src", ring[slot])
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(lumaProgram, "outSize"), lumaWidth.toFloat(), lumaHeight.toFloat())
        draw()
        motionSource!!.build(luma[slot], pyramids!![slot])
    }

    /** Tide.java:919-936. */
    private fun drawInterp(tau: Float) {
        val denseOn = drawDense(tau)
        if (interpProgram == 0) interpProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.INTERP)
        bindTarget(output, width, height)
        LinuxGl.glUseProgram(interpProgram)
        sampler(interpProgram, 0, "older", ring[1 - newest])
        sampler(interpProgram, 1, "newer", ring[newest])
        sampler(interpProgram, 2, "motion", warpField())
        sampler(interpProgram, 3, "still", still)
        sampler(interpProgram, 4, "dense", dense)
        LinuxGl.glUniform1i(LinuxGl.glGetUniformLocation(interpProgram, "stillOn"), if (!stillOff && still != 0) 1 else 0)
        LinuxGl.glUniform1i(LinuxGl.glGetUniformLocation(interpProgram, "denseOn"), if (denseOn) 1 else 0)
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(interpProgram, "outSize"), width.toFloat(), height.toFloat())
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(interpProgram, "scale"), signX / lumaWidth, signY / lumaHeight)
        LinuxGl.glUniform1f(LinuxGl.glGetUniformLocation(interpProgram, "tau"), tau)
        draw()
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
    }

    /** Tide.java:939-963. */
    private fun drawDense(tau: Float): Boolean {
        if (denseOff) return false
        if (tau == denseTau) return true
        return try {
            if (denseProgram == 0) denseProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.DENSE)
            bindTarget(dense, lumaWidth, lumaHeight)
            LinuxGl.glUseProgram(denseProgram)
            sampler(denseProgram, 0, "motion", warpField())
            sampler(denseProgram, 1, "older", luma[1 - newest])
            sampler(denseProgram, 2, "newer", luma[newest])
            LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(denseProgram, "lumaSize"), lumaWidth.toFloat(), lumaHeight.toFloat())
            LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(denseProgram, "blockPx"), blockX.toFloat(), blockY.toFloat())
            LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(denseProgram, "scale"), signX / lumaWidth, signY / lumaHeight)
            LinuxGl.glUniform1f(LinuxGl.glGetUniformLocation(denseProgram, "tau"), tau)
            draw()
            LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
            denseTau = tau
            true
        } catch (e: RuntimeException) {
            denseOff = true
            log("Frame generation: dense field off: ${e.message}")
            false
        }
    }

    private fun bindTarget(texture: Int, w: Int, h: Int) {
        if (framebuffer == 0) framebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, texture, 0)
        LinuxGl.glDrawBuffers(DRAW_BUFFER)
        LinuxGl.glViewport(0, 0, w, h)
    }

    private fun allocate(w: Int, h: Int, format: Int) {
        deleteFrames()
        ring[0] = texture(format, w, h)
        ring[1] = texture(format, w, h)
        output = texture(format, w, h)
        width = w
        height = h
        internalFormat = format
        reset()
    }

    /** Tide.java:1027-1049 with the motion's own block (8 × 8 luma px) and its pyramids. */
    private fun allocateWarp() {
        lumaWidth = TideFlow.lumaWidth(width)
        lumaHeight = TideFlow.lumaHeight(height)
        luma[0] = texture(LinuxGl.GL_R8, lumaWidth, lumaHeight)
        luma[1] = texture(LinuxGl.GL_R8, lumaWidth, lumaHeight)
        lumaShifted = texture(LinuxGl.GL_R8, lumaWidth, lumaHeight)
        motionWidth = lumaWidth / blockX
        motionHeight = lumaHeight / blockY
        motion = texture(LinuxGl.GL_RGBA16F, motionWidth, motionHeight)
        motionShifted = texture(LinuxGl.GL_RGBA16F, motionWidth, motionHeight)
        motionChosen = texture(LinuxGl.GL_RGBA16F, motionWidth, motionHeight)
        motionFiltered = texture(LinuxGl.GL_RGBA16F, motionWidth, motionHeight)
        shiftTexture = texture(LinuxGl.GL_RGBA16F, 1, 1)
        motionBest = texture(LinuxGl.GL_RGBA16F, motionWidth, motionHeight)
        dense = texture(LinuxGl.GL_RGBA16F, lumaWidth, lumaHeight)
        stillRaw = texture(LinuxGl.GL_R8, lumaWidth, lumaHeight)
        still = texture(LinuxGl.GL_R8, lumaWidth, lumaHeight)
        val source = LinuxTideMotion(lumaWidth, lumaHeight, vertexArray)
        motionSource = source
        pyramids = arrayOf(source.pyramid(), source.pyramid())
        shiftedPyramid = source.pyramid()
        log("Frame generation warp: luma ${lumaWidth}x$lumaHeight, search block ${blockX}x$blockY (own Lucas-Kanade flow)")
    }

    private fun deleteFrames() {
        for (t in intArrayOf(ring[0], ring[1], output)) if (t != 0) LinuxGl.glDeleteTexture(t)
        ring[0] = 0
        ring[1] = 0
        output = 0
        for (t in intArrayOf(luma[0], luma[1], lumaShifted, motion, motionShifted, motionChosen, motionFiltered, shiftTexture, stillRaw,
                still, motionBest, dense)) if (t != 0) LinuxGl.glDeleteTexture(t)
        luma[0] = 0; luma[1] = 0; lumaShifted = 0; motion = 0; motionShifted = 0; motionChosen = 0; motionFiltered = 0
        shiftTexture = 0; stillRaw = 0; still = 0; motionBest = 0; dense = 0
        pyramids?.forEach { it.close() }
        pyramids = null
        shiftedPyramid?.close()
        shiftedPyramid = null
        motionSource?.close()
        motionSource = null
        denseTau = -1f
        bestReady = false
        camera?.close()
        camera = null
        fastReady = false
        fieldPicture = -1
        pearlPicture = -1
    }

    override fun close() {
        change.close()
        for (p in intArrayOf(lumaProgram, medianProgram, shiftProgram, lumaShiftProgram, chooseProgram,
                stillProgram, stillSoftProgram, bestProgram, interpProgram, denseProgram)) if (p != 0) LinuxGl.glDeleteProgram(p)
        if (framebuffer != 0) LinuxGl.glDeleteFramebuffer(framebuffer)
        LinuxGl.glDeleteVertexArray(vertexArray)
        lumaProgram = 0; medianProgram = 0; shiftProgram = 0; lumaShiftProgram = 0; chooseProgram = 0
        framebuffer = 0
    }

    /** The log's line (part of Tide.java:506-544 that the desktop measures). */
    fun summary(): String = "interpolation (own motion), refinements $refinements, generated $generated, repeats $repeats of " +
        "${pictures + repeats}" + (if (camera != null) ", camera search on ${camera!!.fastPairs} of ${camera!!.pairs} pairs" else "") +
        (if (cameraOff) ", camera search off" else "") + (if (preShiftOff) ", pre-shift off" else "")

    var log: (String) -> Unit = {}

    private fun draw() = LinuxGl.glDrawArrays(LinuxGl.GL_TRIANGLE_STRIP, 0, 4)

    companion object {
        /** [classify] and [onRealFrame] results (Tide.java:194). */
        const val NEW_PICTURE = 0
        const val REPEAT = 1
        const val UPDATE = 2
        /** Tide.java:44: the search window held for the pre-shift (the flow's vectors reach about as far at level 3's ±3 texels). */
        private const val CAP_X = 30
        private const val CAP_Y = 25
        val DRAW_BUFFER = intArrayOf(LinuxGl.GL_COLOR_ATTACHMENT0)

        /** [texture] on texture unit [unit] as [program]'s sampler [name] (Tide.java:770-774). */
        fun sampler(program: Int, unit: Int, name: String, texture: Int) {
            LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0 + unit)
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, texture)
            LinuxGl.glBindSampler(unit, 0)
            LinuxGl.glUniform1i(LinuxGl.glGetUniformLocation(program, name), unit)
        }

        private fun texture(format: Int, w: Int, h: Int): Int {
            val id = LinuxGl.glGenTexture()
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, id)
            LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, format, w, h)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MIN_FILTER, LinuxGl.GL_LINEAR)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAG_FILTER, LinuxGl.GL_LINEAR)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_S, LinuxGl.GL_CLAMP_TO_EDGE)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_T, LinuxGl.GL_CLAMP_TO_EDGE)
            return id
        }
    }
}
