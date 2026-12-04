package com.limelight.shell.platform

import androidx.compose.ui.graphics.ImageBitmap

/*
 * DELOS for Linux's platform names of the running stream (Android: StreamActivity.android.kt, the stream activity and Android's
 * picture types).
 */

/** The running stream: the host's [com.limelight.shell.StreamSession] (Android: DelosStreamActivity). */
typealias StreamActivity = com.limelight.shell.StreamSession

/** A copied stream picture (the screenshot's frame), as the host decoded it. */
typealias StreamBitmap = ImageBitmap

/** Where the video sits in the window, in pixels: Android's Rect with the members the shell reads. */
class StreamRect(@JvmField val left: Int, @JvmField val top: Int, @JvmField val right: Int, @JvmField val bottom: Int) {
    fun width(): Int = right - left
    fun height(): Int = bottom - top
}
