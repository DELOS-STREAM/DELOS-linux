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
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import com.limelight.diag.DiagLog
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.StreamRect
import java.awt.EventQueue
import kotlin.math.roundToInt

/**
 * The HDR stream window of one stream (NativeHdrPresentation, DELOS-STREAM/DELOS-linux#7). An X11 window (the DELOS window is one)
 * cannot be HDR on a Wayland desktop, so an HDR stream is shown in a native window of the presenter's own, full screen on the display
 * the DELOS window is on. It opens hidden before the launch and takes the frames from the first one on; until the launch tunnel has
 * opened onto the stream, the DELOS window runs the launch as in an SDR stream and shows the frames as SDR pictures the presenter makes
 * of them ([open]). Then the window shows ([show]) with the stream's interface drawn into it ([HdrOverlayScene]) and is all the player
 * sees. Its keys reach the stream as the DELOS window's ([StreamWindowHost.key], LinuxInput); its mouse and fingers go to the
 * interface's scene, where they reach the video's pointer as in the DELOS window, except the captured mouse's relative motion, which
 * goes to the stream directly; the controllers need no window.
 */
internal class HdrStreamWindow(
    private val stream: NativeStream,
    private val streamWidth: Int,
    private val streamHeight: Int,
    private val scaleMode: PreferenceConfiguration.ScaleMode,
    private val host: StreamWindowHost?,
) {
    @Volatile private var open = false
    @Volatile private var picturing = false
    private var pump: Thread? = null
    private var pictures: Thread? = null
    /** The interface's scene once it runs (UI thread): where the window's pointer goes. */
    var scene: HdrOverlayScene? = null
    // What the window was last told (UI thread); null: nothing yet
    private var relative: Boolean? = null
    private var cursor: Boolean? = null
    private val samples = LongArray(NativeHdrPresentation.SAMPLE_FIELDS * 256)
    private val counters = HdrWindowCounters()

    /** Whether the window has the keyboard focus: the controllers' keys go to the stream's interface then, as in the DELOS window. UI thread. */
    var focused = false
        private set

    /** The window was asked to show ([show]): from here it draws the stream and its interface. UI thread. */
    var shown = false
        private set
    private var presentedAtShow = 0L

    /** The window has presented a frame since it showed: the DELOS window under it need not draw the stream any more. UI thread. */
    var onScreen by mutableStateOf(false)
        private set

    /**
     * Opens the window hidden on the DELOS window's display and starts its presenter for a stream at [fps]; the frames it takes become
     * SDR pictures for the DELOS window ([FfmpegVideoRenderer.publishSdrPicture]) until it shows. Stream thread; false when it cannot
     * open.
     */
    fun open(fps: Int): Boolean {
        val window = host?.window
        val bounds = window?.graphicsConfiguration?.bounds
        val display = bounds?.let { intArrayOf(it.x, it.y, it.width, it.height) }
        NativeHdrPresentation.open(streamWidth, streamHeight, fps, scaleMode.ordinal, display) ?: return false
        open = true
        // The SDR pictures at most as large as the DELOS window's display in pixels: the window never draws them larger
        val scale = window?.graphicsConfiguration?.defaultTransform
        val maxWidth = bounds?.let { (it.width * (scale?.scaleX ?: 1.0)).roundToInt() }?.takeIf { it > 0 } ?: streamWidth
        val maxHeight = bounds?.let { (it.height * (scale?.scaleY ?: 1.0)).roundToInt() }?.takeIf { it > 0 } ?: streamHeight
        picturing = true
        NativeHdrPresentation.setPreview(maxWidth, maxHeight)
        pictures = Thread({ pumpPictures(maxWidth, maxHeight) }, "DELOS HDR pictures").apply { isDaemon = true; start() }
        pump = Thread(::pumpInput, "DELOS HDR input").apply { isDaemon = true; start() }
        return true
    }

    /**
     * Shows the window (the launch tunnel has opened onto the stream, the interface's first picture is in it): the presenter stops
     * making SDR pictures and draws the stream in HDR. UI thread, once.
     */
    fun show() {
        if (!open || shown) return
        shown = true
        picturing = false
        presentedAtShow = presented
        NativeHdrPresentation.setPreview(0, 0)
        NativeHdrPresentation.setVisible(true)
        // The captured mouse needs a shown window: the pointer's mode is told again
        relative = null
        cursor = null
        System.err.println("[DELOS HDR] the stream window takes over from the DELOS window")
    }

    /** Notes when the shown window has presented a frame ([onScreen]). UI thread. */
    fun checkOnScreen() {
        if (shown && !onScreen && presented > presentedAtShow) onScreen = true
    }

    /** The window's size in pixels; null before it is known. */
    fun drawableSize(): IntSize? {
        if (!open) return null
        val stats = NativeHdrPresentation.stats()
        val width = stats[NativeHdrPresentation.STAT_DRAWABLE_WIDTH].toInt()
        val height = stats[NativeHdrPresentation.STAT_DRAWABLE_HEIGHT].toInt()
        return if (width > 0 && height > 0) IntSize(width, height) else null
    }

    /** Frames the presenter took, shown or not: the stream's video has started once there is one. */
    val received: Long get() = if (open) NativeHdrPresentation.stats()[NativeHdrPresentation.STAT_RECEIVED] else 0L

    /** Frames presented (the stream's video drawn on the screen). */
    val presented: Long get() = if (open) NativeHdrPresentation.stats()[NativeHdrPresentation.STAT_PRESENTED] else 0L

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
        val area = VideoPointerMapper.area(drawable.width.toFloat(), drawable.height.toFloat(), picture.width, picture.height, mode)
            ?: return null
        return StreamRect(area.left.roundToInt(), area.top.roundToInt(), (area.left + area.width).roundToInt(), (area.top + area.height).roundToInt())
    }

    /** The presenter's numbers for the statistics ([NativeStream.updateStats]). */
    class Numbers(val width: Int, val height: Int, val received: Long, val presented: Long)

    /**
     * Hands the frames presented since the last call to [renderer]'s timings as the DELOS window's drawing records its own (the
     * wait from a frame's arrival to its drawing, the drawing, the presented frame's time), and returns the counters; null before
     * the first frame. UI thread.
     */
    fun feedStats(renderer: FfmpegVideoRenderer): Numbers? {
        if (!open) return null
        while (true) {
            val count = NativeHdrPresentation.drainSamples(samples)
            for (i in 0 until count) {
                val at = i * NativeHdrPresentation.SAMPLE_FIELDS
                renderer.latency.record(LatencyStages.AVAILABLE_TO_DRAW, samples[at + NativeHdrPresentation.SAMPLE_WAIT_NANOS])
                renderer.latency.record(LatencyStages.DRAW, samples[at + NativeHdrPresentation.SAMPLE_RENDER_NANOS])
                renderer.drawnFrameTimes.add(samples[at + NativeHdrPresentation.SAMPLE_PRESENTED_AT])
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
    fun counterLine(): String? = if (open) counters.next(System.nanoTime(), NativeHdrPresentation.stats(), shown) else null

    /**
     * The interface's scene drew its interface again ([HdrWindowCounters.rendered]) after the snapshot states [changed] changed (none:
     * an animation's frame or a layout). UI thread.
     */
    fun interfaceRendered(changed: List<Any>) = counters.rendered(changed)

    /** The interface's scene handed the presenter a picture that differs from the last ([HdrWindowCounters.interfacePictures]). UI thread. */
    fun interfacePictureSent() {
        counters.interfacePictures++
    }

    /** Takes the window off the screen at once (the stream ends); [close] frees it later. */
    fun hide() {
        if (open) NativeHdrPresentation.setVisible(false)
    }

    /** Closes the window and its Vulkan device. Off the UI thread: it waits for the presenter's thread. */
    fun close() {
        if (!open) return
        open = false
        picturing = false
        NativeHdrPresentation.close()
        pictures?.join(PUMP_STOP_MS)
        pump?.join(PUMP_STOP_MS)
    }

    /** Hands each new SDR picture to the DELOS window's video while the window is hidden. */
    private fun pumpPictures(maxWidth: Int, maxHeight: Int) {
        val size = IntArray(2)
        var last = 0L
        while (picturing) {
            // Waits for a new picture, then copies it into the renderer's next slot under its lock
            if (NativeHdrPresentation.waitPreview(last, 0L, 0, maxWidth, maxHeight, size, WAIT_MS) <= last) continue
            stream.renderer.publishSdrPicture(maxWidth, maxHeight) { address, rowBytes ->
                val taken = NativeHdrPresentation.waitPreview(last, address, rowBytes, maxWidth, maxHeight, size, 0)
                if (taken > last) {
                    last = taken
                    size.copyOf()
                } else null
            }
        }
    }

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
                NativeHdrPresentation.INPUT_KEY -> SdlKeys.toAwt(events[at + 1], events[at + 2])?.let { key ->
                    host?.key(key, events[at + 3] == 1, SdlKeys.modifiersEx(events[at + 5]))
                }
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
                    if (!focused) input.focusLost()
                }
                // The window manager's close (Alt+F4, the title bar): the stream menu, which has Disconnect and Quit game
                NativeHdrPresentation.INPUT_CLOSE -> stream.menu?.show()
            }
        }
    }

    private companion object {
        const val BATCH = 64
        const val WAIT_MS = 100
        const val PUMP_STOP_MS = 500L
    }
}

