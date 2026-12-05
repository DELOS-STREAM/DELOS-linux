// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/** The GL side of the stream's video in the DELOS window (native bridge, `video_gl_frames.cpp`). */
internal object NativeVideoFrames {
    /**
     * With the window's GL context current: the GL texture of GPU [slot] of the ring [generation] (the video engine's RGB surface
     * itself, no copy). 0 when the ring has been replaced since (skip the frame), -1 when the import does not work in this context.
     */
    fun importSlot(generation: Long, slot: Int): Int = nativeImportSlot(generation, slot)

    /** Waits until the video engine finished writing GPU [slot] of the ring [generation]; on the drawing thread, before drawing it. */
    fun waitSlot(generation: Long, slot: Int) = nativeWaitSlot(generation, slot)

    /** The GPU frames turn off for the rest of the stream; the decoder's frames go through the CPU instead. */
    fun disable(reason: String) = nativeDisable(reason)

    /** Whether later streams may use GPU frames (on unless DELOS_VIDEO_GPU_FRAMES=0); the pipeline smoke measures both paths. */
    fun setAllowed(allowed: Boolean) = nativeSetAllowed(allowed)

    /** The GL context current on this thread (its native handle), 0 for none. */
    fun currentGlContext(): Long = nativeCurrentGlContext()

    /**
     * Makes an offscreen GL context current on this thread, the kind Skiko draws the window with on Linux (GLX), so the video
     * pipeline smoke can draw with a GPU as the window does. False without an X display.
     */
    fun makeOffscreenGlCurrent(): Boolean = NativeMoonlightCore.load() && nativeMakeOffscreenGlCurrent()

    fun releaseOffscreenGl() = nativeReleaseOffscreenGl()

    /**
     * With an offscreen GL current ([makeOffscreenGlCurrent]): whether this GL reads PyroWave's Vulkan images, through the same import
     * check as a stream's. Above 0 when it does, -1 when it cannot, -2 when no PyroWave decoder opens here.
     */
    fun pyroWaveImportSmoke(width: Int, height: Int): Int = nativePyroWaveImportSmoke(width, height)

    private external fun nativePyroWaveImportSmoke(width: Int, height: Int): Int
    private external fun nativeImportSlot(generation: Long, slot: Int): Int
    private external fun nativeWaitSlot(generation: Long, slot: Int)
    private external fun nativeDisable(reason: String)
    private external fun nativeSetAllowed(allowed: Boolean)
    private external fun nativeCurrentGlContext(): Long
    private external fun nativeMakeOffscreenGlCurrent(): Boolean
    private external fun nativeReleaseOffscreenGl()
}
