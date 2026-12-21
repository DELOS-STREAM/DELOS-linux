// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import com.limelight.binding.video.LatencyStages
import com.limelight.desktop.input.SdlKeys
import com.limelight.desktop.input.VideoPointerMapper
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.HdrInterfaceRenderer
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import com.limelight.diag.DiagLog
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.StreamRect
import java.awt.EventQueue
import kotlin.math.roundToInt

/**
 * The HDR stream window of one stream (NativeHdrPresentation, DELOS-STREAM/DELOS-linux#7). An X11 window (the DELOS window is one)
 * cannot be HDR on a Wayland desktop, so an HDR stream is shown in a native window of the presenter's own, full screen on the display
 * the DELOS window is on. It opens before the launch asks the PC for HDR ([open]) and shows at once ([show]), with the stream's whole
 * interface drawn into it on the GPU ([HdrOverlayScene] records it, [interfaceRenderer] replays it on the presenter's thread): the
 * launch tunnel, the loader, the arrival over the first picture and everything after. It stays clear while the window manager opens
 * it, then is all the player sees ([onScreen]):
 * the DELOS window under it never shows the game. Its keys reach the stream as the DELOS window's ([StreamWindowHost.key], LinuxInput);
 * its mouse and fingers go to the interface's scene, where they reach the video's pointer as in the DELOS window, except the captured
 * mouse's relative motion, which goes to the stream directly; the controllers need no window.
 */
