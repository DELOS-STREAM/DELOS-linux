// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.LimeLog
import com.limelight.desktop.nativeapi.LinuxGl
import com.limelight.preferences.PearlNet
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import com.limelight.shell.platform.Context
import com.limelight.shell.settings.FrameBudgetStore

/**
 * The DELOS output: Android's DelosOutput stage for the desktop, in the DELOS window (SDR) and in an HDR stream's window (the HDR
 * presenter's GL stage, HdrDelosOutput). Each decoded picture, already a GL texture of the drawing context (a VA-API or PyroWave GPU
 * slot, the 4:2:0 planes turned into colour, or the HDR window's RGBA16F copy of the frame in PQ code values), goes through DELOS
 * Pearl at the upscaler's internal size or Sharpen only at the stream's size, and the window draws the result into the picture's
 * place with a bilinear resample (Android's `supersample_present.frag`, the downscale with supersampling). Ten-bit pictures keep
 * ten-bit precision through the stage (Android's RGBA16F for ten-bit video): the same passes on the PQ code values, DELOS Pearl's net
 * told the picture is HDR. The live controls are MediaCodecDecoderRenderer's (setUpscalingEnabled, setUpscalingMode,
 * setUpscalingSharpness, setSupersamplingLevel, getUpscalingStatus), the sizes [DelosOutputDimensions]'s.
 *
 * DELOS Tide (frame generation, docs/FRAME_GENERATION.md) works on the stage's picture as on Android (DelosOutput.java:788-865): its
 * repeat test ([LinuxTide.classify]) reads the decoded frame first, so an exact repeat does not run Pearl again while the cached
 * picture's settings hold; it keeps the stage's picture (Pearl's at the display's size, the supersampled one resampled once, or the
 * decoded one when the upscaler is off: Android's pass-through stage) as the newest of its pair and fills the display's refreshes
 * between two game pictures with generated frames, which the window shows unscaled. The window draws once per refresh while steps
 * are due ([nextDrawNanos]); each draw shows the step whose refresh it lands in, counted from the refresh the picture showed on.
 *
 * Controls: any thread. [render]: the drawing thread with its GL context current (the DELOS window's, or the HDR presenter's own); the
 * caller resets Skia's GL state after.
 */
internal class LinuxDelosOutput(private val prefs: PreferenceConfiguration, private val log: (String) -> Unit) {
    // DELOS Pearl's bit-rate input, measured from the decode units (MediaCodecDecoderRenderer.java:1361, 3154)
    @Volatile private var pearlQuality: PearlQuality? = null

    /**
     * A stream (or a new stream size) of the host's video [format] starts: the bit rate is measured afresh, the configured rate
     * standing in until then, and the stream's QP is read from its own bitstream (StreamQpParser.codec).
     */
    fun startStream(width: Int, height: Int, fps: Int, format: Int) {
        pearlQuality = PearlQuality(width, height, prefs.bitrate, fps, StreamQpParser.codec(format))
    }

    /** The decoder thread got [bytes] of frame [frameNumber] (every decode unit, as Android's submitDecodeUnit counts them). */
    fun addDecodeUnit(frameNumber: Int, bytes: Int) { pearlQuality?.add(frameNumber, bytes) }

    /** The stream's per-frame QP for DELOS Pearl ([PearlQuality.qp]), null before a stream starts. */
    val streamQp: StreamQp? get() = pearlQuality?.qp()

    /**
     * The decoder thread's assembled frame `data[0 until length]` of presentation time [ptsUs] (MediaCodecDecoderRenderer.submitDecodeUnit's
     * streamQp.add and queued): its QP for DELOS Pearl ([PearlQuality.qp]), and the diagnostic log's 5 s summary of it. The frame is
     * drawn with that presentation time in nanoseconds (both windows' timestampNs), which [StreamQp.drawn] finds it by: the decoder
     * hands no other timestamp to the display here (Android's released render timestamp).
     */
    fun addPicture(data: ByteArray, length: Int, ptsUs: Long) {
        val streamQp = streamQp ?: return
        streamQp.add(data, length)
        streamQp.queued(ptsUs)
        streamQp.released(ptsUs, 0L)
        streamQp.takeSummary(System.nanoTime() / 1_000_000)?.let { LimeLog.info(it) }
    }

    @Volatile var upscalerRequested: Boolean = prefs.upscalerEnabled
        private set
    @Volatile var mode: UpscalerMode = prefs.upscalerMode
        private set
    @Volatile private var sharpnessSetting: Int = prefs.upscalerSharpness
    @Volatile private var neuralModel: PearlNet = prefs.pearlNet
    @Volatile var supersamplingLevel: Int = if (prefs.supersamplingLevel >= 2) 2 else 1
        private set
    // Why the upscaler stopped (the picture is drawn directly until it is switched again), null while it works
    @Volatile private var failure: String? = null
    @Volatile private var ranOnce = false

    /** DELOS Tide's multiplier: frames shown per game frame (1 = off; prefs' list_frame_generation). */
    @Volatile var frameGenMultiplier: Int = prefs.frameGenMultiplier.coerceIn(1, 4)
        private set
    // Frame generation stopped for this stream after an error (DelosOutput.stopFrameGeneration); the pictures keep coming
    @Volatile private var frameGenFailure: String? = null

    /** The running stage's supersampling (internal size above the presentation size). */
    @Volatile var supersampling = false
        private set

    /** The statistics' scale line (DelosOutput.getScaleDescription), null while nothing runs. */
    @Volatile var scaleDescription: String? = null
        private set

    /** The stage's GPU time per frame in ms (timer queries; the statistics' Upscaling row and DelosOutput's gpuTimeMs), 0 before. */
    @Volatile var gpuTimeMs = 0f
        private set

    /** The upscaler runs: requested and not failed. */
    val upscalerActive: Boolean get() = upscalerRequested && failure == null

    /** Frame generation runs: a multiplier above 1 and no error. */
    val frameGenRunning: Boolean get() = frameGenMultiplier > 1 && frameGenFailure == null

    /** Whether a picture goes through the stage at all: the upscaler or frame generation. */
    val active: Boolean get() = upscalerActive || frameGenRunning

    // The live controls write the stream's preferences as MediaCodecDecoderRenderer.java:1408-1563 does (the menu reads them back)
    fun setUpscalingEnabled(enabled: Boolean) {
        upscalerRequested = enabled
        prefs.upscalerEnabled = enabled
        // Switching it again tries the stage again (Android rebuilds its output stage, OutputStageSwitch)
        failure = null
        ranOnce = false
        if (!enabled) scaleDescription = null
    }

