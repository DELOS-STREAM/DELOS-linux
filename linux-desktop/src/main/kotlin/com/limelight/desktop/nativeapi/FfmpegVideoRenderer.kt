// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.binding.video.FrameTimes
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.binding.video.LatencyStages
import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.BackendTexture
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceOrigin

/** Where a decoded picture is. */
sealed interface VideoPicture

/** In CPU memory: planar 4:2:0, a luma plane and Cb and Cr planes at half size, in Skia-owned memory. */
class Yuv420Slot internal constructor(val luma: Bitmap, val cb: Bitmap, val cr: Bitmap) : VideoPicture {
    internal val planes get() = listOf(luma, cb, cr)

    internal fun close() = planes.forEach { it.close() }
}

/** On the GPU, already in colour: [slot] of the video engine's RGB ring [generation] (`video_gl_frames.h`). */
data class GpuSlot(val generation: Long, val slot: Int) : VideoPicture

/**
 * In CPU memory, already in colour: an HDR stream's SDR picture (RGBA8, the HDR presenter's tone mapping), which the DELOS window shows
 * until the stream window takes over ([FfmpegVideoRenderer.publishSdrPicture]). The bitmap has the largest picture's size; a frame
 * uses its top-left part.
 */
class RgbaSlot internal constructor(val bitmap: Bitmap) : VideoPicture {
    internal fun close() = bitmap.close()
}

data class PresentedVideoFrame(
    val picture: VideoPicture,
    val width: Int,
    val height: Int,
    val frameNumber: Int,
    val presentationTimeUs: Long,
    val hdr: Boolean,
    /** Moonlight's COLORSPACE_* of the picture's matrix. */
    val colorSpace: Int,
    val fullRange: Boolean,
    val presentationId: Long,
    /** When the decoded, converted frame became available to draw (System.nanoTime); 0 when unknown. */
    val availableNanos: Long = 0L,
)

data class VideoRenderCounters(
    val delivered: Long,
    val composeDrawCallbacks: Long,
    val dropped: Long,
    val latestFrameNumber: Int?,
    val retainedNativeBuffers: Int,
    val composeSurfaceAttachments: Int,
    val composeDrawsInFlight: Int,
    val cleanupPending: Boolean,
    val skippedComposeFrames: Long,
    /** Of the delivered frames, those that stayed on the GPU ([GpuSlot]). */
    val gpuDelivered: Long,
)

/**
 * The stream's video for the DELOS window. A VA-API frame stays on the GPU: the video engine turns it into RGB in a slot the
 * window's GL reads as a texture ([GpuSlot]). Any other frame (software decoding, or where that does not work) comes as planar
 * 4:2:0 in one of [FRAME_SLOTS] Skia-owned slots, and the window's GPU turns it into colour while drawing ([drawFrame]). Native audio
 * is decoded and played separately.
 */
