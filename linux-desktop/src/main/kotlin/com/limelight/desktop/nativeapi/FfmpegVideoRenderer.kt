// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.binding.video.FrameTimes
import com.limelight.binding.video.LatencyStages
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import java.awt.EventQueue
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/** Deep copy used only by the opt-in ownership diagnostic. */
internal fun immutableDiagnosticImage(source: Bitmap): ImageBitmap {
    val info = source.imageInfo
    val copy = Bitmap()
    val pixels = checkNotNull(source.readPixels(info, source.rowBytes, 0, 0)) { "Could not copy diagnostic frame pixels" }
    check(copy.installPixels(info, pixels, source.rowBytes)) { "Could not allocate an independent immutable diagnostic frame" }
    copy.setImmutable()
    return copy.asComposeImageBitmap()
}

data class PresentedVideoFrame(
    val image: ImageBitmap,
    val width: Int,
    val height: Int,
    val frameNumber: Int,
    val presentationTimeUs: Long,
    val hdr: Boolean,
    val colorSpace: Int,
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
    val immutableDiagnosticFrames: Long,
    val skippedComposeFrames: Long,
)

/** Triple-buffered Skia raster target for FFmpeg's BGRA output. Native audio is decoded and played separately. */
class FfmpegVideoRenderer(
    val sessionId: String = java.util.UUID.randomUUID().toString(),
    private val immutableDiagnosticMode: Boolean = java.lang.Boolean.getBoolean("delos.video.immutableFrames"),
    private val selectedPresentation: String = "compose",
    private val selectedRendererImplementation: String = "",
) : NativeStreamRenderer {
    private data class Slot(val bitmap: Bitmap, val image: ImageBitmap)

    private val mutableFrame = MutableStateFlow<PresentedVideoFrame?>(null)
    val frame: StateFlow<PresentedVideoFrame?> = mutableFrame
    private val mutableDecoderStatus = MutableStateFlow("decoder status pending")
    val decoderStatus: StateFlow<String> = mutableDecoderStatus
    private var slots: List<Slot> = emptyList()
    private val retiredSlots = mutableListOf<Slot>()
    private var rowBytes = 0
    private var streamWidth = 0
    private var streamHeight = 0
    private var streamFps = 60
    private var sdlTimer: Timer? = null
    private var composeSurfaceAttachments = 0
    private var composeDrawsInFlight = 0
    private var cleanupRequested = false
    private var resourceReleaseQueued = false
    @Volatile private var running = false
    private val presentationSequence = java.util.concurrent.atomic.AtomicLong()
    private val deliveredFrames = java.util.concurrent.atomic.AtomicLong()
    private val composeDrawCallbacks = java.util.concurrent.atomic.AtomicLong()
    private val droppedFrames = java.util.concurrent.atomic.AtomicLong()
    private val lastDrawnPresentation = java.util.concurrent.atomic.AtomicLong(-1)
    private val immutableDiagnosticFrames = java.util.concurrent.atomic.AtomicLong()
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

    /** Allocates Skia-owned pixel memory; JNI/FFmpeg writes into these addresses without a frame copy. */
    @Synchronized
    override fun setupVideo(format: Int, width: Int, height: Int, frameRate: Int): LongArray {
        check(!cleanupRequested) { "Video renderer has already been cleaned up" }
        require(format == NativeMoonlightConnection.VIDEO_FORMAT_H264 ||
            format and 0x0f00 != 0) { "Linux FFmpeg renderer supports H.264 and HEVC" }
        require(width > 0 && height > 0 && frameRate > 0)
        streamWidth = width
        streamHeight = height
        streamFps = frameRate
        videoFormat = format
        if (slots.isNotEmpty() && slots.first().bitmap.width == width && slots.first().bitmap.height == height) {
            return addresses()
        }
        val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        val nextRowBytes = Math.multiplyExact(width, 4)
        val nextSlots = mutableListOf<Slot>()
        try {
            repeat(3) {
                val bitmap = Bitmap()
                try {
                    check(bitmap.setImageInfo(info, nextRowBytes) && bitmap.allocPixels()) {
                        "Could not allocate a Skia video frame buffer"
                    }
                    nextSlots += Slot(bitmap, bitmap.asComposeImageBitmap())
                } catch (failure: Throwable) {
                    bitmap.close()
                    throw failure
                }
            }
        } catch (failure: Throwable) {
            nextSlots.forEach { it.bitmap.close() }
            throw failure
        }

        // Keep the old decoder targets alive until all replacement surfaces have
        // distinct storage. Freeing first lets Skia immediately recycle the same
        // addresses, which can alias Moonlight's in-flight frame buffers during a
        // resolution change.
        retiredSlots += slots
        slots = nextSlots
        rowBytes = nextRowBytes
        mutableFrame.value = null
        return addresses()
    }

    @Synchronized
    private fun addresses(): LongArray = longArrayOf(pixelAddress(slots[0].bitmap), pixelAddress(slots[1].bitmap), pixelAddress(slots[2].bitmap), rowBytes.toLong())

    private fun pixelAddress(bitmap: Bitmap): Long {
        val pixmap = checkNotNull(bitmap.peekPixels()) { "Skia video bitmap has no pixels" }
        return try { pixmap.addr } finally { pixmap.close() }
    }

    @Synchronized
    override fun startVideo() {
        running = true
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
        cleanupRequested = true
        scheduleResourceReleaseIfDetached()
        EventQueue.invokeLater {
            sdlTimer?.stop()
            sdlTimer = null
            runCatching { NativeSdlVideoPresentation.nativeStop() }
            runCatching { NativeEglVideoPresentation.nativeStop() }
        }
    }

    /** The Compose surface holds a lease while any ImageBitmap can be in a Skia display list. */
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
        // rasterizing the corresponding ImageBitmap on AWT-EventQueue-0.
        EventQueue.invokeLater {
            EventQueue.invokeLater {
                val release = synchronized(this) {
                    resourceReleaseQueued = false
                    if (!cleanupRequested || composeSurfaceAttachments != 0 || composeDrawsInFlight != 0) {
                        emptyList()
                    } else {
                        (retiredSlots + slots).also {
                            retiredSlots.clear()
                            slots = emptyList()
                            rowBytes = 0
                            cleanupRequested = false
                        }
                    }
                }
                release.forEach { slot -> runCatching { slot.bitmap.close() } }
                synchronized(this) { scheduleResourceReleaseIfDetached() }
            }
        }
    }

    @Synchronized
    override fun onVideoFramePresented(
        slot: Int, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long, hdr: Boolean, colorSpace: Int,
    ): Boolean {
        if (!running || slot !in slots.indices) {
            droppedFrames.incrementAndGet()
            return false
        }
        val target = slots[slot]
        target.bitmap.notifyPixelsChanged()
        val presentationId = presentationSequence.incrementAndGet()
        // Diagnostic mode forces each delivered frame into a new, immutable
        // Skia allocation. This separates mutable native-buffer reuse and GPU
        // texture caching from ordinary Compose presentation behavior.
        val image = if (immutableDiagnosticMode) {
            immutableDiagnosticImage(target.bitmap).also {
                immutableDiagnosticFrames.incrementAndGet()
            }
        } else target.image
        mutableFrame.value = PresentedVideoFrame(image, width, height, frameNumber, presentationTimeUs, hdr, colorSpace, presentationId, System.nanoTime())
        deliveredFrames.incrementAndGet()
        return true
    }

    fun recordComposeDraw(frame: PresentedVideoFrame) {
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
                if (frame.availableNanos > 0L) latency.record(LatencyStages.AVAILABLE_TO_DRAW, now - frame.availableNanos)
                if (previous < 0) {
                    System.err.println("[DELOS render ts=${java.time.Instant.now()} session=$sessionId] first Compose draw callback completed: ${frame.width}x${frame.height} frame=${frame.frameNumber}; this does not confirm compositor or physical display presentation")
                }
                return
            }
        }
    }

    /** Frame available to drawn, over the stream's last window: the statistics panel's render latency on Linux (a draw, not the display's present). */
    val latency = LatencyStages()

    /** The drawn frames' times, for the panel's 1 % low. */
    val drawnFrameTimes = FrameTimes()

    @Synchronized
    fun renderCounters(): VideoRenderCounters = VideoRenderCounters(
        deliveredFrames.get(), composeDrawCallbacks.get(), droppedFrames.get(), mutableFrame.value?.frameNumber,
        slots.size + retiredSlots.size, composeSurfaceAttachments, composeDrawsInFlight, cleanupRequested,
        immutableDiagnosticFrames.get(), skippedComposeFrames.get(),
    )

    fun logRenderCounters() {
        val counters = renderCounters()
        System.err.println("[DELOS render ts=${java.time.Instant.now()} session=$sessionId] counters deliveredFrames=${counters.delivered} composeDrawCallbacks=${counters.composeDrawCallbacks} skippedBeforeComposeDraw=${counters.skippedComposeFrames} droppedFrames=${counters.dropped} latestFrame=${counters.latestFrameNumber ?: "none"} immutableDiagnosticFrames=${counters.immutableDiagnosticFrames} retainedNativeBuffers=${counters.retainedNativeBuffers} composeSurfaceAttachments=${counters.composeSurfaceAttachments} composeDrawsInFlight=${counters.composeDrawsInFlight} cleanupPending=${counters.cleanupPending}; draw callbacks are not compositor or physical presentation confirmation")
    }

}