    fun setUpscalingMode(index: Int) {
        mode = UpscalerMode.fromIndex(index)
        // Each mode keeps its own Sharpness (MediaCodecDecoderRenderer.setUpscalingMode, PreferenceConfiguration.switchUpscalerMode)
        prefs.switchUpscalerMode(mode)
        sharpnessSetting = prefs.upscalerSharpness
    }

    fun setUpscalingSharpness(value: Int) {
        sharpnessSetting = value.coerceIn(0, 100)
        prefs.upscalerSharpness = sharpnessSetting
    }

    // The Neural model setting, live (MediaCodecDecoderRenderer.setPearlNet): Pearl starts again with the model at its next picture
    fun setPearlNet(net: PearlNet) {
        neuralModel = net
        prefs.pearlNet = net
    }

    fun setSupersamplingLevel(level: Int) {
        supersamplingLevel = if (level >= 2) 2 else 1
        prefs.supersamplingLevel = supersamplingLevel
    }

    /** MediaCodecDecoderRenderer.setFrameGenMultiplier: 1 = off, 2 to 4; the running stage takes it at once. */
    fun setFrameGenMultiplier(multiplier: Int) {
        frameGenMultiplier = multiplier.coerceIn(1, 4)
        prefs.frameGenMultiplier = frameGenMultiplier
    }

    /**
     * MediaCodecDecoderRenderer.getUpscalingStatus without PyroWave's own upscaler: unavailable once the stage failed; a stage kept only
     * for frame generation is no upscaler.
     */
    val upscalingStatus: UpscalerStatus
        get() = when {
            failure != null -> UpscalerStatus.UNAVAILABLE
            !upscalerRequested -> UpscalerStatus.OFF
            !ranOnce -> UpscalerStatus.STARTING
            else -> UpscalerStatus.ON
        }

    @Volatile private var lastSizes = IntArray(4)

    /** The picture's sizes where it is drawn, every draw: the menu's supersampling row reads them even while the stage is off. */
    fun place(streamWidth: Int, streamHeight: Int, presentationWidth: Int, presentationHeight: Int) {
        val sizes = lastSizes
        if (sizes[0] != streamWidth || sizes[1] != streamHeight || sizes[2] != presentationWidth || sizes[3] != presentationHeight)
            lastSizes = intArrayOf(streamWidth, streamHeight, presentationWidth, presentationHeight)
    }

    /**
     * MediaCodecDecoderRenderer.isSupersamplingMode: whether the supersampling row applies, from the last picture's stream and
     * presentation sizes. Sharpen only never scales, so it never supersamples.
     */
    fun isSupersamplingMode(): Boolean {
        if (!mode.scales()) return false
        if (supersampling) return true
        val (streamWidth, streamHeight, viewWidth, viewHeight) = lastSizes
        return viewWidth > 0 && viewHeight > 0 && DelosOutputDimensions.isNativeInput(streamWidth, streamHeight, viewWidth, viewHeight)
    }

    /** The sharpening the stage draws, 0-100 (MediaCodecDecoderRenderer.effectiveSharpness). */
    private fun outputSharpness(): Int = effectiveSharpness(upscalerRequested, mode, sharpnessSetting)

    /**
     * The stage's result: [texture] (GL_TEXTURE_2D of the drawing context, RGBA8, or RGBA16F for ten-bit pictures, its top row first)
     * of [width] × [height]; [version] changes whenever its content may have (the window copies it then).
     */
    data class Output(val texture: Int, val width: Int, val height: Int, val version: Long)

    // GL state, drawing thread only
    private var context = 0L
    private var pearl: LinuxPearl? = null
    private var pearlTenBit = false
    // The neural model the current Pearl runs
    private var pearlNet = PearlNet.DEFAULT
    // Pearl's steps' inputs of the picture drawn now, and the repeat test before it shows a near-empty frame's previous picture again
    // without frame generation (DelosOutput.java's pearlFrame and pearlRepeat, PearlSteps.PEARL_REUSE_NEAR_EMPTY)
    private val pearlFrame = LinuxPearl.Frame()
    private var pearlRepeat: LinuxPictureChange? = null
    private var sharpenProgram = 0
    private var sharpenViewport = -1
    private var sharpenStrength = -1
    private var sharpenSource = -1
    private var vertexArray = 0
    private var outputTexture = 0
    private var outputFramebuffer = 0
    private var outputTextureWidth = 0
    private var outputTextureHeight = 0
    private var outputTenBit = false
    private var loggedSizes: List<Int>? = null
    private var maxTextureSize = 0
    private var plan: DelosOutputDimensions.Plan? = null
    private var plannedWidth = 0
    private var plannedHeight = 0
    private var plannedLevel = 0
    private var drawnQuality: UpscalerMode? = null
    private var version = 0L
    // The upscaled picture and what it was made of: a redraw of the same picture at the same size reuses it, and so does an exact
    // repeat (LinuxTide.classify) while what the picture was drawn with holds ([lastSettings]: sizes, mode, Sharpness, supersampling
    // level, orientation, Tide's display-size copy, and the picture's precision and HDR state: Android's renderedHdr)
    private var lastKey: List<Any>? = null
    private var lastSettings: List<Any>? = null
    private var lastOutput: Output? = null
    // The last [upscaled] call drew the picture (false: it reused the cached one)
    private var drewPicture = false
    // Frame generation on a picture larger than the display: the picture resampled to the display, which Tide works on; the decoded
    // picture it holds when it is one (-1: the upscaler's)
    private var generationTexture = 0
    private var generationFramebuffer = 0
    private var generationProgram = 0
    private var generationWidth = 0
    private var generationHeight = 0
    private var generationTenBit = false
    private var generationPicture = -1L
    private val queries = IntArray(QUERIES)
    private val queryPending = BooleanArray(QUERIES)
    private var nextQuery = 0
    // DELOS Tide and its schedule: the image shown last, the refresh the newest picture showed on, the picture's number
    private var tide: LinuxTide? = null
    private var shown: Output? = null
    private var pictureRefreshNanos = 0L
    private var periodNanos = 0L
    private var lastPicture = -1L
    @Volatile private var nextStepNanos = 0L
    // For the statistics (DelosOutput.takeFrameGenRates) and the log
    @Volatile private var rateTide: LinuxTide? = null
    private var rateAtNs = 0L
    private var ratePictures = 0L
    private var rateGenerated = 0L
    private var late = 0L
    private var tideFrames = 0L
    // The game's grid (TideDecisions.pictureRefreshNs, Android DelosOutput.planHdrPicture): the refresh the newest interpolated
    // picture's anchor was planned for (0: none), and the pictures held to their slot (held= in the log)
    private var gridRefreshNanos = 0L
    private var heldPictures = 0L
    // DELOS Tide's waiting anchor (TideAnchorPacer, Android DelosOutput): how long a new picture's anchor waits; the GPU timestamps
    // that end a picture's work (and start a waiting anchor's), read back in order; System.nanoTime less the GPU's clock; when this
    // draw started; a new picture held for the refresh of a waiting pair's own picture (its number and repeat test result); pictures
    // prepared without their anchor (prep= in the log)
    private val anchorPacer = TideAnchorPacer()
    private val anchorTimes = ArrayDeque<AnchorTime>()
    private var gpuClockOffset = Long.MIN_VALUE
    private var renderStartNanos = 0L
    private var heldPicture = -1L
    private var heldKind = LinuxTide.NEW_PICTURE
    private var prepared = 0L
    // The frame budget (FrameBudget): this stream's tally per combination and the current window (drawing thread)
    private val frameBudget = FrameBudget.Tally()
    private val budgetMeter = LinuxFrameBudgetMeter()