/**
 * The HDR stream window's counters as the diagnostic log gets them (the presenter writes its own to stderr): every [INTERVAL_NANOS] a
 * line with the frames it took, presented and dropped since the last line, their mean frame wait (taken until drawn) and render
 * (drawn and submitted, the wait for the swapchain's image included), the interface's drawings ([rendered], each a CPU drawing of the
 * whole window) and the pictures of them that changed and were uploaded ([interfacePictures]), and what made the interface draw
 * again most often: the [TOP_CAUSES] snapshot states that changed before the most drawings, each with its drawings and its value now.
 */
internal class HdrWindowCounters {
    private var atNanos = -1L
    private val last = LongArray(NativeHdrPresentation.STAT_COUNT)
    private var lastPictures = 0L
    private var renders = 0L

    /** A snapshot state that made the interface draw again: as it last read ([name]), and in how many drawings of the interval. */
    private class Cause(var name: String, var renders: Int)
    private val causes = HashMap<Any, Cause>()

    /** Pictures of the interface that differed from the last one and were handed to the presenter so far (UI thread). */
    var interfacePictures = 0L

    /** One drawing of the interface after the snapshot states [changed] changed (each counted once; none: [NO_STATE]). UI thread. */
    fun rendered(changed: List<Any>) {
        renders++
        if (changed.isEmpty()) count(NO_STATE, NO_STATE)
        for (state in changed.distinct()) count(state, causeName(state))
    }