class FfmpegVideoRenderer(
    val sessionId: String = java.util.UUID.randomUUID().toString(),
    private val selectedPresentation: String = "compose",
    private val selectedRendererImplementation: String = "",
) : NativeStreamRenderer {
    /** The Skia context of the window's GL, on the drawing thread; the pipeline smoke brings its own. */
    var gpuContext: () -> DirectContext? = SkikoGlContext::current
    // The GPU slots' images in the context that imported them (drawing thread only)
    private val gpuImages = arrayOfNulls<Image>(FRAME_SLOTS)
    private var gpuImagesGeneration = 0L
    private var gpuImagesContext: DirectContext? = null
    private val mutableFrame = MutableStateFlow<PresentedVideoFrame?>(null)
    val frame: StateFlow<PresentedVideoFrame?> = mutableFrame
    private val mutableDecoderStatus = MutableStateFlow("decoder status pending")
    val decoderStatus: StateFlow<String> = mutableDecoderStatus
    private var slots: List<Yuv420Slot> = emptyList()
    private val retiredSlots = mutableListOf<Yuv420Slot>()
    private var sdrSlots: List<RgbaSlot> = emptyList()
    private var sdrNext = 0
    private var lumaRowBytes = 0
    private var chromaRowBytes = 0
    private var streamWidth = 0
    private var streamHeight = 0
    private var streamFps = 60
    private var refreshPacing: RefreshFramePacing? = null
    private var nanoPacing: NanoFramePacing? = null
    @Volatile private var phaseLock: com.limelight.binding.video.LinuxPhaseLock? = null
    private var phaseDrawId = 0L
    private var phaseDrawStart = 0L
    private var phaseFollowUp = false
    @Volatile private var pacedFrames: PacedFrameQueue<PresentedVideoFrame>? = null
    private var nextGpuSlot = 0
    private var queuedGpuGeneration = 0L
    private var lastGridDraw = 0L
    private var lastGridPeriod = 0L

    @Synchronized
    internal fun configureWindowPacing(mode: WindowPacingMode, refreshHz: Int, fps: Int) {
        if (mode == WindowPacingMode.LATENCY) return
        val now = System.nanoTime()
        val period = 1_000_000_000L / refreshHz
        when (mode) {
            WindowPacingMode.PHASE_LOCK -> phaseLock = com.limelight.binding.video.LinuxPhaseLock()
            WindowPacingMode.FAST -> nanoPacing = NanoFramePacing(fps, refreshHz)
            else -> refreshPacing = RefreshFramePacing(mode == WindowPacingMode.BALANCED, 800_000_000L / fps).apply {
                publish(now + period, now + period - WindowFramePacer.SLACK_NANOS, period)
            }
        }
        pacedFrames = PacedFrameQueue(FRAME_SLOTS - 2)
    }

    override fun usesPacedSlots(): Boolean = pacedFrames != null

    internal val usesPhaseLock: Boolean get() = phaseLock != null

    @Synchronized
    internal fun phaseWaitDeadlineNs(): Long = phaseLock?.waitUntilNs ?: 0L

    @Synchronized
    override fun chooseVideoSlot(preferred: Int, gpu: Boolean): Int {
        val queue = pacedFrames ?: return preferred
        val first = if (gpu) FRAME_SLOTS else 0
        val key = queue.writableSlot(first, FRAME_SLOTS, if (gpu) nextGpuSlot else preferred)
        if (key < 0) return -1
        return (key - first).also { if (gpu) nextGpuSlot = (it + 1) % FRAME_SLOTS }
    }

    @Synchronized
    internal fun beginWindowDraw(now: Long, present: Long, period: Long): PresentedVideoFrame? {
        val queue = pacedFrames ?: return mutableFrame.value
        val phase = phaseLock
        if (phase != null) {
            val draw = phase.select(present, present - WindowFramePacer.SLACK_NANOS, period, queue.nextTarget != null)
            val picture = queue.beginDraw(if (draw) Long.MAX_VALUE else Long.MIN_VALUE)
            phaseFollowUp = draw
            if (draw && !phase.forced && picture != null) {
                phaseDrawId = picture.presentationId
                phaseDrawStart = System.nanoTime()
            }
            return picture
        }
        refreshPacing?.publish(present, present - WindowFramePacer.SLACK_NANOS, period)
        val fast = nanoPacing != null
        val limit = if (fast) now else if (present > lastGridDraw + period / 2) present else Long.MIN_VALUE
        val next = queue.nextTarget
        val picture = queue.beginDraw(limit)
        if (next != null && next <= limit) {
            if (fast) nanoPacing?.presented(next)
            else {
                lastGridDraw = present
                lastGridPeriod = period
            }
        }
        return picture
    }

    @Synchronized
    internal fun endWindowDraw() {
        pacedFrames?.endDraw()
        if (phaseDrawId != 0L) {
            if (lastDrawnPresentation.get() == phaseDrawId) phaseLock?.onDrawn(System.nanoTime() - phaseDrawStart)
            phaseDrawId = 0L
        }
    }

    @Synchronized
    internal fun nextWindowDraw(): Long? {
        val pending = pacedFrames?.nextTarget
        phaseLock?.let { return if (pending != null || phaseFollowUp) it.nextRefreshNs + 1 else null }
        return pending?.let { if (nanoPacing != null) it else maxOf(it, lastGridDraw + lastGridPeriod) - WindowFramePacer.SLACK_NANOS }
    }
    private var sdlTimer: Timer? = null
    private var composeSurfaceAttachments = 0
    private var composeDrawsInFlight = 0
    private var cleanupRequested = false
    private var resourceReleaseQueued = false
    /** Signalled when a frame is published, for a pacer waiting in [awaitFrame]. */
    private val frameLock = java.util.concurrent.locks.ReentrantLock()
    private val frameArrived = frameLock.newCondition()
    private val pathLog = VideoPathLog { System.err.println("[DELOS render ts=${java.time.Instant.now()} session=$sessionId] $it") }
    @Volatile private var running = false
    private val presentationSequence = java.util.concurrent.atomic.AtomicLong()
    private val deliveredFrames = java.util.concurrent.atomic.AtomicLong()
    private val gpuDeliveredFrames = java.util.concurrent.atomic.AtomicLong()
    private val composeDrawCallbacks = java.util.concurrent.atomic.AtomicLong()
    private val droppedFrames = java.util.concurrent.atomic.AtomicLong()
    private val lastDrawnPresentation = java.util.concurrent.atomic.AtomicLong(-1)
    private val skippedComposeFrames = java.util.concurrent.atomic.AtomicLong()
    private val composeDrawTimes = java.util.concurrent.ConcurrentLinkedDeque<Long>()

    override fun onDecoderStatus(description: String) {
        mutableDecoderStatus.value = description
    }

    fun composeDrawsPerSecond(): Int {
        val cutoff = System.nanoTime() - 1_000_000_000L
        while (true) {
            val first = composeDrawTimes.peekFirst() ?: break
            if (first >= cutoff) break
            composeDrawTimes.pollFirst()
        }
        return composeDrawTimes.size
    }

    /** The video format the stream negotiated (Moonlight's VIDEO_FORMAT_*), 0 before the video starts. */
    @Volatile var videoFormat = 0
        private set

    /** A decoded frame has been drawn (the loader may open onto the stream). */
    val hasDrawnFrame: Boolean get() = lastDrawnPresentation.get() > 0

    /** Allocates Skia-owned 4:2:0 planes; JNI/FFmpeg writes into these addresses, the window's GPU reads them. */
    @Synchronized
    override fun setupVideo(format: Int, width: Int, height: Int, frameRate: Int): LongArray {
        check(!cleanupRequested) { "Video renderer has already been cleaned up" }
        // PyroWave's frames come here when the window's GL cannot read its Vulkan images (pyrowave_video.h): 4:2:0 planes as well
        require(format and (MoonBridge.VIDEO_FORMAT_MASK_H264 or MoonBridge.VIDEO_FORMAT_MASK_H265 or MoonBridge.VIDEO_FORMAT_MASK_AV1 or
                MoonBridge.VIDEO_FORMAT_MASK_PYROWAVE) != 0) {
            "Linux renderer supports H.264, HEVC, AV1 and PyroWave"
        }
        require(width > 0 && height > 0 && frameRate > 0)
        streamWidth = width
        streamHeight = height
        streamFps = frameRate
        videoFormat = format
        if (slots.isNotEmpty() && slots.first().luma.width == width && slots.first().luma.height == height) {
            return addresses()
        }
        val chromaWidth = (width + 1) / 2
        val chromaHeight = (height + 1) / 2
        val nextSlots = mutableListOf<Yuv420Slot>()
        try {
            repeat(FRAME_SLOTS) {
                val planes = mutableListOf<Bitmap>()
                try {
                    planes += planeBitmap(width, height)
                    planes += planeBitmap(chromaWidth, chromaHeight)
                    planes += planeBitmap(chromaWidth, chromaHeight)
                } catch (failure: Throwable) {
                    planes.forEach { it.close() }
                    throw failure
                }
                nextSlots += Yuv420Slot(planes[0], planes[1], planes[2])
            }
        } catch (failure: Throwable) {
            nextSlots.forEach { it.close() }
            throw failure
        }

        // Keep the old decoder targets alive until all replacement surfaces have
        // distinct storage. Freeing first lets Skia immediately recycle the same
        // addresses, which can alias Moonlight's in-flight frame buffers during a
        // resolution change.
        retiredSlots += slots
        slots = nextSlots
        lumaRowBytes = width
        chromaRowBytes = chromaWidth
        mutableFrame.value = null
        pacedFrames?.clear()
        refreshPacing?.reset()
        phaseLock?.reset()
        return addresses()
    }

    /** One plane: one byte a sample, packed rows. */
    private fun planeBitmap(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap()
        try {
            check(bitmap.setImageInfo(ImageInfo(width, height, ColorType.GRAY_8, ColorAlphaType.OPAQUE), width) && bitmap.allocPixels()) {
                "Could not allocate a Skia video plane"
            }
        } catch (failure: Throwable) {
            bitmap.close()
            throw failure
        }
        return bitmap
    }

    /** The slots' luma, Cb and Cr addresses (each plane's for every slot in turn), then the luma and the chroma row bytes (the native bridge's layout). */
    @Synchronized
    private fun addresses(): LongArray =
        (slots.map { pixelAddress(it.luma) } + slots.map { pixelAddress(it.cb) } + slots.map { pixelAddress(it.cr) } +
            listOf(lumaRowBytes.toLong(), chromaRowBytes.toLong()))
            .toLongArray()

    private fun pixelAddress(bitmap: Bitmap): Long {
        val pixmap = checkNotNull(bitmap.peekPixels()) { "Skia video bitmap has no pixels" }
        return try { pixmap.addr } finally { pixmap.close() }
    }

    @Synchronized
    override fun startVideo() {
        running = true
        val refresh = if (GraphicsEnvironment.isHeadless()) null
            else runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode.refreshRate }.getOrNull()
        System.err.println("[DELOS render ts=${java.time.Instant.now()} session=$sessionId] Frame pacing: target ${refresh?.takeIf { it > 0 } ?: "unknown"} Hz with $streamFps FPS stream; the newest decoded frame is drawn as soon as the window can draw it")
        // A window that does not draw with OpenGL cannot read GPU frames: the decoder's frames go through the CPU from the start
        VideoPaths.gpuFramesRefusal(SkikoGlContext.windowRenderApi())?.let { NativeVideoFrames.disable(it) }
        val presentation = System.getenv("DELOS_VIDEO_PRESENTATION") ?: selectedPresentation
        if (presentation == "egl") {
            val startOnUi = Runnable {
                if (!running) return@Runnable
                val started = runCatching { NativeEglVideoPresentation.nativeStart(streamWidth, streamHeight, streamFps) }.getOrDefault(false)
                if (!started) System.err.println("[DELOS EGL] startup failed; native frame delivery is using the Compose fallback")
            }
            if (SwingUtilities.isEventDispatchThread()) startOnUi.run() else EventQueue.invokeLater(startOnUi)
            return
        }
        if (presentation !in setOf("sdl", "compare")) return
        val startOnUi = Runnable {
            if (!running || sdlTimer != null) return@Runnable
            val started = runCatching { NativeSdlVideoPresentation.nativeStart(streamWidth, streamHeight, streamFps, selectedRendererImplementation) }.getOrDefault(false)
            if (!started) {
                System.err.println("[DELOS SDL video] UI-thread initialization failed; frames continue through Compose fallback")
                return@Runnable
            }
            sdlTimer = Timer((1000 / streamFps).coerceAtLeast(1)) {
                if (!NativeSdlVideoPresentation.nativeRender()) {
                    System.err.println("[DELOS SDL video] native renderer unavailable/degraded; disabling it for this session; Compose fallback remains active")
                    sdlTimer?.stop()
                    sdlTimer = null
                    NativeSdlVideoPresentation.nativeStop()
                }
            }.also { it.start() }
        }
        if (SwingUtilities.isEventDispatchThread()) startOnUi.run() else EventQueue.invokeLater(startOnUi)
    }
    @Synchronized
    override fun stopVideo() {
        running = false
        EventQueue.invokeLater {
            sdlTimer?.stop()
            sdlTimer = null
            runCatching { NativeSdlVideoPresentation.nativeStop() }
            runCatching { NativeEglVideoPresentation.nativeStop() }
        }
    }

    /** Called by the decoder callback after a hardware AVFrame reference enters the bounded native queue. */
    @Synchronized
    override fun cleanupVideo() {
        running = false
        mutableFrame.value = null
        pacedFrames?.clear()
        cleanupRequested = true
        scheduleResourceReleaseIfDetached()
        EventQueue.invokeLater {
            sdlTimer?.stop()
            sdlTimer = null
            runCatching { NativeSdlVideoPresentation.nativeStop() }
            runCatching { NativeEglVideoPresentation.nativeStop() }
        }
    }

    /** The Compose surface holds a lease while any frame's planes can be in a Skia display list. */
    @Synchronized
    fun attachComposeSurface() {
        check(!cleanupRequested) { "Cannot attach a disposed video renderer" }
        composeSurfaceAttachments++
    }

    @Synchronized
    fun detachComposeSurface() {
        check(composeSurfaceAttachments > 0) { "Compose video surface detached without a matching attach" }
        composeSurfaceAttachments--
        scheduleResourceReleaseIfDetached()
    }

    @Synchronized
    fun beginComposeDraw(frame: PresentedVideoFrame) {
        if (frame.presentationId > 0) composeDrawsInFlight++
    }

    @Synchronized
    fun endComposeDraw(frame: PresentedVideoFrame) {
        if (frame.presentationId > 0) {
            check(composeDrawsInFlight > 0) { "Compose draw lease released without a matching acquire" }
            composeDrawsInFlight--
            scheduleResourceReleaseIfDetached()
        }
    }

    @Synchronized
    private fun scheduleResourceReleaseIfDetached() {
        if (!cleanupRequested || composeSurfaceAttachments != 0 || composeDrawsInFlight != 0 || resourceReleaseQueued) return
        resourceReleaseQueued = true
        // Run after the current Compose/Skiko paint event and one further AWT
        // queue turn. This prevents closing a Skia Bitmap while PainterNode is
        // rasterizing the corresponding image on AWT-EventQueue-0.
        EventQueue.invokeLater {
            EventQueue.invokeLater {
                val release = synchronized(this) {
                    resourceReleaseQueued = false
                    if (!cleanupRequested || composeSurfaceAttachments != 0 || composeDrawsInFlight != 0) {
                        emptyList()
                    } else {
                        ((retiredSlots + slots).map { slot -> slot::close } + sdrSlots.map { slot -> slot::close }).also {
                            retiredSlots.clear()
                            slots = emptyList()
                            sdrSlots = emptyList()
                            lumaRowBytes = 0
                            chromaRowBytes = 0
                            cleanupRequested = false
                        }
                    }
                }
                release.forEach { close -> runCatching { close() } }
                synchronized(this) { scheduleResourceReleaseIfDetached() }
            }
        }
    }

    @Synchronized
    override fun onVideoFramePresented(
        slot: Int, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long, hdr: Boolean, colorSpace: Int, fullRange: Boolean,
    ): Boolean {
        if (!running || slot !in slots.indices) {
            droppedFrames.incrementAndGet()
            return false
        }
        val target = slots[slot]
        target.planes.forEach { it.notifyPixelsChanged() }
        pathLog.frame(false, mutableDecoderStatus.value)
        if (!publish(PresentedVideoFrame(target, width, height, frameNumber, presentationTimeUs, hdr, colorSpace, fullRange,
                presentationSequence.incrementAndGet(), System.nanoTime()), slot)) return false
        deliveredFrames.incrementAndGet()
        return true
    }

    @Synchronized
    override fun onGpuFramePresented(slot: Int, generation: Long, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long): Boolean {
        if (!running) {
            droppedFrames.incrementAndGet()
            return false
        }
        // The picture is already in colour; the matrix and range fields do not apply to it
        if (queuedGpuGeneration != generation) {
            if (queuedGpuGeneration != 0L) {
                pacedFrames?.clear()
                refreshPacing?.reset()
                phaseLock?.reset()
            }
            queuedGpuGeneration = generation
        }
        if (!publish(PresentedVideoFrame(GpuSlot(generation, slot), width, height, frameNumber, presentationTimeUs, false, 1, true,
                presentationSequence.incrementAndGet(), System.nanoTime()), FRAME_SLOTS + slot)) return false
        deliveredFrames.incrementAndGet()
        gpuDeliveredFrames.incrementAndGet()
        pathLog.frame(true, mutableDecoderStatus.value)
        return true
    }

    /**
     * An HDR stream's newest SDR picture becomes the frame the window draws next (the HDR stream window is hidden until the launch
     * tunnel has opened): [copy] writes it at the address it gets, rows the given bytes apart, within [maxWidth] × [maxHeight], and
     * returns its width and height, null when there is none. The copy runs under this renderer's lock, so the pictures' memory is
     * never freed under it. False once the video has stopped.
     */
    @Synchronized
    fun publishSdrPicture(maxWidth: Int, maxHeight: Int, copy: (address: Long, rowBytes: Int) -> IntArray?): Boolean {
        if (!running) return false
        if (sdrSlots.isEmpty()) sdrSlots = List(FRAME_SLOTS) { RgbaSlot(rgbaBitmap(maxWidth, maxHeight)) }
        val slot = sdrSlots[sdrNext]
        sdrNext = (sdrNext + 1) % sdrSlots.size
        val size = copy(pixelAddress(slot.bitmap), slot.bitmap.rowBytes) ?: return false
        slot.bitmap.notifyPixelsChanged()
        publish(PresentedVideoFrame(slot, size[0], size[1], 0, 0L, false, 1, true, presentationSequence.incrementAndGet(), System.nanoTime()))
        deliveredFrames.incrementAndGet()
        return true
    }

    private fun rgbaBitmap(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap()
        try {
            check(bitmap.allocPixels(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE))) { "Could not allocate an SDR picture" }
        } catch (failure: Throwable) {
            bitmap.close()
            throw failure
        }
        return bitmap
    }

    /**
     * Makes [frame] the one the window draws next. A frame that was not drawn yet gives way to it (the newest frame wins at each draw,
     * as Moonlight Qt draws the newest decoded frame; [recordComposeDraw] counts the ones that went undrawn), and a pacer waiting in
     * [awaitFrame] wakes.
     */
    @Synchronized
    private fun publish(frame: PresentedVideoFrame, slot: Int? = null): Boolean {
        val queue = pacedFrames
        if (queue != null && slot != null) {
            val now = frame.availableNanos
            val phase = phaseLock
            phase?.onDecoded(now)
            val target = when {
                phase != null -> 0L
                refreshPacing != null -> checkNotNull(refreshPacing).target(now)
                else -> checkNotNull(nanoPacing).target(now, frame.presentationTimeUs)
            }
            if (!queue.enqueue(target, slot, frame, replacePending = nanoPacing != null || phase != null)) {
                refreshPacing?.reject(checkNotNull(queue.lastTarget))
                droppedFrames.incrementAndGet()
                return false
            }
        }
        mutableFrame.value = frame
        frameLock.withLock { frameArrived.signalAll() }
        return true
    }

    /** A frame newer than the last drawn one is there. */
    val hasUndrawnFrame: Boolean get() = mutableFrame.value.let { it != null && it.presentationId > lastDrawnPresentation.get() }

    /** Waits until [hasUndrawnFrame] or until [deadlineNanos] (System.nanoTime); returns [hasUndrawnFrame]. */
    fun awaitFrame(deadlineNanos: Long): Boolean = frameLock.withLock {
        while (!hasUndrawnFrame) {
            val left = deadlineNanos - System.nanoTime()
            if (left <= 0L) return@withLock false
            frameArrived.awaitNanos(left)
        }
        true
    }

    /** [frame] was drawn; its draw began at [drawStartNanos] (System.nanoTime). */
    fun recordComposeDraw(frame: PresentedVideoFrame, drawStartNanos: Long = System.nanoTime()) {
        while (true) {
            val previous = lastDrawnPresentation.get()
            if (frame.presentationId <= previous) return
            if (lastDrawnPresentation.compareAndSet(previous, frame.presentationId)) {
                if (previous >= 0 && frame.presentationId > previous + 1) {
                    skippedComposeFrames.addAndGet(frame.presentationId - previous - 1)
                }
                composeDrawCallbacks.incrementAndGet()
                val now = System.nanoTime()
                composeDrawTimes.addLast(now)
                drawnFrameTimes.add(now)
                // The frame wait: decoded and handed over until the window began drawing it (Moonlight Qt's frame queue delay)
                if (frame.availableNanos > 0L) latency.record(LatencyStages.AVAILABLE_TO_DRAW, drawStartNanos - frame.availableNanos)
                // The window's frame ends with its swap, after this draw: the next turn of the UI thread is after it
                if (EventQueue.isDispatchThread()) EventQueue.invokeLater {
                    val swapped = System.nanoTime()
                    latency.record(LatencyStages.DRAW, swapped - drawStartNanos)
                    drawTrace?.invoke(frame, drawStartNanos, swapped)
                    presents.swapped(frame.presentationId, frame.availableNanos, drawStartNanos, swapped)
                }
                if (previous < 0) {
                    System.err.println("[DELOS render ts=${java.time.Instant.now()} session=$sessionId] first Compose draw callback completed: ${frame.width}x${frame.height} frame=${frame.frameNumber}; this does not confirm compositor or physical display presentation")
                }
                return
            }
        }
    }

    /** The end of the launch tunnel over the video ([LaunchArrivalPass]), driven by the loader through the stream's surface. */
    val arrival = LaunchArrivalPass { System.err.println("[DELOS render ts=${java.time.Instant.now()} session=$sessionId] $it") }

    /** Ambient mode's fill of the bars around a fitted picture ([AmbientPass]), from the frame being drawn. */
    val ambient = AmbientPass { System.err.println("[DELOS render ts=${java.time.Instant.now()} session=$sessionId] $it") }

    /**
     * Fills the bars around [destination] (the picture's place on a [width] × [height] [canvas]) with Ambient mode as [settings] ask,
     * from [frame], on the drawing thread; nothing when it is off or the picture leaves no bars.
     */
    fun drawAmbient(canvas: Canvas, frame: PresentedVideoFrame, settings: com.limelight.binding.video.AmbientSettings, width: Float,
                    height: Float, destination: Rect) {
        ambient.draw(canvas, settings, width, height, destination, frame.presentationId, gpuContext()) { target, area ->
            drawPicture(target, frame, area)
        }
    }

    /**
     * Draws [frame] into [destination] on [canvas], on the drawing thread, through the launch arrival while it runs. Returns whether
     * it drew. A copy asked for with [copyNextPicture] is taken once the frame is drawn.
     */
    fun drawFrame(canvas: Canvas, frame: PresentedVideoFrame, destination: Rect): Boolean =
        drawPosed(canvas, frame, destination).also { if (it) deliverCopies(frame, destination) }

    private fun drawPosed(canvas: Canvas, frame: PresentedVideoFrame, destination: Rect): Boolean {
        if (arrival.active) {
            if (arrival.draw(canvas, frame.width, frame.height, destination, gpuContext()) { target, area -> drawPicture(target, frame, area) }) return true
            // A failed arrival leaves the plain picture (Android keeps the live game when the effect's GPU path fails)
            if (arrival.error == null) return false
        }
        return drawPicture(canvas, frame, destination).also { if (it) arrival.drewPlainly() }
    }

    private val copyRequests = java.util.concurrent.ConcurrentLinkedQueue<(Bitmap?, Rect) -> Unit>()
    private val mutableCopyRequests = MutableStateFlow(0)

    /** Changes when a copy is asked for: the video's layer redraws, as a still picture brings no new frame that would. */
    val copyRequested: StateFlow<Int> = mutableCopyRequests

    /**
     * Copies the picture at its next draw (the screenshot; Android's PixelCopy of the video surface): [onCopied] gets the picture at
     * the stream's own size in 8-bit colour, null when it could not be copied, and where it was drawn; on the drawing thread.
     */
    fun copyNextPicture(onCopied: (Bitmap?, Rect) -> Unit) {
        copyRequests.add(onCopied)
        mutableCopyRequests.value++
    }

    private fun deliverCopies(frame: PresentedVideoFrame, destination: Rect) {
        while (true) {
            val request = copyRequests.poll() ?: return
            request(copyPicture(frame), destination)
        }
    }

    /** The picture drawn plainly into a surface of its own size (the window's GL, else CPU memory) and read back. */
    private fun copyPicture(frame: PresentedVideoFrame): Bitmap? = runCatching {
        val info = ImageInfo.makeN32Premul(frame.width, frame.height)
        val context = gpuContext()
        val surface = if (context != null) Surface.makeRenderTarget(context, false, info) else Surface.makeRaster(info)
        surface.use {
            if (!drawPicture(it.canvas, frame, Rect.makeWH(frame.width.toFloat(), frame.height.toFloat()))) return@runCatching null
            val bitmap = Bitmap()
            if (!bitmap.allocPixels(info) || !it.readPixels(bitmap, 0, 0)) {
                bitmap.close()
                return@runCatching null
            }
            bitmap.setImmutable()
            bitmap
        }
    }.onFailure { System.err.println("[DELOS render ts=${java.time.Instant.now()} session=$sessionId] The picture could not be copied: ${it.message ?: it}") }.getOrNull()

    private fun drawPicture(canvas: Canvas, frame: PresentedVideoFrame, destination: Rect): Boolean = when (val picture = frame.picture) {
        is GpuSlot -> drawGpuSlot(canvas, frame, picture, destination)
        is Yuv420Slot -> drawYuv420(canvas, frame, picture, destination)
        is RgbaSlot -> drawRgba(canvas, frame, picture, destination)
    }

    /** An SDR picture: its top-left [frame]-sized part, uploaded as it is (a new image each time: the slot's memory changes underneath). */
    private fun drawRgba(canvas: Canvas, frame: PresentedVideoFrame, slot: RgbaSlot, destination: Rect): Boolean {
        val pixels = slot.bitmap.peekPixels() ?: return false
        try {
            Image.makeFromPixmap(pixels).use { image ->
                canvas.drawImageRect(image, Rect.makeWH(frame.width.toFloat(), frame.height.toFloat()), destination, LINEAR, null, true)
            }
        } finally {
            pixels.close()
        }
        return true
    }

    /** A GPU slot is a texture of the window's GL: drawn as an image, no upload. */
    private fun drawGpuSlot(canvas: Canvas, frame: PresentedVideoFrame, picture: GpuSlot, destination: Rect): Boolean {
        val context = gpuContext()
        if (context == null) {
            NativeVideoFrames.disable("the window does not draw with GL")
            return false
        }
        if (picture.generation != gpuImagesGeneration || context !== gpuImagesContext) {
            releaseGpuImages()
            gpuImagesGeneration = picture.generation
            gpuImagesContext = context
        }
        val image = gpuImages[picture.slot] ?: run {
            val texture = NativeVideoFrames.importSlot(picture.generation, picture.slot)
            // The import used the context's GL directly: Skia must not trust its cached GL state
            context.resetGLAll()
            if (texture < 0) NativeVideoFrames.disable("the window's GL cannot read the video engine's surfaces")
            if (texture <= 0) return false
            BackendTexture.makeGL(width = frame.width, height = frame.height, isMipmapped = false, textureId = texture,
                textureTarget = GL_TEXTURE_2D, textureFormat = GL_RGBA8).use { backend ->
                Image.adoptTextureFrom(context, backend, SurfaceOrigin.TOP_LEFT, ColorType.RGBA_8888)
            }.also { gpuImages[picture.slot] = it }
        }
        // The decoder thread did not wait for the video engine; the slot is complete before Skia records it
        NativeVideoFrames.waitSlot(picture.generation, picture.slot)
        canvas.drawImageRect(image, Rect.makeWH(frame.width.toFloat(), frame.height.toFloat()), destination, LINEAR, null, true)
        return true
    }

    /** Closes the GPU slots' images (their GL textures), on the drawing thread: the ring or the window's GL changed, or the video goes. */
    fun releaseGpuImages() {
        for (index in gpuImages.indices) {
            gpuImages[index]?.close()
            gpuImages[index] = null
        }
        gpuImagesContext = null
    }

    /**
     * Draws the 4:2:0 [slot]: its planes go to the GPU as they are (three eighths of BGRA's bytes) and a shader turns them into
     * colour there with the picture's own matrix and range.
     */
    private fun drawYuv420(canvas: Canvas, frame: PresentedVideoFrame, slot: Yuv420Slot, destination: Rect): Boolean {
        val pixels = slot.planes.mapNotNull { it.peekPixels() }
        try {
            if (pixels.size != 3) return false
            // New images every frame: Skia caches a raster image's upload by its identity, and the slot's memory changes underneath
            val images = pixels.map { Image.makeFromPixmap(it) }
            try {
                RuntimeShaderBuilder(YuvColour.effect).use { builder ->
                    for ((name, image) in listOf("luma", "cb", "cr").zip(images)) {
                        builder.child(name, image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, LINEAR, null))
                    }
                    val matrix = YuvColour.matrix(frame.colorSpace, frame.fullRange)
                    builder.uniform("red", matrix[0], matrix[1], matrix[2])
                    builder.uniform("green", matrix[3], matrix[4], matrix[5])
                    builder.uniform("blue", matrix[6], matrix[7], matrix[8])
                    builder.uniform("bias", matrix[9], matrix[10], matrix[11])
                    builder.makeShader().use { shader ->
                        Paint().use { paint ->
                            paint.shader = shader
                            canvas.save()
                            canvas.translate(destination.left, destination.top)
                            canvas.scale(destination.width / frame.width, destination.height / frame.height)
                            canvas.drawRect(Rect.makeWH(frame.width.toFloat(), frame.height.toFloat()), paint)
                            canvas.restore()
                        }
                    }
                }
            } finally {
                images.forEach { it.close() }
            }
        } finally {
            pixels.forEach { it.close() }
        }
        return true
    }

    /** Frame available to drawn, over the stream's last window: the statistics panel's render latency on Linux (a draw, not the display's present). */
    val latency = LatencyStages()

    /** Each drawn frame with its draw time and the time its window frame (draw and swap) ended; for the pacing smoke's trace. */
    @Volatile internal var drawTrace: ((PresentedVideoFrame, Long, Long) -> Unit)? = null

    /** The drawn frames' times, for the panel's 1 % low. */
    val drawnFrameTimes = FrameTimes()

    /** The drawn frames' estimated presents, for the panel's frame time trace, 1 % low, judder and Render + sync ([WindowFramePacer]). */
    val presents = com.limelight.binding.video.LinuxPresentTimes()

    @Synchronized
    fun renderCounters(): VideoRenderCounters = VideoRenderCounters(
        deliveredFrames.get(), composeDrawCallbacks.get(), droppedFrames.get(), mutableFrame.value?.frameNumber,
        slots.size + retiredSlots.size, composeSurfaceAttachments, composeDrawsInFlight, cleanupRequested,
        skippedComposeFrames.get(), gpuDeliveredFrames.get(),
    )

    fun logRenderCounters() {
        val counters = renderCounters()
        System.err.println("[DELOS render ts=${java.time.Instant.now()} session=$sessionId] counters deliveredFrames=${counters.delivered} gpuFrames=${counters.gpuDelivered} composeDrawCallbacks=${counters.composeDrawCallbacks} skippedBeforeComposeDraw=${counters.skippedComposeFrames} droppedFrames=${counters.dropped} latestFrame=${counters.latestFrameNumber ?: "none"} retainedNativeBuffers=${counters.retainedNativeBuffers} composeSurfaceAttachments=${counters.composeSurfaceAttachments} composeDrawsInFlight=${counters.composeDrawsInFlight} cleanupPending=${counters.cleanupPending}; draw callbacks are not compositor or physical presentation confirmation")
    }

    companion object {
        /** Decoded frames in flight: the one drawn, the one shown next and the one being decoded, and one to spare. */
        const val FRAME_SLOTS = 4

        private val LINEAR = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)
        private const val GL_TEXTURE_2D = 0x0DE1
        private const val GL_RGBA8 = 0x8058
    }
}