    /**
     * The picture [source] ([width] × [height]) through the stage for a presentation of [presentationWidth] × [presentationHeight]
     * pixels; [topRowLast]: its top row is the texture's last row. [picture] identifies the picture (a redraw of the same one reuses
     * the result), [timestampNs] is its presentation time (the game's cadence), [presentNanos] the refresh this draw will show on and
     * [refreshNanos] the display's refresh period. [glContext]: the current GL context's handle (a new one rebuilds everything).
     * [tenBit]: [source] holds ten-bit video (RGBA16F), and so do the stage's pictures; [hdr]: in PQ or HLG code values (DELOS Pearl's
     * net is told so). Null when the stage is off or failed (draw the picture directly).
     */
    fun render(source: Int, width: Int, height: Int, topRowLast: Boolean, presentationWidth: Int, presentationHeight: Int,
               picture: Long, glContext: Long, timestampNs: Long = 0L, presentNanos: Long = 0L, refreshNanos: Long = 0L,
               tenBit: Boolean = false, hdr: Boolean = false): Output? {
        renderStartNanos = System.nanoTime()
        return stage(source, width, height, topRowLast, presentationWidth, presentationHeight, picture, glContext, timestampNs, presentNanos,
            refreshNanos, tenBit, hdr).also { measure(picture, it != null) }
    }

    /**
     * The HDR window's GL cannot take its pictures (HdrDelosOutput): the upscaler and frame generation are unavailable for this stream,
     * as on Android when the DELOS output cannot be made. Any thread.
     */
    fun unavailable(reason: String) {
        failure = reason
        frameGenFailure = reason
        log("DELOS output unavailable: $reason")
    }

    /**
     * The frame budget of this draw (Android DelosOutput.onQueueWindow and MediaCodecDecoderRenderer.onBudgetWindow): while the stage
     * runs, every picture is due and those never drawn are missed, and each finished window goes into the tally under the
     * combination that runs now (the stream menu may change it live). Tide's steps are counted where they are made ([frame]).
     */
    private fun measure(picture: Long, ran: Boolean) {
        if (!ran) {
            budgetMeter.reset()
            return
        }
        val now = System.nanoTime()
        budgetMeter.drew(picture, now)
        val window = budgetMeter.close(now) ?: return
        frameBudget.add(FrameBudget.combination(prefs.fps, upscalerActive, mode, supersamplingLevel, frameGenMultiplier),
            window.seconds, window.expected, window.missed, supersampling)
    }

    /**
     * The stream ends (NativeStream.finish; Android MediaCodecDecoderRenderer.recordFrameBudget): each combination measured long
     * enough becomes the device's result, which the Settings notes read.
     */
    fun recordFrameBudget(context: Context) {
        val verdicts = frameBudget.verdicts()
        if (verdicts.isEmpty()) return
        log(frameBudget.describe())
        FrameBudgetStore(context).record(verdicts)
    }

    private fun stage(source: Int, width: Int, height: Int, topRowLast: Boolean, presentationWidth: Int, presentationHeight: Int,
                      picture: Long, glContext: Long, timestampNs: Long, presentNanos: Long, refreshNanos: Long, tenBit: Boolean,
                      hdr: Boolean): Output? {
        place(width, height, presentationWidth, presentationHeight)
        if (!active || width <= 0 || height <= 0 || presentationWidth <= 0 || presentationHeight <= 0) {
            if (tide != null && !frameGenRunning) closeTide()
            return null
        }
        if (glContext != context) {
            // Another context: the old one's objects went with it (or belong to it); start over
            forget()
            context = glContext
        }
        prepareState()
        if (!frameGenRunning && tide != null) closeTide()
        // Frame generation tests the decoded frame before anything is drawn for it (DelosOutput.java:788-800): a repeat of the game's
        // newest picture (a 30 fps game in a 60 fps stream sends every picture twice) needs no new output picture, so DELOS Pearl does
        // not run for it again unless what Pearl draws changed since its last picture; its refresh goes to the next generated step
        val fresh = frameGenRunning && picture != lastPicture
        var kind = LinuxTide.NEW_PICTURE
        if (fresh) {
            try {
                // A held picture was tested already: a second test would find it repeats itself
                kind = if (picture == heldPicture) heldKind else generator().classify(source)
            } catch (e: RuntimeException) {
                stopTide(e)
            }
        }
        val generating = frameGenRunning
        val base = if (upscalerActive) upscaled(source, width, height, topRowLast, presentationWidth, presentationHeight, picture,
            generating, kind, tenBit, hdr, timestampNs) else null
        if (!upscalerActive) scaleDescription = null
        if (!generating) return base
        if (base == null) {
            // The decoded frame itself: a repeat reuses the newest picture only while its size holds
            val settings = listOf<Any>(width, height)
            if (kind == LinuxTide.REPEAT && settings != lastSettings) kind = LinuxTide.UPDATE
            lastSettings = settings
            lastOutput = null
        } else if (kind == LinuxTide.REPEAT && drewPicture) {
            // What Pearl draws changed since its last picture: the repeat's new output picture replaces the newest of the pair
            kind = LinuxTide.UPDATE
        }
        // Frame generation runs at the display's size: the decoded picture larger than it (a 1080p stream on the Steam Deck's
        // 1280 × 800) is resampled to it once per picture, so Tide's passes cost the pixels shown (DeckPerfBlack, 2026-12-13: Tide on
        // the raw 1080p picture, a 960 × 536 luma)
        val picked = base ?: if (width.toLong() * height > presentationWidth.toLong() * presentationHeight) {
            if (generationPicture != picture || generationWidth != presentationWidth || generationHeight != presentationHeight ||
                generationTenBit != tenBit) {
                vertexArray()
                downscaleForGeneration(source, presentationWidth, presentationHeight, tenBit)
                generationPicture = picture
            }
            Output(generationTexture, presentationWidth, presentationHeight, picture)
        } else Output(source, width, height, picture)
        return try {
            frame(generator(), kind, fresh, picked, picture, timestampNs, presentNanos, refreshNanos)
        } catch (e: RuntimeException) {
            stopTide(e)
            picked
        }
    }

