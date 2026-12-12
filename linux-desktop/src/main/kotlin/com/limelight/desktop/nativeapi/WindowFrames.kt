// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import org.jetbrains.skia.Canvas
import org.jetbrains.skiko.SkikoRenderDelegate
import java.awt.EventQueue
import java.awt.Window
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Waits until the DELOS window has drawn new pictures: a window shown again still has the picture it showed before it was hidden,
 * and gamescope shows that until Skiko draws (DELOS-STREAM/DELOS-linux#12: the launch tunnel flashed at an HDR stream's end).
 * UI thread.
 */
internal object WindowFrames {
    /**
     * Runs [then] on the UI thread once Skiko has started its [count]th picture of [window] (the ones before it went to the window),
     * or after [timeoutMs] at the latest (a window that draws nothing, or no Skiko layer).
     */
    fun after(window: Window, count: Int, timeoutMs: Int, then: () -> Unit) {
        val layer = SkikoGlContext.layers(window).firstOrNull()
        val inner = layer?.renderDelegate
        if (layer == null || inner == null) {
            javax.swing.Timer(timeoutMs) { then() }.apply { isRepeats = false }.start()
            return
        }
        lateinit var counting: Counting
        lateinit var timeout: javax.swing.Timer
        val done = AtomicBoolean(false)
        val finish = {
            if (done.compareAndSet(false, true)) {
                timeout.stop()
                // Only this wait's own wrapper is taken off: a delegate installed after it stays
                if (layer.renderDelegate === counting) layer.renderDelegate = inner
                then()
            }
        }
        counting = Counting(inner, count) { EventQueue.invokeLater(finish) }
        timeout = javax.swing.Timer(timeoutMs) { finish() }.apply { isRepeats = false }
        layer.renderDelegate = counting
        timeout.start()
    }

    /** Draws with [inner] and calls [reached] once, as the [count]th drawing starts. */
    internal class Counting(private val inner: SkikoRenderDelegate, private val count: Int, private val reached: () -> Unit) :
        SkikoRenderDelegate {
        private var started = 0

        override fun onRender(canvas: Canvas, width: Int, height: Int, nanoTime: Long) {
            if (++started == count) reached()
            inner.onRender(canvas, width, height, nanoTime)
        }
    }
}
