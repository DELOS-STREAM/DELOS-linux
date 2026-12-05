// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import org.jetbrains.skia.Canvas
import org.jetbrains.skiko.SkiaLayer
import org.jetbrains.skiko.SkiaLayerProperties
import org.jetbrains.skiko.SkikoRenderDelegate
import java.awt.Window

/**
 * The stream's frame pacing in the DELOS window. Lowest latency follows Moonlight Qt's Pacer: draw a decoded frame
 * as soon as it arrives, let the newest win, and leave the display's refresh to the compositor.
 *
 * Skiko swaps the window with vsync: on Linux the UI thread then blocks in the swap until the compositor has taken the frame,
 * about 9 ms of each 11 ms refresh at 90 Hz (measured on the Steam Deck under KWin), and a frame decoded in that time waits for it.
 * While the stream shows, the window swaps without waiting ([attach] gives its Skiko renderer vsync-off properties; Skiko then also
 * skips its frame limiter), so the UI thread draws a frame the moment it is decoded and the compositor shows the newest frame at
 * its refresh: the latch at the vsync is the compositor's. A frame the window draws without a new video frame (the menu's
 * animation, the statistics) instead waits like Moonlight's pacer does at a vsync: for a decoded frame, or until [SLACK_NANOS]
 * before the end of the refresh after the one the last frame began in (the kernel's vblank times, [DisplayVBlank]; a timer of one
 * refresh where they cannot be read). So an animation draws with the video's frames while they come, and once a refresh without
 * them. [detach] restores the window.
 */
class WindowFramePacer(private val renderer: FfmpegVideoRenderer, private val log: (String) -> Unit) {
    private class Attachment(val layer: SkiaLayer, val delegate: SkikoRenderDelegate, val glRenderer: Any?, val properties: SkiaLayerProperties?)

    private var attachments: List<Attachment> = emptyList()
    private var vblank: DisplayVBlank? = null
    private var periodNanos = 0L
    private var lastFrameStart = 0L
    private var tried = false
    private var clockAnchor = 0L
    private val scheduledRedraw = androidx.compose.runtime.mutableIntStateOf(0)
    private val redrawTimer by lazy {
        javax.swing.Timer(0) { scheduledRedraw.intValue++ }.apply { isRepeats = false }
    }

    internal fun drawableFrame(): PresentedVideoFrame? {
        if (!renderer.usesPacedSlots()) return renderer.frame.value
        scheduledRedraw.intValue // track the redraw requested at a queued frame's deadline
        val now = System.nanoTime()
        val measured = vblank?.takeIf { it.alive }
        val period = measured?.periodNanos ?: periodNanos
        val cutoff = now + SLACK_NANOS - 1
        val present = measured?.nextAfter(cutoff)?.takeIf { it > 0 }
            ?: (clockAnchor + (Math.floorDiv(cutoff - clockAnchor, period) + 1) * period)
        val picture = renderer.beginWindowDraw(now, present, period)
        if (!renderer.usesPhaseLock) return picture
        val waitUntil = renderer.phaseWaitDeadlineNs()
        if (waitUntil <= now) return picture
        // A predicted incoming frame can still make this refresh. Wait outside the renderer monitor so decoding can publish it.
        renderer.awaitFrame(waitUntil)
        return renderer.beginWindowDraw(System.nanoTime(), present, period)
    }

    internal fun pictureDrawn() {
        if (!renderer.usesPacedSlots()) return
        renderer.endWindowDraw()
        val next = renderer.nextWindowDraw()
        if (next == null) {
            redrawTimer.stop()
        } else {
            val remaining = next - System.nanoTime()
            redrawTimer.initialDelay = ((remaining + 999_999L) / 1_000_000L).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
            redrawTimer.restart()
        }
    }