    /** DelosOutput.stopFrameGeneration: generation must never take the stream down. */
    private fun stopTide(e: RuntimeException) {
        frameGenFailure = e.message ?: e.toString()
        log("Frame generation stopped: $e")
        closeTide()
    }

    private fun generator(): LinuxTide {
        val generator = tide ?: LinuxTide(frameGenMultiplier).also {
            it.log = log
            tide = it
            log("Frame generation on: up to $frameGenMultiplier frames per game frame")
        }
        if (generator.multiplier() != frameGenMultiplier) generator.setMultiplier(frameGenMultiplier)
        return generator
    }

    /**
     * The upscaler's picture (cached per picture and settings); null after it failed (the picture is drawn directly). With frame
     * generation ([generating]) a picture larger than the display (supersampled, or Sharpen only's at the stream's size) is resampled
     * to the display ([w] × [h]), which Tide works on and the window shows unscaled. An exact repeat ([kind] REPEAT) reuses the cached
     * picture while its settings hold; without frame generation so does a near-empty repeat of the picture Pearl last drew
     * (DelosOutput.java: the drawn picture's quantiser record by its [timestampNs], below a fifth of the stream's mean size, whose
     * picture did not change on the repeat test's grid).
     */
    private fun upscaled(source: Int, width: Int, height: Int, topRowLast: Boolean, w: Int, h: Int, picture: Long, generating: Boolean,
                         kind: Int, tenBit: Boolean, hdr: Boolean, timestampNs: Long): Output? {
        val quality = mode
        val sharpness = outputSharpness()
        val level = supersamplingLevel
        // The neural model is part of what the picture was drawn with: a change shows at once, a repeat included
        val settings = listOf<Any>(width, height, w, h, quality, sharpness, level, topRowLast, generating, tenBit, hdr,
            neuralModel)
        val key = listOf<Any>(picture, source) + settings
        drewPicture = false
        if (key == lastKey) return lastOutput
        val renderedSame = settings == lastSettings && lastOutput != null
        if (kind == LinuxTide.REPEAT && renderedSame) {
            lastKey = key
            return lastOutput
        }
        return try {
            val streamQp = if (quality != UpscalerMode.SHARPEN_ONLY) pearlQuality?.qp() else null
            val qpFrame = streamQp?.drawn(timestampNs) ?: 0L
            var reuse = false
            if (streamQp != null && !generating && PearlSteps.PEARL_REUSE_NEAR_EMPTY) {
                val repeat = pearlRepeat ?: LinuxPictureChange(vertexArray()).also { pearlRepeat = it }
                if (repeat.sample(source) && renderedSame && StreamQp.belowMean(qpFrame)) {
                    repeat.compareNewest()
                    reuse = repeat.difference.below(PearlSteps.REUSE_MAX_CHANGE)
                }
                // A reused frame keeps the reference it repeats
                if (!reuse) repeat.keepNewest()
            } else {
                pearlRepeat?.forget()
            }
            if (reuse) {
                lastKey = key
                return lastOutput
            }
            pearlFrame.clear()
            if (streamQp != null) {
                pearlFrame.meanQstep = streamQp.meanQstep()
                pearlFrame.qstep = streamQp.qstep(qpFrame)
            }
            // With frame generation Pearl keeps its result's luma and carries detail along Tide's motion (a refinement, or a repeat
            // drawn again, of the same picture without motion)
            if (generating) {
                pearlFrame.tide = true
                pearlFrame.samePicture = kind != LinuxTide.NEW_PICTURE
                if (kind == LinuxTide.NEW_PICTURE) tide?.pearlMotion(pearlFrame, width, height)
            }
            readTimes()
            var output = draw(source, width, height, topRowLast, w, h, quality, sharpness, level, tenBit, hdr)
            if (generating && output.width.toLong() * output.height > w.toLong() * h) {
                // Frame generation runs at the display's size (DelosOutput.downscaleForGeneration): at 1440p for a 1080p display
                // Tide's passes cost 1.8 times as much
                output = Output(downscaleForGeneration(output.texture, w, h, tenBit), w, h, output.version)
                generationPicture = -1L
            }
            lastKey = key
            lastSettings = settings
            lastOutput = output
            ranOnce = true
            drewPicture = true
            output
        } catch (e: RuntimeException) {
            // Android: the stage falls back to direct output and reports the upscaler unavailable; a switch tries again
            failure = e.message ?: e.toString()
            log("DELOS output stopped, the picture is drawn directly: $e")
            releaseUpscaler()
            scaleDescription = null
            null
        }
    }

