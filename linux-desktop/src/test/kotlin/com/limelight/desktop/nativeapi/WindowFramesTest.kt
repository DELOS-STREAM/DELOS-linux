// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Surface
import org.jetbrains.skiko.SkikoRenderDelegate
import kotlin.test.Test
import kotlin.test.assertEquals

/** The DELOS window turns opaque after an HDR stream only once Skiko has drawn fresh pictures (DELOS-linux#12). */
class WindowFramesTest {
    @Test fun theWaitEndsOnceAsTheSecondPictureStartsAndEveryPictureIsStillDrawn() {
        val events = mutableListOf<String>()
        val inner = object : SkikoRenderDelegate {
            override fun onRender(canvas: Canvas, width: Int, height: Int, nanoTime: Long) { events += "draw $nanoTime" }
        }
        val counting = WindowFrames.Counting(inner, 2) { events += "reached" }
        val canvas = Surface.makeRasterN32Premul(1, 1).canvas
        for (frame in 1L..3L) counting.onRender(canvas, 1280, 800, frame)
        // The first picture went to the window before the second starts; the third draws on without another call
        assertEquals(listOf("draw 1", "reached", "draw 2", "draw 3"), events)
    }
}
