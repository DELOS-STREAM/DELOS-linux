// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.ui.unit.IntSize
import com.limelight.binding.video.LatencyStages
import com.limelight.desktop.input.SdlKeys
import com.limelight.desktop.input.VideoPointerMapper
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.StreamRect
import java.awt.EventQueue
import kotlin.math.roundToInt

/**
 * The HDR stream window of one stream (NativeHdrPresentation, DELOS-STREAM/DELOS-linux#7). An X11 window (the DELOS window is one)
 * cannot be HDR on a Wayland desktop, so an HDR stream is shown in a native window of the presenter's own, full screen on the display
 * the DELOS window is on, for the whole stream. The stream's interface is drawn into it as well ([HdrOverlayScene]): the window is
 * all the player sees. Its keys reach the stream as the DELOS window's ([StreamWindowHost.key], LinuxInput); its mouse and fingers go
 * to the interface's scene, where they reach the video's pointer as in the DELOS window, except the captured mouse's relative motion,
 * which goes to the stream directly; the controllers need no window.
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
    // What the window was last told (UI thread)
    private var relative = false
    private var cursor = true
    private val samples = LongArray(NativeHdrPresentation.SAMPLE_FIELDS * 256)

    /** Whether the window has the keyboard focus: the controllers' keys go to the stream's interface then, as in the DELOS window. UI thread. */
    var focused = false
        private set

    /** The launch arrival in this window. */
    val arrival = HdrArrival({ presented }) { System.err.println("[DELOS HDR] $it") }

    /**
     * Opens the window on the DELOS window's display and shows it (black until the first frame), for a stream at [fps]; waits until
     * the window is on screen with its size, which the interface is drawn at. Stream thread; false when it cannot open.
     */
    fun open(fps: Int): Boolean {
        val bounds = host?.window?.graphicsConfiguration?.bounds
        val display = bounds?.let { intArrayOf(it.x, it.y, it.width, it.height) }
        NativeHdrPresentation.open(streamWidth, streamHeight, fps, scaleMode.ordinal, display) ?: return false
        open = true
        NativeHdrPresentation.setVisible(true)
        val end = System.nanoTime() + SHOW_WAIT_NS
        while (drawableSize() == null && System.nanoTime() < end) Thread.sleep(10)
        pump = Thread(::pumpInput, "DELOS HDR input").apply { isDaemon = true; start() }
        return true
    }

    /** The window's size in pixels; null before it is on screen. */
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

    /** Takes the window off the screen at once (the stream ends); [close] frees it later. */
    fun hide() {
        if (open) NativeHdrPresentation.setVisible(false)
    }

    /** Closes the window and its Vulkan device. Off the UI thread: it waits for the presenter's thread. */
    fun close() {
        if (!open) return
        open = false
        NativeHdrPresentation.close()
        pump?.join(PUMP_STOP_MS)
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
        val size = drawableSize() ?: return
        for (event in 0 until count) {
            val at = event * NativeHdrPresentation.INPUT_FIELDS
            // A position in the window's points as the scene's pixels
            fun x(points: Int, width: Int) = if (width > 0) points * size.width / width.toFloat() else points.toFloat()
            fun y(points: Int, height: Int) = if (height > 0) points * size.height / height.toFloat() else points.toFloat()
            when (events[at]) {
                NativeHdrPresentation.INPUT_KEY -> SdlKeys.toAwt(events[at + 1], events[at + 2])?.let { key ->
                    host?.key(key, events[at + 3] == 1, SdlKeys.modifiersEx(events[at + 5]))
                }
                NativeHdrPresentation.INPUT_MOTION ->
                    if (relative) input.pointerMoved(events[at + 3], events[at + 4])
                    else scene?.mouseMoved(x(events[at + 1], events[at + 5]), y(events[at + 2], events[at + 6]))
                // SDL's buttons are Moonlight's: 1 left, 2 middle, 3 right, 4 X1, 5 X2
                NativeHdrPresentation.INPUT_BUTTON -> {
                    val button = events[at + 1]
                    val down = events[at + 2] == 1
                    if (button !in StreamInput.BUTTON_LEFT..StreamInput.BUTTON_X2) continue
                    if (relative) input.button(button, down)
                    else scene?.mouseButton(button, down, x(events[at + 3], events[at + 5]), y(events[at + 4], events[at + 6]))
                }
                NativeHdrPresentation.INPUT_WHEEL ->
                    if (relative) input.scroll(events[at + 1], events[at + 2]) else scene?.mouseWheel(events[at + 1], events[at + 2])
                NativeHdrPresentation.INPUT_TOUCH -> scene?.touch(events[at + 1], events[at + 2].toLong(),
                    events[at + 3] / 1e6f * size.width, events[at + 4] / 1e6f * size.height)
                NativeHdrPresentation.INPUT_FOCUS -> {
                    focused = events[at + 1] == 1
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
        /** How long opening waits for the window to be on screen. */
        const val SHOW_WAIT_NS = 2_000_000_000L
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