    /** On the UI thread, while the window draws the stream; once (later calls do nothing). */
    fun attach() {
        if (tried) return
        tried = true
        val refresh = WindowPacingMode.displayRefreshHz()
        periodNanos = 1_000_000_000L / refresh
        clockAnchor = System.nanoTime()
        // DELOS_VIDEO_PACING=skiko keeps Skiko's own vsync swap and frame limiter, for comparison
        if ((System.getenv("DELOS_VIDEO_PACING") ?: System.getProperty("delos.video.pacing")) == "skiko") {
            log("Frame pacing: Skiko's vsync swap and frame limiter (DELOS_VIDEO_PACING=skiko)")
            return
        }
        val layers = Window.getWindows().filter { it.isShowing }.flatMap { SkikoGlContext.layers(it).toList() }
        attachments = layers.mapNotNull { layer ->
            val delegate = layer.renderDelegate ?: return@mapNotNull null
            val glRenderer = SkikoGlContext.openGlRenderers(layer).firstOrNull { it.javaClass.name == LINUX_GL_RENDERER }
            val properties = glRenderer?.let { swapWithoutVsync(it) }
            layer.renderDelegate = PacedDelegate(delegate)
            Attachment(layer, delegate, glRenderer, properties)
        }
        if (attachments.isEmpty()) return
        vblank = DisplayVBlank.start(refresh)
        val swapping = attachments.any { it.properties != null }
        // The statistics' present times (LinuxPresentTimes): a window that swaps without vsync is shown by the compositor at the next
        // refresh after its swap, by the kernel's vblanks or else this refresh's timer; a vsync swap leaves no estimate
        if (swapping) {
            renderer.presents.refreshHz = refresh.toFloat()
            renderer.presents.estimate = java.util.function.LongUnaryOperator { swapped -> presentAfter(swapped) }
        }
        log("Frame pacing: ${if (swapping) "the window swaps without waiting for vsync while the stream shows (the compositor shows the newest frame at its refresh)" else "the window keeps Skiko's swap (no Linux OpenGL renderer found)"}; " +
            "a frame without new video waits for one, at most until ${SLACK_NANOS / 1_000_000} ms before the end of the next refresh (${if (vblank != null) "the display's DRM vblank" else "a $refresh Hz timer"})")
    }

    /** On the UI thread, when the stream's video leaves the window. */
    fun detach() {
        if (renderer.usesPacedSlots()) redrawTimer.stop()
        for (attachment in attachments) {
            if (attachment.layer.renderDelegate is PacedDelegate) attachment.layer.renderDelegate = attachment.delegate
            if (attachment.glRenderer != null && attachment.properties != null) runCatching { propertiesField(attachment.glRenderer)?.set(attachment.glRenderer, attachment.properties) }
        }
        attachments = emptyList()
        renderer.presents.estimate = null
        vblank?.stop()
        vblank = null
    }

    /** Before the window records a frame: a frame with no new video waits for one, at most until the refresh's deadline. */
    private fun beforeFrame(): Long {
        val now = System.nanoTime()
        if (!renderer.usesPhaseLock && !renderer.hasUndrawnFrame && lastFrameStart > 0L) {
            val clock = vblank
            val deadline = deadline(lastFrameStart, periodNanos, SLACK_NANOS) { if (clock != null && clock.alive) clock.nextAfter(it) else 0L }
            if (deadline > now) renderer.awaitFrame(deadline)
        }
        return System.nanoTime().also { lastFrameStart = it }
    }

    /** The refresh the compositor shows a frame swapped at [swapped] in: the next vblank, else the next tick of the refresh timer. */
    private fun presentAfter(swapped: Long): Long {
        val clock = vblank?.takeIf { it.alive }
        val period = clock?.periodNanos ?: periodNanos
        return clock?.nextAfter(swapped)?.takeIf { it > 0L }
            ?: (clockAnchor + (Math.floorDiv(swapped - clockAnchor, period) + 1) * period)
    }

    private inner class PacedDelegate(private val delegate: SkikoRenderDelegate) : SkikoRenderDelegate {
        override fun onRender(canvas: Canvas, width: Int, height: Int, nanoTime: Long) {
            // The frame's time is when it really starts: an animation must not draw a moment it already left behind
            delegate.onRender(canvas, width, height, beforeFrame())
        }
    }

    companion object {
        /** Moonlight Qt's TIMER_SLACK_MS: how long before the vblank a pacer's wait for a frame ends. */
        const val SLACK_NANOS = 3_000_000L

        private const val LINUX_GL_RENDERER = "org.jetbrains.skiko.renderer.LinuxOpenGLRenderer"

        /**
         * When a frame without new video may start at the latest, after a frame started at [lastStart]: [slack] before the end of the
         * refresh after the one [lastStart] is in ([nextVBlankAfter], 0 when unknown), so a refresh with a frame gets no second one;
         * else one [period] after [lastStart].
         */
        fun deadline(lastStart: Long, period: Long, slack: Long, nextVBlankAfter: (Long) -> Long): Long {
            val vblank = nextVBlankAfter(lastStart)
            return if (vblank > 0L) vblank + period - slack else lastStart + period
        }

        private fun propertiesField(glRenderer: Any) =
            SkikoGlContext.fieldsOf(glRenderer).firstOrNull { it.type == SkiaLayerProperties::class.java }

        /** Gives Skiko's Linux GL renderer properties without vsync; returns its own to restore, null when that is not possible. */
        private fun swapWithoutVsync(glRenderer: Any): SkiaLayerProperties? = runCatching {
            val field = propertiesField(glRenderer) ?: return null
            val own = field.get(glRenderer) as SkiaLayerProperties
            field.set(glRenderer, SkiaLayerProperties(
                isVsyncEnabled = false,
                isVsyncFramelimitFallbackEnabled = own.isVsyncFramelimitFallbackEnabled,
                frameBuffering = own.frameBuffering,
                renderApi = own.renderApi,
                adapterPriority = own.adapterPriority,
                gpuResourceCacheLimit = own.gpuResourceCacheLimit,
            ))
            own
        }.getOrNull()
    }
}