internal class HdrStreamWindow(
    private val stream: NativeStream,
    private val streamWidth: Int,
    private val streamHeight: Int,
    private val scaleMode: PreferenceConfiguration.ScaleMode,
    private val host: StreamWindowHost?,
) {
    @Volatile private var open = false
    private var pump: Thread? = null
    /** The interface's scene once it runs (UI thread): where the window's pointer goes. */
    var scene: HdrOverlayScene? = null
    // What the window was last told (UI thread); null: nothing yet
    private var relative: Boolean? = null
    private var cursor: Boolean? = null
    private val samples = LongArray(NativeHdrPresentation.SAMPLE_FIELDS * 256)
    private val counters = HdrWindowCounters()
    /** The window's keys that typed text while Steam's on-screen keyboard is open: only the text goes ([StreamInput.onText]). */
    private val typedKeys = com.limelight.desktop.input.TypedKeys { com.limelight.desktop.input.GamescopeFocus.steamKeyboard }
    private val effect = FloatArray(NativeHdrPresentation.EFFECT_FLOATS).also {
        it[NativeHdrPresentation.EFFECT_ZOOM] = 1f
        it[NativeHdrPresentation.EFFECT_ARRIVAL_SCALE_X] = 1f
        it[NativeHdrPresentation.EFFECT_ARRIVAL_SCALE_Y] = 1f
    }
    private var effectSerial = 0L

    /** The interface's GPU drawing: the UI thread publishes recorded pictures, the presenter's thread replays them. */
    val interfaceRenderer = HdrInterfaceRenderer()

    /** The launch's arrival over the HDR picture (the loader's end of the tunnel, NativeStream's surface controller). UI thread. */
    val arrival = HdrArrival(push = ::arrivalPose, drawn = { stat(NativeHdrPresentation.STAT_EFFECT_DRAWN) }) {
        System.err.println("[DELOS HDR] $it")
    }

    /** Whether the window has the keyboard focus: the controllers' keys go to the stream's interface then, as in the DELOS window. UI thread. */
    var focused = false
        private set

    /** The window was asked to show ([show]): from here it draws the stream and its interface. UI thread. */
    var shown = false
        private set

    /** The window shows its content on the screen: the DELOS window under it may stop drawing the stream's interface. UI thread. */
    var onScreen by mutableStateOf(false)
        private set

    /**
     * Opens the window hidden on the DELOS window's display and starts its presenter for a stream at [fps], with the interface's
     * renderer. Stream thread; false when it cannot open (the stream is SDR then).
     */
    fun open(fps: Int): Boolean {
        val bounds = host?.window?.graphicsConfiguration?.bounds
        val display = bounds?.let { intArrayOf(it.x, it.y, it.width, it.height) }
        NativeHdrPresentation.setInterfaceRenderer(interfaceRenderer)
        if (NativeHdrPresentation.open(streamWidth, streamHeight, fps, scaleMode.ordinal, display, stream.prefConfig.alignDisplayTopCenter) == null) {
            NativeHdrPresentation.setInterfaceRenderer(null)
            return false
        }
        open = true
        pump = Thread(::pumpInput, "DELOS HDR input").apply { isDaemon = true; start() }
        return true
    }

    /**
     * Shows the window (the interface's first picture is in it): it stays clear while the window manager opens it, then shows its
     * content at once ([onScreen]). UI thread, once.
     */
    fun show() {
        if (!open || shown) return
        shown = true
        NativeHdrPresentation.setVisible(true)
        // The captured mouse needs a shown window: the pointer's mode is told again
        relative = null
        cursor = null
        System.err.println("[DELOS HDR] the stream window shows")
    }

    /** Notes when the shown window has drawn its content for a few frames ([onScreen]). UI thread. */
    fun checkOnScreen() {
        if (shown && !onScreen && stat(NativeHdrPresentation.STAT_REVEALED) >= ON_SCREEN_FRAMES) onScreen = true
    }

    /** The window's size in pixels; null before it is known. */
    fun drawableSize(): IntSize? {
        if (!open) return null
        val stats = NativeHdrPresentation.stats()
        val width = stats[NativeHdrPresentation.STAT_DRAWABLE_WIDTH].toInt()
        val height = stats[NativeHdrPresentation.STAT_DRAWABLE_HEIGHT].toInt()
        return if (width > 0 && height > 0) IntSize(width, height) else null
    }

    /** The display's refresh rate in hertz; [fallback] when it is unknown. */
    fun refreshHz(fallback: Float): Float = stat(NativeHdrPresentation.STAT_REFRESH_MILLIHZ).takeIf { it > 0 }?.let { it / 1000f } ?: fallback

    /** Frames the presenter took, shown or not: the stream's video has started once there is one. */
    val received: Long get() = stat(NativeHdrPresentation.STAT_RECEIVED)

    /** Frames presented (the stream's video drawn on the screen). */
    val presented: Long get() = stat(NativeHdrPresentation.STAT_PRESENTED)

    /**
     * The mean milliseconds the window itself took to render a presented frame, without the DELOS output's turns (GpuFit adds DELOS
     * Pearl's and DELOS Tide's measured cost to it, so counting them here too would count them twice): the base cost of every shown
     * frame of an HDR stream; null before [BASE_FRAMES] frames.
     */
    val meanRenderMs: Float?
        get() {
            val presented = presented
            if (presented < BASE_FRAMES) return null
            return (stat(NativeHdrPresentation.STAT_RENDER_NANOS) - stat(NativeHdrPresentation.STAT_STAGE_NANOS)).coerceAtLeast(0L) / presented / 1e6f
        }

    /** The window has shown its content (it presented a picture after its reveal). Any thread. */
    val revealed: Boolean get() = stat(NativeHdrPresentation.STAT_REVEALED) > 0

    /** The size of the stream's last frame; the stream's own size before the first. */
    fun pictureSize(): IntSize {
        val stats = if (open) NativeHdrPresentation.stats() else null
        val width = stats?.get(NativeHdrPresentation.STAT_FRAME_WIDTH)?.toInt() ?: 0
        val height = stats?.get(NativeHdrPresentation.STAT_FRAME_HEIGHT)?.toInt() ?: 0
        return if (width > 0 && height > 0) IntSize(width, height) else IntSize(streamWidth, streamHeight)
    }

    /** The mouse captured (relative, no cursor) when [captured], else absolute with the cursor shown when [cursorVisible]. UI thread. */
    fun pointer(captured: Boolean, cursorVisible: Boolean) {
        if (!open || (captured == relative && cursorVisible == cursor)) return
        relative = captured
        cursor = cursorVisible
        NativeHdrPresentation.setPointer(captured, cursorVisible)
    }

    /** Where the picture is in the window, in its pixels, for the scale [mode]; null before the window is on screen. */
    fun pictureRect(mode: PreferenceConfiguration.ScaleMode): StreamRect? {
        val drawable = drawableSize() ?: return null
        val picture = pictureSize()
        val area = VideoPointerMapper.area(drawable.width.toFloat(), drawable.height.toFloat(), picture.width, picture.height, mode, stream.prefConfig.alignDisplayTopCenter)
            ?: return null
        return StreamRect(area.left.roundToInt(), area.top.roundToInt(), (area.left + area.width).roundToInt(), (area.top + area.height).roundToInt())
    }

    /** What the interface does to the video: its [zoom] and the blur's [blurSigma] (window pixels). UI thread. */
    fun videoEffect(zoom: Float, blurSigma: Float) {
        if (effect[NativeHdrPresentation.EFFECT_ZOOM] == zoom && effect[NativeHdrPresentation.EFFECT_BLUR_SIGMA] == blurSigma) return
        effect[NativeHdrPresentation.EFFECT_ZOOM] = zoom
        effect[NativeHdrPresentation.EFFECT_BLUR_SIGMA] = blurSigma
        sendEffect()
    }

    /**
     * The Compact capsule's backdrop (shell-desktop's LocalBackdropBlur): the video under the rounded rectangle at [left], [top]
     * ([width] × [height], corner radii [radiusX], [radiusY], window pixels) blurred by a Gaussian of [sigma] at [alpha]; [alpha] 0
     * for none. UI thread.
     */
    fun videoPill(left: Float, top: Float, width: Float, height: Float, radiusX: Float, radiusY: Float, sigma: Float, alpha: Float) {
        val on = alpha > 0f
        val changed = pill(0, if (on) left else 0f) or pill(1, if (on) top else 0f) or pill(2, if (on) width else 0f) or
            pill(3, if (on) height else 0f) or pill(4, if (on) radiusX else 0f) or pill(5, if (on) radiusY else 0f) or
            pill(6, if (on) sigma else 0f) or pill(7, if (on) alpha else 0f)
        if (changed) sendEffect()
    }

    /** Sets the capsule's [index]th value to [value]; whether it changed. */
    private fun pill(index: Int, value: Float): Boolean {
        val at = NativeHdrPresentation.EFFECT_PILL_X + index
        if (effect[at] == value) return false
        effect[at] = value
        return true
    }

    /** The arrival's pose over the picture (LaunchArrival's, the blur as a Gaussian's sigma), null for none; returns the change's serial. */
    private fun arrivalPose(pose: HdrArrival.Pose?): Long {
        effect[NativeHdrPresentation.EFFECT_ARRIVAL] = if (pose != null) 1f else 0f
        effect[NativeHdrPresentation.EFFECT_ARRIVAL_SCALE_X] = pose?.scaleX ?: 1f
        effect[NativeHdrPresentation.EFFECT_ARRIVAL_SCALE_Y] = pose?.scaleY ?: 1f
        effect[NativeHdrPresentation.EFFECT_ARRIVAL_SKEW] = pose?.skew ?: 0f
        effect[NativeHdrPresentation.EFFECT_ARRIVAL_WARP] = pose?.warp ?: 0f
        effect[NativeHdrPresentation.EFFECT_ARRIVAL_BLUR_SIGMA] = pose?.blurSigma ?: 0f
        effect[NativeHdrPresentation.EFFECT_ARRIVAL_CHROMATIC] = pose?.chromatic ?: 0f
        return sendEffect()
    }

    private fun sendEffect(): Long {
        effectSerial++
        if (open) NativeHdrPresentation.setEffect(effect, effectSerial)
        return effectSerial
    }

    /** The presenter's numbers for the statistics ([NativeStream.updateStats]). */
    class Numbers(val width: Int, val height: Int, val received: Long, val presented: Long)

    /**
     * Hands the frames presented since the last call to [renderer]'s timings as the DELOS window's drawing records its own (the
     * wait from a frame's arrival to its drawing, the drawing, the presented frame's time, and its present at the refresh after its
     * submit, the statistics' trace: LinuxPresentTimes), and returns the counters; null before the first frame. UI thread.
     */
    fun feedStats(renderer: FfmpegVideoRenderer): Numbers? {
        if (!open) return null
        val estimate = pacer
        while (true) {
            val count = NativeHdrPresentation.drainSamples(samples)
            for (i in 0 until count) {
                val at = i * NativeHdrPresentation.SAMPLE_FIELDS
                val submitted = samples[at + NativeHdrPresentation.SAMPLE_PRESENTED_AT]
                val wait = samples[at + NativeHdrPresentation.SAMPLE_WAIT_NANOS]
                val render = samples[at + NativeHdrPresentation.SAMPLE_RENDER_NANOS]
                renderer.latency.record(LatencyStages.AVAILABLE_TO_DRAW, wait)
                renderer.latency.record(LatencyStages.DRAW, render)
                renderer.drawnFrameTimes.add(submitted)
                if (estimate != null) {
                    // The client time ends at the submit's return (the swapchain present), the trace at the refresh after it
                    val started = submitted - render
                    val id = samples[at + NativeHdrPresentation.SAMPLE_FRAME_ID]
                    renderer.presents.presented(id, started - wait, started, estimate.presentAfter(submitted), estimate.completeNanos(id), submitted)
                }
            }
            if (count * NativeHdrPresentation.SAMPLE_FIELDS < samples.size) break
        }
        val stats = NativeHdrPresentation.stats()
        val width = stats[NativeHdrPresentation.STAT_FRAME_WIDTH].toInt()
        val height = stats[NativeHdrPresentation.STAT_FRAME_HEIGHT].toInt()
        if (width <= 0 || height <= 0) return null
        return Numbers(width, height, stats[NativeHdrPresentation.STAT_RECEIVED], stats[NativeHdrPresentation.STAT_PRESENTED])
    }

    /** The window's counters for the diagnostic log, every [HdrWindowCounters.INTERVAL_NANOS]; null between. */
    fun counterLine(): String? =
        if (open) counters.next(System.nanoTime(), NativeHdrPresentation.stats(), shown, scene?.skippedTicks ?: 0L) else null

    /**
     * The interface's scene recorded a picture in [nanos] on the UI thread ([HdrWindowCounters.rendered]) after the snapshot states
     * [changed] changed (none: an animation's frame or a layout). UI thread.
     */
    fun interfaceRendered(changed: List<Any>, nanos: Long) = counters.rendered(changed, nanos)

    /** The window has left the screen ([hide]); [close] waits for it, so a shown window never closes with its picture on it. */
    private val hidden = java.util.concurrent.CountDownLatch(1)

    /**
     * The stream ended: the window keeps the picture it shows and draws nothing new, while the DELOS window under it changes to what
     * follows the stream ([hide] then takes it away). Any thread.
     */
    fun hold() {
        if (open) NativeHdrPresentation.hold()
    }

    /**
     * Takes the window off the screen: a held window first turns its picture clear, so the window manager's closing animation shows
     * nothing and the DELOS window's picture under it simply remains (the reverse of the opening). [close] frees it later.
     */
    fun hide() {
        if (open) NativeHdrPresentation.setVisible(false) { hidden.countDown() } else hidden.countDown()
    }

    /** The stream's pacing for this window's frames (the Frame pacing setting, as the DELOS window paces an SDR stream); before frames come. */
    private var pacer: com.limelight.desktop.nativeapi.HdrFramePacer? = null

    fun pace(next: com.limelight.desktop.nativeapi.HdrFramePacer) {
        pacer = next
        NativeHdrPresentation.setFramePacer(next)
        stream.renderer.hdrPacer = next
        // The statistics' present trace runs at the display's refresh (the DELOS window's pacer sets it for an SDR stream)
        stream.renderer.presents.refreshHz = next.refreshHz.toFloat()
        // The stream's DELOS output (DELOS Pearl, Sharpen only, DELOS Tide) runs on this window's pictures, with their HDR
        // (DELOS-linux#29, #30); its generated steps are drawn through this pacing
        val output = stream.renderer.delosOutput
        next.stage = output
        NativeHdrPresentation.setStage(output?.let { com.limelight.desktop.nativeapi.HdrDelosOutput(it, next) })
    }

    /**
     * Closes the interface's scene (on the UI thread), then the window and its Vulkan device: the presenter's thread frees the
     * interface's GPU drawing as its device goes. Off the UI thread: it waits for the presenter's thread.
     */
    fun close() {
        if (!open) return
        if (shown) hidden.await(HIDE_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        open = false
        val closeScene = Runnable { scene?.close() }
        if (EventQueue.isDispatchThread()) closeScene.run() else EventQueue.invokeAndWait(closeScene)
        NativeHdrPresentation.close()
        NativeHdrPresentation.setInterfaceRenderer(null)
        stream.renderer.hdrPacer = null
        NativeHdrPresentation.setFramePacer(null)
        NativeHdrPresentation.setStage(null)
        pacer?.stage = null
        pacer?.close()
        pacer = null
        pump?.join(PUMP_STOP_MS)
    }

    private fun stat(index: Int): Long = if (open) NativeHdrPresentation.stats()[index] else 0L

    /** Hands the window's input to the UI thread as it comes (a key's way is as short as the DELOS window's own). */
    private fun pumpInput() {
        val events = IntArray(NativeHdrPresentation.INPUT_FIELDS * BATCH)
        while (open) {
            val count = NativeHdrPresentation.waitInput(events, WAIT_MS)
            if (count < 0) {
                Thread.sleep(WAIT_MS.toLong())
                continue
            }
            if (count == 0) continue
            val batch = events.copyOf(count * NativeHdrPresentation.INPUT_FIELDS)
            EventQueue.invokeLater { handle(batch, count) }
        }
    }

    private fun handle(events: IntArray, count: Int) {
        if (!open) return
        val input = stream.input
        val size = drawableSize()
        for (event in 0 until count) {
            val at = event * NativeHdrPresentation.INPUT_FIELDS
            // A position in the window's points as the scene's pixels
            fun x(points: Int, width: Int) = if (size != null && width > 0) points * size.width / width.toFloat() else points.toFloat()
            fun y(points: Int, height: Int) = if (size != null && height > 0) points * size.height / height.toFloat() else points.toFloat()
            when (events[at]) {
                NativeHdrPresentation.INPUT_KEY -> {
                    val down = events[at + 3] == 1
                    if (!typedKeys.pass(events[at + 1], SdlKeys.printable(events[at + 2]), down, SdlKeys.shortcut(events[at + 5]))) continue
                    SdlKeys.toAwt(events[at + 1], events[at + 2])?.let { key -> host?.key(key, down, SdlKeys.modifiersEx(events[at + 5])) }
                }
                NativeHdrPresentation.INPUT_TEXT -> host?.text(SdlKeys.text(events, at))
                NativeHdrPresentation.INPUT_MOTION ->
                    if (relative == true) input.pointerMoved(events[at + 3], events[at + 4])
                    else scene?.mouseMoved(x(events[at + 1], events[at + 5]), y(events[at + 2], events[at + 6]))
                // SDL's buttons are Moonlight's: 1 left, 2 middle, 3 right, 4 X1, 5 X2
                NativeHdrPresentation.INPUT_BUTTON -> {
                    val button = events[at + 1]
                    val down = events[at + 2] == 1
                    if (button !in StreamInput.BUTTON_LEFT..StreamInput.BUTTON_X2) continue
                    if (relative == true) input.button(button, down)
                    else scene?.mouseButton(button, down, x(events[at + 3], events[at + 5]), y(events[at + 4], events[at + 6]))
                }
                NativeHdrPresentation.INPUT_WHEEL ->
                    if (relative == true) input.scroll(events[at + 1], events[at + 2]) else scene?.mouseWheel(events[at + 1], events[at + 2])
                NativeHdrPresentation.INPUT_TOUCH -> if (size != null) scene?.touch(events[at + 1], events[at + 2].toLong(),
                    events[at + 3] / 1e6f * size.width, events[at + 4] / 1e6f * size.height)
                NativeHdrPresentation.INPUT_FOCUS -> {
                    focused = events[at + 1] == 1
                    // Next to the DELOS window's own focus lines: which window the pads' and keys' way follows
                    DiagLog.i("Window", if (focused) "HDR stream window: focus gained" else "HDR stream window: focus lost") // l10n-ignore
                    stream.hdrFocusChanged(focused)
                }
                // The window manager's close (Alt+F4, the title bar): the stream menu, which has Disconnect and Quit game
                NativeHdrPresentation.INPUT_CLOSE -> stream.menu?.show()
            }
        }
    }

    private companion object {
        /** The presented frames [meanRenderMs] needs: about ten seconds at 30 fps. */
        const val BASE_FRAMES = 300L

        const val BATCH = 64
        const val WAIT_MS = 100
        const val PUMP_STOP_MS = 500L

        /** The longest [close] waits for the window to leave the screen ([hide]). */
        const val HIDE_WAIT_MS = 2_000L

        /** Frames of content the window has presented before it counts as on screen (the compositor shows the first one a little later). */
        const val ON_SCREEN_FRAMES = 3L
    }
}

/**
 * The HDR stream window's counters as the diagnostic log gets them (the presenter writes its own to stderr): every [INTERVAL_NANOS] a
 * line with the frames it took, presented and dropped since the last line, their mean frame wait (taken until drawn) and render
 * (drawn and submitted, the wait for the swapchain's image included), the interface's drawings per second ([rendered], each one drawn
 * on the GPU) with their mean time on the UI thread, its rate while it animates (drawings that follow the last one within
 * [ANIMATION_GAP_NANOS]: the menu's slide, a toast), the interface pictures the window took, and what made the interface draw again
 * most often: the [TOP_CAUSES] snapshot states that changed before the most drawings, each with its drawings and its value now.
 */
internal class HdrWindowCounters {
    private var atNanos = -1L
    private val last = LongArray(NativeHdrPresentation.STAT_COUNT)
    private var renders = 0L
    private var renderNanos = 0L
    private var lastSkipped = 0L
    private var lastRenderAt = Long.MIN_VALUE
    private var animatedRenders = 0L
    private var animatedNanos = 0L

    /** A snapshot state that made the interface draw again: as it last read ([name]), and in how many drawings of the interval. */
    private class Cause(var name: String, var renders: Int)
    private val causes = HashMap<Any, Cause>()

    /**
     * One drawing of the interface at [atNanos], [nanos] on the UI thread, after the snapshot states [changed] changed (each counted
     * once; none: [NO_STATE]). UI thread.
     */
    fun rendered(changed: List<Any>, nanos: Long, at: Long = System.nanoTime()) {
        renders++
        renderNanos += nanos
        val gap = at - lastRenderAt
        if (lastRenderAt != Long.MIN_VALUE && gap in 1 until ANIMATION_GAP_NANOS) {
            animatedRenders++
            animatedNanos += gap
        }
        lastRenderAt = at
        if (changed.isEmpty()) count(NO_STATE, NO_STATE)
        for (state in changed.distinct()) count(state, causeName(state))
    }

    private fun count(key: Any, name: String) {
        val cause = causes.getOrPut(key) { Cause(name, 0) }
        cause.name = name
        cause.renders++
    }

    /**
     * [stats] are the presenter's (NativeHdrPresentation.stats), [skippedTicks] the interface clock's skipped ticks so far (the UI thread
     * was late); null until [INTERVAL_NANOS] after the last line (or the first call).
     */
    fun next(nowNanos: Long, stats: LongArray, shown: Boolean, skippedTicks: Long = 0): String? {
        if (atNanos >= 0 && nowNanos - atNanos < INTERVAL_NANOS) return null
        val first = atNanos < 0
        val seconds = (nowNanos - atNanos) / 1e9
        atNanos = nowNanos
        val delta = LongArray(last.size) { stats[it] - last[it] }
        stats.copyInto(last, endIndex = last.size)
        val skipped = skippedTicks - lastSkipped
        lastSkipped = skippedTicks
        val rendered = renders
        val nanos = renderNanos
        renders = 0
        renderNanos = 0
        val animated = if (animatedNanos > 0) "%.1f".format(java.util.Locale.ROOT, animatedRenders * 1e9 / animatedNanos) else "-"
        animatedRenders = 0
        animatedNanos = 0
        val top = causes.values.sortedByDescending { it.renders }.take(TOP_CAUSES)
        causes.clear()
        if (first) return null
        val presented = delta[NativeHdrPresentation.STAT_PRESENTED]
        fun meanMs(sum: Long, count: Long) = if (count > 0) "%.2f".format(java.util.Locale.ROOT, sum / count / 1e6) else "-"
        val causeText = if (top.isEmpty()) "" else top.joinToString("; ", " causes: ") { "${it.renders}x ${it.name}" } // l10n-ignore
        val pictures = delta[NativeHdrPresentation.STAT_INTERFACE_PICTURES]
        return "HDR window ${if (shown) "shown" else "hidden"}: received=+${delta[NativeHdrPresentation.STAT_RECEIVED]} " + // l10n-ignore
            "presented=+$presented dropped=+${delta[NativeHdrPresentation.STAT_DROPPED]} " + // l10n-ignore
            "hdrFrames=+${delta[NativeHdrPresentation.STAT_HDR_FRAMES]} frameWaitMs=${meanMs(delta[NativeHdrPresentation.STAT_WAIT_NANOS], presented)} " + // l10n-ignore
            "renderMs=${meanMs(delta[NativeHdrPresentation.STAT_RENDER_NANOS], presented)} " + // l10n-ignore
            "interfaceFps=${"%.1f".format(java.util.Locale.ROOT, rendered / seconds)} interfaceAnimFps=$animated interfaceMs=${meanMs(nanos, rendered)} " + // l10n-ignore
            "interfacePictures=+$pictures interfaceDrawMs=${meanMs(delta[NativeHdrPresentation.STAT_INTERFACE_NANOS], pictures)} " + // l10n-ignore
            "uiLateTicks=+$skipped$causeText" // l10n-ignore
    }

    companion object {
        const val INTERVAL_NANOS = 5_000_000_000L

        /** Drawings closer than this to the last one are an animation's (below 20 per second the interface is not animating). */
        const val ANIMATION_GAP_NANOS = 50_000_000L

        /** The causes named in each line, and the length of a name. */
        const val TOP_CAUSES = 3
        const val CAUSE_LENGTH = 80

        /** A drawing no snapshot state asked for: an animation's frame (the frame clock) or a layout. */
        const val NO_STATE = "no state change (an animation or a layout)" // l10n-ignore

        /** A snapshot state's name in the log: its own text (`MutableState(value=…)`) without the identity hash, cut at [CAUSE_LENGTH]. */
        fun causeName(state: Any): String {
            val text = state.toString()
            val at = text.lastIndexOf('@')
            val name = if (at > 0 && at < text.length - 1 && text.substring(at + 1).all { it.isDigit() || it in 'a'..'f' }) text.substring(0, at) else text
            return name.take(CAUSE_LENGTH)
        }
    }
}

/** What a stream needs of the DELOS window (LinuxStreams): the window itself, and its keyboard's way for the HDR window's keys. */
internal interface StreamWindowHost {
    val window: java.awt.Window?

    /**
     * A key as AWT reports the DELOS window's: its key code and location (and Android's key code where AWT has none), down or up,
     * AWT's extended modifiers. UI thread.
     */
    fun key(key: SdlKeys.AwtKey, down: Boolean, modifiersEx: Int)

    /** Text the window's input method typed (Steam's on-screen keyboard), for the stream ([StreamInput.onText]). UI thread. */
    fun text(text: String)
}
