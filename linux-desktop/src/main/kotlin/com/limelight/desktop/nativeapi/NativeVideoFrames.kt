// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/** The GL side of the stream's video in the DELOS window (native bridge, `video_gl_frames.cpp`). */
internal object NativeVideoFrames {
    /**
     * Makes an offscreen GL context current on this thread, the kind Skiko draws the window with on Linux (GLX), so the video
     * pipeline smoke can draw with a GPU as the window does. False without an X display.
     */
    fun makeOffscreenGlCurrent(): Boolean = NativeMoonlightCore.load() && nativeMakeOffscreenGlCurrent()

    fun releaseOffscreenGl() = nativeReleaseOffscreenGl()

    private external fun nativeMakeOffscreenGlCurrent(): Boolean
    private external fun nativeReleaseOffscreenGl()
}
