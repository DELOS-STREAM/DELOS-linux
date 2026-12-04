// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.input.SdlKeys
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import com.limelight.preferences.PreferenceConfiguration
import java.awt.EventQueue

/**
 * The HDR stream window of one stream (NativeHdrPresentation, DELOS-STREAM/DELOS-linux#7). An X11 window (the DELOS window is one)
 * cannot be HDR on a Wayland desktop, so during an HDR stream the video is shown in a native window of the presenter's own, over the
 * DELOS window. The stream's interface is still the DELOS window's: the window is shown only while the stream has nothing of its own
 * on screen (no loader, menu or result, [NativeStream.hdrWindowWanted]) and hidden while it has, so the menu opens over the DELOS
 * window (with no picture behind it). Its keys reach the stream as the DELOS window's ([windowKey], LinuxInput), its mouse as the
 * video's ([StreamInput]); the controllers do not need a window. Drawing the stream's interface into the HDR window itself (Moonlight
 * Qt's overlays) is the next stage.
 */
internal class HdrStreamWindow(
    private val stream: NativeStream,
    private val streamWidth: Int,
    private val streamHeight: Int,
    private val scaleMode: PreferenceConfiguration.ScaleMode,
    /** A key as AWT reports the DELOS window's: its key code and location, down or up, AWT's extended modifiers. UI thread. */
    private val windowKey: (code: Int, location: Int, down: Boolean, modifiersEx: Int) -> Unit,
) {
    @Volatile private var open = false
    private var pump: Thread? = null
    // What the window was last told (UI thread)
    private var visible = false
    private var relative = false
    private var cursor = false

    /** Opens the window, hidden, for a stream at [fps]. Stream thread; false when the presenter cannot open it. */
    fun open(fps: Int): Boolean {
        if (!NativeHdrPresentation.start(streamWidth, streamHeight, fps, scaleMode.ordinal)) return false
        open = true
        pump = Thread(::pumpInput, "DELOS HDR input").apply { isDaemon = true; start() }
        return true
    }

    /** Frames the presenter took, shown or not: the stream's first frame has arrived once there is one. */
    val framesReceived: Long get() = if (open) NativeHdrPresentation.stats()[NativeHdrPresentation.STAT_RECEIVED] else 0L

    /**
     * Shows the window when [shown], with the mouse captured (relative, no cursor) when [captured] and the cursor shown when
     * [cursorVisible]. UI thread; cheap when nothing changed.
     */
    fun sync(shown: Boolean, captured: Boolean, cursorVisible: Boolean) {
        if (!open) return
        if (shown != visible) {
            visible = shown
            NativeHdrPresentation.setVisible(shown)
        }
        if (captured != relative || cursorVisible != cursor) {
            relative = captured
            cursor = cursorVisible
            NativeHdrPresentation.setPointer(captured, cursorVisible)
        }
    }

    /** Takes the window off the screen at once (the stream ends); [close] frees it later. UI thread. */
    fun hide() = sync(shown = false, captured = false, cursorVisible = true)

    /** Closes the window and its Vulkan device. Off the UI thread: it waits for the presenter's thread. */
    fun close() {
        if (!open) return
        open = false
        NativeHdrPresentation.stop()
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
        for (event in 0 until count) {
            val at = event * NativeHdrPresentation.INPUT_FIELDS
            when (events[at]) {
                NativeHdrPresentation.INPUT_KEY -> SdlKeys.toAwt(events[at + 1], events[at + 2])?.let { key ->
                    windowKey(key.code, key.location, events[at + 3] == 1, SdlKeys.modifiersEx(events[at + 5]))
                }
                NativeHdrPresentation.INPUT_MOTION ->
                    if (relative) input.pointerMoved(events[at + 3], events[at + 4])
                    else input.pointerAt(events[at + 1].toFloat(), events[at + 2].toFloat(), events[at + 5].toFloat(), events[at + 6].toFloat(),
                        streamWidth, streamHeight, scaleMode)
                // SDL's buttons are Moonlight's: 1 left, 2 middle, 3 right, 4 X1, 5 X2
                NativeHdrPresentation.INPUT_BUTTON -> if (events[at + 1] in StreamInput.BUTTON_LEFT..StreamInput.BUTTON_X2)
                    input.button(events[at + 1], events[at + 2] == 1)
                NativeHdrPresentation.INPUT_WHEEL -> input.scroll(events[at + 1], events[at + 2])
                NativeHdrPresentation.INPUT_FOCUS -> if (events[at + 1] == 0) input.focusLost()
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