    private fun count(key: Any, name: String) {
        val cause = causes.getOrPut(key) { Cause(name, 0) }
        cause.name = name
        cause.renders++
    }

    /** [stats] are the presenter's (NativeHdrPresentation.stats); null until [INTERVAL_NANOS] after the last line (or the first call). */
    fun next(nowNanos: Long, stats: LongArray, shown: Boolean): String? {
        if (atNanos >= 0 && nowNanos - atNanos < INTERVAL_NANOS) return null
        val first = atNanos < 0
        atNanos = nowNanos
        val delta = LongArray(last.size) { stats[it] - last[it] }
        stats.copyInto(last, endIndex = last.size)
        val pictures = interfacePictures - lastPictures
        lastPictures = interfacePictures
        val rendered = renders
        renders = 0
        val top = causes.values.sortedByDescending { it.renders }.take(TOP_CAUSES)
        causes.clear()
        if (first) return null
        val presented = delta[NativeHdrPresentation.STAT_PRESENTED]
        fun meanMs(sum: Long) = if (presented > 0) "%.2f".format(java.util.Locale.ROOT, sum / presented / 1e6) else "-"
        val causeText = if (top.isEmpty()) "" else top.joinToString("; ", " causes: ") { "${it.renders}x ${it.name}" } // l10n-ignore
        return "HDR window ${if (shown) "shown" else "hidden"}: received=+${delta[NativeHdrPresentation.STAT_RECEIVED]} " + // l10n-ignore
            "presented=+$presented dropped=+${delta[NativeHdrPresentation.STAT_DROPPED]} " + // l10n-ignore
            "hdrFrames=+${delta[NativeHdrPresentation.STAT_HDR_FRAMES]} frameWaitMs=${meanMs(delta[NativeHdrPresentation.STAT_WAIT_NANOS])} " + // l10n-ignore
            "renderMs=${meanMs(delta[NativeHdrPresentation.STAT_RENDER_NANOS])} interfaceRenders=+$rendered " + // l10n-ignore
            "interfacePictures=+$pictures$causeText" // l10n-ignore
    }

    companion object {
        const val INTERVAL_NANOS = 5_000_000_000L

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
}
