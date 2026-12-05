// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.binding.video.AmbientGeometry
import com.limelight.binding.video.AmbientGlow
import kotlin.math.min

/**
 * Glow between copies of the picture (Android: AmbientRenderer.onCopy and stepGlow), for both Linux stream windows ([AmbientPass],
 * the HDR window's HdrAmbient): a copy equal to the last one is no new frame and moves nothing (a paused game); a new one steps
 * [glow] by the time since its last step, and Glow's own [time] moves with new frames only. The HDR stream window goes on from the
 * DELOS window's glow ([continueFrom]), so its bars do not start again from black at the hand-off. Each change and the copy for
 * that hold the object's lock: the two windows' threads differ.
 */
class AmbientGlowFrames {
    var glow: AmbientGlow? = null
        private set

    /** Glow's own time, seconds (the glow shader's `time`). */
    var time = 0f
        private set

    private var lastStep = 0L
    private var lastFrame = 0L
    private var lastHash = 0
    private var width = 0
    private var height = 0

    /**
     * A copy of the picture: [pixels] (`0xAARRGGBB`, rows from the top, [width] × [height] at its start) at [now] milliseconds, for
     * bars above and below the picture when [topAndBottom]. Returns whether it moved the glow (false: the same picture as the last copy).
     */
    @Synchronized
    fun copied(pixels: IntArray, width: Int, height: Int, topAndBottom: Boolean, now: Long): Boolean {
        var hash = 1
        for (i in 0 until width * height) hash = 31 * hash + pixels[i]
        if (glow != null && hash == lastHash && width == this.width && height == this.height) return false
        lastHash = hash
        this.width = width
        this.height = height
        val slices = AmbientGlow.slices(topAndBottom)
        var glow = glow
        if (glow == null || glow.slices != slices) {
            glow = AmbientGlow(slices)
            this.glow = glow
            lastStep = 0
            lastFrame = 0
        }
        if (lastFrame != 0L) time += min(AmbientGlow.MAXIMUM_STEP, (now - lastFrame) / 1000f)
        lastFrame = now
        glow.step(AmbientGeometry.bandProfiles(pixels, width, height, slices, topAndBottom),
            if (lastStep == 0L) 0f else (now - lastStep) / 1000f)
        lastStep = now
        return true
    }

    /** Starts again from nothing (another style, or the fill went away). */
    @Synchronized
    fun reset() {
        glow = null
    }

    /**
     * Goes on from where [other] is (the DELOS window's glow at the hand-off to the HDR stream window): its light, colours and time,
     * and its last copy and step, so the next copy steps on from them. False (nothing changes) when [other] has no glow yet.
     */
    @Synchronized
    fun continueFrom(other: AmbientGlowFrames): Boolean = synchronized(other) {
        val source = other.glow ?: return false
        val glow = AmbientGlow(source.slices)
        for (e in glow.edges.indices) {
            val from = source.edges[e]
            val to = glow.edges[e]
            to.samples = from.samples?.copyOf()
            from.envelope.copyInto(to.envelope)
            from.flare.copyInto(to.flare)
            from.colour.copyInto(to.colour)
        }
        this.glow = glow
        time = other.time
        lastStep = other.lastStep
        lastFrame = other.lastFrame
        lastHash = other.lastHash
        width = other.width
        height = other.height
        true
    }
}