    /**
     * DELOS Tide for this draw (DelosOutput.java:816-865 and onFrameGenTick, 976-1066): a new picture ([fresh], of [kind]) becomes the
     * newest of the pair and shows its anchor (the first frame between the pair) or itself; a draw without one shows the step its
     * refresh is planned for, the steps whose refresh has passed are skipped (late), and between steps the last image stays.
     *
     * The anchor may wait ([TideAnchorPacer], DELOS for Apple's MetalPipeline.select): the draw that takes a picture then only prepares
     * the pair and shows the image before, and a later refresh shows the anchor as the pair's step 0. The draw just before the pair's
     * own picture keeps a new picture back for a refresh, and the draw of that step shows it and then takes the new picture, so every
     * picture is still shown.
     */
    private fun frame(generator: LinuxTide, classified: Int, fresh: Boolean, base: Output, picture: Long, timestampNs: Long,
                      presentNanos: Long, refreshNanos: Long): Output {
        periodNanos = refreshNanos
        readAnchorTimes()
        val offset = if (periodNanos > 0L) Math.round((presentNanos - pictureRefreshNanos).toDouble() / periodNanos).toInt() else 0
        if (fresh) {
            val newPicture = classified == LinuxTide.NEW_PICTURE
            if (newPicture && periodNanos > 0L && generator.anchorDelay() > 0 && generator.nextStepIsPicture()
                && offset == generator.nextOffset() - 1) {
                heldPicture = picture
                heldKind = classified
                // The window draws again on the next refresh, the pair's own picture's
                nextStepNanos = presentNanos + STEP_LEAD_NANOS
                return shown ?: base
            }
            heldPicture = -1L
            lastPicture = picture
            // A waiting anchor's pair shows its own picture on this refresh before the new picture replaces it
            val step = if (newPicture && generator.anchorDelay() > 0) pictureStep(generator, offset, base) else null
            val kind = if (classified == LinuxTide.REPEAT) classified
                else generator.onRealFrame(classified, base.texture, base.width, base.height, timestampNs, refreshNanos)
            if (++tideFrames % 600 == 0L) log("Frame generation: $late late, prep=$prepared, held=$heldPictures; ${generator.summary()}")
            if (kind == LinuxTide.NEW_PICTURE) {
                pictureRefreshNanos = presentNanos
                sampleGpuClock()
                // The draw's refresh is an estimate only when the window swaps without vsync (or the HDR presenter's MAILBOX);
                // without one the draw's own time stands in and neither a wait nor the game's grid is planned
                val lead = (presentNanos - renderStartNanos).takeIf { it > 0L } ?: -1L
                // The anchor shows on the picture's refresh on the game's grid, which an early picture waits for (planPicture)
                val anchorRefresh = planPicture(generator, presentNanos, lead > 0L)
                val hold = if (periodNanos > 0L) ((anchorRefresh - presentNanos + periodNanos / 2) / periodNanos).toInt().coerceAtLeast(0) else 0
                val delay = generator.delayAnchor(anchorPacer.delay(if (lead > 0L) lead + hold * periodNanos else lead, refreshNanos), hold)
                if (delay > 0) {
                    prepared++
                    generator.prepareAnchor()
                    anchorPacer.preparing(generator.pictures, renderStartNanos)
                    timeAnchor(AnchorTime.PREPARED, generator.pictures, 0L, 0)
                    schedule(generator)
                    return step ?: shown ?: base
                }
                val image = if (generator.interpolates()) generator.generateAnchor().also {
                    generator.countAnchorPresented()
                    timeAnchor(AnchorTime.DRAWN, generator.pictures, renderStartNanos, 0)
                } else generator.newestPicture()
                return show(image, base).also { schedule(generator) }
            }
            // A repeat: the refresh is the next step's when one is planned; a refinement is shown when none takes it
            if (!(generator.paired() && generator.hasStep())) {
                if (kind == LinuxTide.UPDATE) show(generator.newestPicture(), base)
                schedule(generator)
                return shown ?: base
            }
        }
        if (generator.hasStep() && periodNanos > 0L) {
            while (generator.hasStep() && generator.nextOffset() < offset) {
                generator.skipStep()
                late++
                budgetMeter.tideStep(late = true)
            }
            if (generator.hasStep() && generator.nextOffset() == offset) {
                val anchor = generator.nextStepIsAnchor()
                val start = if (anchor) timestamp() else 0
                val image = generator.generate()
                if (anchor) timeAnchor(AnchorTime.SHOWN, generator.pictures, 0L, start)
                generator.countPresented()
                budgetMeter.tideStep(late = false)
                show(image, base)
            }
        }
        schedule(generator)
        return shown ?: base
    }

    /**
     * The refresh a new picture's anchor shows on (Android DelosOutput.planHdrPicture, d45850fad): with interpolation and an estimate
     * of the draw's refresh ([planned]), the picture's slot on the game's grid (the previous picture's planned refresh plus its
     * plan's refreshes, TideDecisions.pictureRefreshNs), which a picture early by up to one and a half refreshes waits for and one
     * late by more than half a refresh moves. Presented as soon as possible, where the network delivered a picture within the refresh
     * decided whether its anchor came one, two or three refreshes after the previous picture (a PS5 game at 30 fps with 2x on 90 or
     * 120 Hz); now every pair keeps its planned gaps. Otherwise [presentNanos], the draw's own refresh.
     */
    private fun planPicture(generator: LinuxTide, presentNanos: Long, planned: Boolean): Long {
        if (!planned || periodNanos <= 0L || !generator.interpolates()) {
            gridRefreshNanos = 0L
            return presentNanos
        }
        val slot = if (gridRefreshNanos > 0L) gridRefreshNanos + generator.plannedRefreshes() * periodNanos else 0L
        val refresh = TideDecisions.pictureRefreshNs(presentNanos, slot, periodNanos)
        if (refresh - presentNanos >= periodNanos / 2) heldPictures++
        gridRefreshNanos = refresh
        return refresh
    }

    /**
     * A waiting anchor's pair when a new picture comes ([frame]): its steps whose refresh has passed are skipped and, when its own
     * picture is due on this refresh ([offset]), that picture is shown (the new picture's anchor waits or replaces it on the same
     * refresh, as on Apple). An interpolated step is not shown here: the new picture's anchor is drawn into the same texture.
     */
    private fun pictureStep(generator: LinuxTide, offset: Int, base: Output): Output? {
        if (periodNanos <= 0L) return null
        while (generator.hasStep() && generator.nextOffset() < offset) {
            generator.skipStep()
            late++
            budgetMeter.tideStep(late = true)
        }
        if (!generator.hasStep() || generator.nextOffset() != offset || !generator.nextStepIsPicture()) return null
        val image = generator.generate()
        generator.countPresented()
        budgetMeter.tideStep(late = false)
        return show(image, base)
    }

    /** A GPU timestamp after the commands so far (0 where the GPU's clock cannot be read). */
    private fun timestamp(): Int {
        if (gpuClockOffset == Long.MIN_VALUE) return 0
        val query = LinuxGl.glGenQuery()
        LinuxGl.glQueryCounter(query)
        return query
    }