/** 4:2:0 to RGB on the GPU: the luma, Cb and Cr planes sampled as they are, then the picture's YCbCr matrix and range. */
internal object YuvColour {
    val effect: RuntimeEffect by lazy {
        RuntimeEffect.makeForShader(
            """
            uniform shader luma;
            uniform shader cb;
            uniform shader cr;
            uniform float3 red;
            uniform float3 green;
            uniform float3 blue;
            uniform float3 bias;
            half4 main(float2 position) {
                float2 half_position = position * 0.5;
                float3 yuv = float3(luma.eval(position).r, cb.eval(half_position).r, cr.eval(half_position).r);
                float3 rgb = float3(dot(red, yuv), dot(green, yuv), dot(blue, yuv)) + bias;
                return half4(half3(saturate(rgb)), 1.0);
            }
            """.trimIndent(),
        )
    }

    /**
     * The rows of the matrix from YCbCr samples (0..1) to RGB, then the bias: [colorSpace] is Moonlight's COLORSPACE_* (BT.601,
     * BT.709, BT.2020 luma weights), [fullRange] whether luma spans 0..255 rather than 16..235 (chroma 16..240).
     */
    fun matrix(colorSpace: Int, fullRange: Boolean): FloatArray {
        val (kr, kb) = when (colorSpace) {
            0 -> 0.299 to 0.114
            2 -> 0.2627 to 0.0593
            else -> 0.2126 to 0.0722
        }
        val kg = 1 - kr - kb
        val yScale = if (fullRange) 1.0 else 255.0 / 219.0
        val yOffset = if (fullRange) 0.0 else 16.0 / 255.0
        val cScale = if (fullRange) 1.0 else 255.0 / 224.0
        val cOffset = 128.0 / 255.0
        val red = doubleArrayOf(yScale, 0.0, 2 * (1 - kr) * cScale)
        val green = doubleArrayOf(yScale, -2 * kb * (1 - kb) / kg * cScale, -2 * kr * (1 - kr) / kg * cScale)
        val blue = doubleArrayOf(yScale, 2 * (1 - kb) * cScale, 0.0)
        val bias = listOf(red, green, blue).map { -(it[0] * yOffset + (it[1] + it[2]) * cOffset) }
        return (red.toList() + green.toList() + blue.toList() + bias).map { it.toFloat() }.toFloatArray()
    }
}