    /** The picture's work ([kind]) ends with the commands so far; [start] the waiting anchor's own start ([timestamp]). */
    private fun timeAnchor(kind: Int, picture: Long, taken: Long, start: Int) {
        val end = timestamp()
        if (end == 0) {
            if (start != 0) LinuxGl.glDeleteQuery(start)
            return
        }
        anchorTimes.addLast(AnchorTime(kind, picture, taken, start, end))
    }

    /** System.nanoTime against the GPU's clock (GL_TIMESTAMP), read once per picture so its drift does not count. */
    private fun sampleGpuClock() {
        val gpu = LinuxGl.glTimestamp()
        gpuClockOffset = if (gpu > 0L) System.nanoTime() - gpu else Long.MIN_VALUE
    }

    /** The timestamps the GPU has reached, oldest first, into [anchorPacer]. */
    private fun readAnchorTimes() {
        while (anchorTimes.isNotEmpty()) {
            val time = anchorTimes.first()
            if (!LinuxGl.glQueryResultAvailable(time.end)) return
            anchorTimes.removeFirst()
            val offset = gpuClockOffset
            if (offset != Long.MIN_VALUE) {
                val end = LinuxGl.glQueryResult(time.end) + offset
                when (time.kind) {
                    AnchorTime.DRAWN -> anchorPacer.anchorDrawn(time.taken, end)
                    AnchorTime.PREPARED -> anchorPacer.prepared(time.picture, end)
                    AnchorTime.SHOWN -> anchorPacer.anchorDrawn(time.picture, LinuxGl.glQueryResult(time.start) + offset, end)
                }
            }
            if (time.start != 0) LinuxGl.glDeleteQuery(time.start)
            LinuxGl.glDeleteQuery(time.end)
        }
    }

    private fun deleteAnchorTimes() {
        for (time in anchorTimes) {
            if (time.start != 0) LinuxGl.glDeleteQuery(time.start)
            LinuxGl.glDeleteQuery(time.end)
        }
        anchorTimes.clear()
    }

    /** A GPU timestamp that ends a picture's work for [TideAnchorPacer]: [kind] says which report it is. */
    private class AnchorTime(val kind: Int, val picture: Long, val taken: Long, val start: Int, val end: Int) {
        companion object {
            const val DRAWN = 0
            const val PREPARED = 1
            const val SHOWN = 2
        }
    }

    private fun show(texture: Int, base: Output): Output = Output(texture, base.width, base.height, ++version).also { shown = it }

    /** When the window draws for the next step: just after the refresh before the step's own, so the step lands on its refresh. */
    private fun schedule(generator: LinuxTide) {
        nextStepNanos = if (generator.hasStep() && periodNanos > 0L)
            pictureRefreshNanos + (generator.nextOffset() - 1) * periodNanos + STEP_LEAD_NANOS else 0L
    }

    /** When the window must draw again for a generated step (System.nanoTime), 0 when none is planned. */
    fun nextDrawNanos(): Long = if (frameGenRunning) nextStepNanos else 0L

    /** A generated step is due at [now]: the draw must not wait for a decoded picture first. */
    fun stepDue(now: Long): Boolean {
        val next = nextDrawNanos()
        return next != 0L && now >= next - STEP_LEAD_NANOS
    }

    /**
     * DelosOutput.takeFrameGenRates: the game's own frame rate (new pictures) and the rate shown with the generated frames per second
     * since the previous call; null while frame generation does not run or on its first reading. Called by the statistics.
     */
    fun takeFrameGenRates(): FloatArray? {
        val generator = tide
        val now = System.nanoTime()
        if (generator == null || !frameGenRunning) {
            rateTide = null
            return null
        }
        val pictures = generator.pictures
        val generated = generator.generated
        var rates: FloatArray? = null
        if (generator === rateTide && now > rateAtNs) {
            val seconds = (now - rateAtNs) / 1e9f
            val game = (pictures - ratePictures) / seconds
            rates = floatArrayOf(game, game + (generated - rateGenerated) / seconds)
        }
        rateTide = generator
        rateAtNs = now
        ratePictures = pictures
        rateGenerated = generated
        return rates
    }

    private fun closeTide() {
        runCatching { tide?.close() }
        tide = null
        shown = null
        lastPicture = -1L
        gridRefreshNanos = 0L
        heldPicture = -1L
        nextStepNanos = 0L
        releaseGenerationTarget()
    }

    /**
     * Frame generation on a picture larger than the display (DelosOutput.downscaleForGeneration): [source] resampled bilinearly to
     * the display's [w] × [h], the same picture the window's presentation makes of it (DelosOutputPass), made once per picture
     * instead of per shown frame. Tide works on it and the window then shows it and the frames made from it unscaled.
     */
    private fun downscaleForGeneration(source: Int, w: Int, h: Int, tenBit: Boolean): Int {
        if (generationProgram == 0) generationProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, GENERATION_DOWNSCALE)
        if (generationTexture == 0 || generationWidth != w || generationHeight != h || generationTenBit != tenBit) {
            if (generationTexture != 0) LinuxGl.glDeleteTexture(generationTexture)
            generationTexture = LinuxGl.glGenTexture()
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, generationTexture)
            LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, if (tenBit) LinuxGl.GL_RGBA16F else LinuxGl.GL_RGBA8, w, h)
            for ((name, value) in listOf(LinuxGl.GL_TEXTURE_MIN_FILTER to LinuxGl.GL_LINEAR, LinuxGl.GL_TEXTURE_MAG_FILTER to LinuxGl.GL_LINEAR,
                    LinuxGl.GL_TEXTURE_WRAP_S to LinuxGl.GL_CLAMP_TO_EDGE, LinuxGl.GL_TEXTURE_WRAP_T to LinuxGl.GL_CLAMP_TO_EDGE)) {
                LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, name, value)
            }
            if (generationFramebuffer == 0) generationFramebuffer = LinuxGl.glGenFramebuffer()
            LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, generationFramebuffer)
            LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, generationTexture, 0)
            LinuxGl.glDrawBuffers(intArrayOf(LinuxGl.GL_COLOR_ATTACHMENT0))
            check(LinuxGl.glCheckFramebufferStatus(LinuxGl.GL_FRAMEBUFFER) == LinuxGl.GL_FRAMEBUFFER_COMPLETE) { "Frame generation framebuffer" }
            generationWidth = w
            generationHeight = h
            generationTenBit = tenBit
        }
        LinuxGl.glBindVertexArray(vertexArray)
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, generationFramebuffer)
        LinuxGl.glViewport(0, 0, w, h)
        LinuxGl.glUseProgram(generationProgram)
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(generationProgram, "size"), w.toFloat(), h.toFloat())
        LinuxTide.sampler(generationProgram, 0, "src", source)
        LinuxGl.glDrawArrays(LinuxGl.GL_TRIANGLE_STRIP, 0, 4)
        return generationTexture
    }

    private fun releaseGenerationTarget() {
        runCatching {
            if (generationTexture != 0) LinuxGl.glDeleteTexture(generationTexture)
            if (generationFramebuffer != 0) LinuxGl.glDeleteFramebuffer(generationFramebuffer)
            if (generationProgram != 0) LinuxGl.glDeleteProgram(generationProgram)
        }
        generationTexture = 0
        generationFramebuffer = 0
        generationProgram = 0
        generationWidth = 0
        generationHeight = 0
        generationPicture = -1L
    }

    private fun draw(source: Int, width: Int, height: Int, topRowLast: Boolean, w: Int, h: Int, quality: UpscalerMode, sharpness: Int,
                     level: Int, tenBit: Boolean, hdr: Boolean): Output {
        vertexArray()
        if (drawnQuality != quality) {
            drawnQuality = quality
            log("DELOS output quality: " + quality.value())
        }
        val sharpenOnly = quality == UpscalerMode.SHARPEN_ONLY
        val internalWidth: Int
        val internalHeight: Int
        if (sharpenOnly) {
            // No scaling at any supersampling level: the internal size is the stream's, only the pass runs (DelosOutput.java:756-760)
            internalWidth = width
            internalHeight = height
            supersampling = false
        } else {
            if (plan == null || plannedWidth != w || plannedHeight != h || plannedLevel != level) {
                plan = DelosOutputDimensions.plan(width, height, w, h, maxTextureSize, level)
                plannedWidth = w
                plannedHeight = h
                plannedLevel = level
            }
            val dimensions = plan!!
            internalWidth = dimensions.internalWidth
            internalHeight = dimensions.internalHeight
            supersampling = dimensions.isSupersampling
        }
        ensureOutput(internalWidth, internalHeight, tenBit)
        prepareState()
        val query = queries[nextQuery].let { if (it != 0) it else LinuxGl.glGenQuery().also { id -> queries[nextQuery] = id } }
        LinuxGl.glBeginQuery(LinuxGl.GL_TIME_ELAPSED, query)
        try {
            if (sharpenOnly) {
                if (sharpenProgram == 0) createSharpen()
                LinuxGl.glBindVertexArray(vertexArray)
                LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, outputFramebuffer)
                LinuxGl.glViewport(0, 0, internalWidth, internalHeight)
                LinuxGl.glUseProgram(sharpenProgram)
                LinuxGl.glUniform4f(sharpenViewport, 1f / width, 1f / height, width.toFloat(), height.toFloat())
                LinuxGl.glUniform1f(sharpenStrength, sharpness / 100f)
                LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
                LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, source)
                LinuxGl.glBindSampler(0, 0)
                LinuxGl.glUniform1i(sharpenSource, 0)
                LinuxGl.glDrawArrays(LinuxGl.GL_TRIANGLE_STRIP, 0, 4)
            } else {
                // DELOS Pearl reconstructs at the internal size; the window's draw only resamples to the display (DelosOutput.java:792-803)
                // A ten-bit picture keeps its precision in Pearl's stream-size pictures (Pearl.java's tenBit), and the Neural model
                // setting changes the net live: a new Pearl for either
                val net = neuralModel
                val stage = pearl?.takeIf { pearlTenBit == tenBit && pearlNet == net } ?: run {
                    pearl?.release()
                    pearl = null
                    pearlTenBit = tenBit
                    pearlNet = net
                    LinuxPearl(tenBit, LinuxPearl.load(net)).also { pearl = it }
                }
                stage.render(source, width, height, topRowLast, outputFramebuffer, internalWidth, internalHeight, sharpness / 100f, hdr,
                    pearlQuality?.qn() ?: PearlQuality.normalised(0.125f), pearlFrame)
            }
        } finally {
            LinuxGl.glEndQuery(LinuxGl.GL_TIME_ELAPSED)
            queryPending[nextQuery] = true
            nextQuery = (nextQuery + 1) % QUERIES
        }
        val error = LinuxGl.glGetError()
        check(error == LinuxGl.GL_NO_ERROR) { "GL error 0x" + Integer.toHexString(error) }
        val logged = listOf(width, height, internalWidth, internalHeight, w, h)
        if (logged != loggedSizes) {
            loggedSizes = logged
            log("DELOS output: " + width + "x" + height + " -> " + internalWidth + "x" + internalHeight + " -> " + w + "x" + h +
                (if (supersampling) " (supersampling)" else ""))
        }
        scaleDescription = when {
            sharpenOnly -> "Sharpen only: $w × $h"
            supersampling -> "Supersampled to: $internalWidth × $internalHeight"
            else -> "Upscaled to: $w × $h"
        }
        return Output(outputTexture, internalWidth, internalHeight, ++version)
    }

    /** The stage's vertex array (made with the context's first draw, which logs the GL it runs on). */
    private fun vertexArray(): Int {
        if (vertexArray == 0) {
            vertexArray = LinuxGl.glGenVertexArray()
            maxTextureSize = LinuxGl.glGetInteger(LinuxGl.GL_MAX_TEXTURE_SIZE)
            log("DELOS output on " + LinuxGl.glGetString(LinuxGl.GL_RENDERER) + ", OpenGL " + LinuxGl.glGetString(LinuxGl.GL_VERSION))
        }
        return vertexArray
    }

    /** Skia's state that the passes must not inherit: scissor, blending, stencil, sRGB writes, masks and its bound buffers. */
    private fun prepareState() {
        for (capability in intArrayOf(LinuxGl.GL_SCISSOR_TEST, LinuxGl.GL_BLEND, LinuxGl.GL_STENCIL_TEST, LinuxGl.GL_DEPTH_TEST,
                LinuxGl.GL_CULL_FACE, LinuxGl.GL_FRAMEBUFFER_SRGB, LinuxGl.GL_DITHER)) LinuxGl.glDisable(capability)
        LinuxGl.glColorMask(true, true, true, true)
        LinuxGl.glBindBuffer(LinuxGl.GL_PIXEL_UNPACK_BUFFER, 0)
        // An error Skia's own calls left is not the stage's
        repeat(8) { if (LinuxGl.glGetError() == LinuxGl.GL_NO_ERROR) return }
    }

    /** The stage's own picture at the internal size (RGBA8 for SDR, RGBA16F for ten-bit video: DelosOutput.java:599) and its framebuffer. */
    private fun ensureOutput(width: Int, height: Int, tenBit: Boolean) {
        if (outputTexture != 0 && outputTextureWidth == width && outputTextureHeight == height && outputTenBit == tenBit) return
        if (outputTexture == 0) outputTexture = LinuxGl.glGenTexture()
        if (outputFramebuffer == 0) outputFramebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, outputTexture)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MIN_FILTER, LinuxGl.GL_LINEAR)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAG_FILTER, LinuxGl.GL_LINEAR)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_S, LinuxGl.GL_CLAMP_TO_EDGE)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_T, LinuxGl.GL_CLAMP_TO_EDGE)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAX_LEVEL, 0)
        if (tenBit) LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA16F, width, height, LinuxGl.GL_RGBA, LinuxGl.GL_HALF_FLOAT)
        else LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA8, width, height, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_BYTE)
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, outputFramebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, outputTexture, 0)
        LinuxGl.glDrawBuffers(intArrayOf(LinuxGl.GL_COLOR_ATTACHMENT0))
        check(LinuxGl.glCheckFramebufferStatus(LinuxGl.GL_FRAMEBUFFER) == LinuxGl.GL_FRAMEBUFFER_COMPLETE) { "DELOS output framebuffer" }
        outputTextureWidth = width
        outputTextureHeight = height
        outputTenBit = tenBit
        lastKey = null
        lastOutput = null
    }

    private fun createSharpen() {
        sharpenProgram = LinuxGlPrograms.program(SHARPEN_VERTEX, LinuxGlPrograms.asset("delos/sharpen_only.frag"))
        sharpenViewport = LinuxGl.glGetUniformLocation(sharpenProgram, "ViewportInfo[0]")
        sharpenStrength = LinuxGl.glGetUniformLocation(sharpenProgram, "sharpenStrength")
        sharpenSource = LinuxGl.glGetUniformLocation(sharpenProgram, "ps0")
    }

    /** The finished timer queries, oldest first: the stage's GPU time, smoothed as DelosOutput's gpuTimeMs (0.8 / 0.2). */
    private fun readTimes() {
        for (step in 0 until QUERIES) {
            val index = (nextQuery + step) % QUERIES
            if (!queryPending[index] || !LinuxGl.glQueryResultAvailable(queries[index])) continue
            queryPending[index] = false
            val ms = LinuxGl.glQueryResult(queries[index]) / 1_000_000f
            gpuTimeMs = if (gpuTimeMs == 0f) ms else gpuTimeMs * .8f + ms * .2f
        }
    }

    private fun releaseUpscaler() {
        runCatching {
            pearl?.release()
            pearlRepeat?.close()
            if (sharpenProgram != 0) LinuxGl.glDeleteProgram(sharpenProgram)
            if (outputTexture != 0) LinuxGl.glDeleteTexture(outputTexture)
            if (outputFramebuffer != 0) LinuxGl.glDeleteFramebuffer(outputFramebuffer)
        }
        pearl = null
        pearlRepeat = null
        sharpenProgram = 0
        outputTexture = 0
        outputFramebuffer = 0
        outputTextureWidth = 0
        outputTextureHeight = 0
        plan = null
        lastKey = null
        lastSettings = null
        lastOutput = null
    }

    /** Frees the stage's GL objects, with the context they were made in current (the drawing thread). */
    fun release() {
        releaseUpscaler()
        closeTide()
        runCatching {
            if (vertexArray != 0) LinuxGl.glDeleteVertexArray(vertexArray)
            for (query in queries) if (query != 0) LinuxGl.glDeleteQuery(query)
            deleteAnchorTimes()
        }
        forget()
    }

    /** Drops every GL name without deleting it (its context is gone or is not current). */
    private fun forget() {
        pearl = null
        pearlRepeat = null
        sharpenProgram = 0
        outputTexture = 0
        outputFramebuffer = 0
        outputTextureWidth = 0
        outputTextureHeight = 0
        vertexArray = 0
        queries.fill(0)
        queryPending.fill(false)
        plan = null
        lastKey = null
        lastSettings = null
        lastOutput = null
        tide = null
        shown = null
        lastPicture = -1L
        heldPicture = -1L
        gridRefreshNanos = 0L
        anchorTimes.clear()
        nextStepNanos = 0L
        generationTexture = 0
        generationFramebuffer = 0
        generationProgram = 0
        generationWidth = 0
        generationHeight = 0
        generationPicture = -1L
    }

    companion object {
        private const val QUERIES = 4
        /** The display-size copy for frame generation: one bilinear tap per pixel (supersample_present.frag's resample). */
        private const val GENERATION_DOWNSCALE = "#version 310 es\nprecision highp float; uniform sampler2D src; uniform vec2 size;\n" +
            "out vec4 color; void main(){ color=vec4(textureLod(src,gl_FragCoord.xy/size,0.0).rgb,1.0); }"
        /** How long after the refresh before a step's own the window draws it (so it lands on its refresh, not the one before). */
        private const val STEP_LEAD_NANOS = 1_000_000L

        /**
         * The sharpening the stage draws, 0-100 (MediaCodecDecoderRenderer.java:1498 effectiveSharpness): DELOS Pearl draws the
         * setting as more of its own detail step, Sharpen only starts from 50 % with the setting adding up to the other half, and
         * without the upscaler nothing is sharpened.
         */
        fun effectiveSharpness(requested: Boolean, mode: UpscalerMode, setting: Int): Int {
            if (!requested) return 0
            return if (mode == UpscalerMode.SHARPEN_ONLY) 50 + setting / 2 else setting
        }

        /** Sharpen only's vertex stage: the fragment's texture coordinate as Android's output stage passes it (`in_TEXCOORD0`). */
        const val SHARPEN_VERTEX = "#version 310 es\nlayout(location=0) out highp vec4 in_TEXCOORD0;\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); in_TEXCOORD0=vec4(p,0.0,0.0); gl_Position=vec4(p*2.0-1.0,0,1); }"
    }
}
