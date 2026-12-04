package com.limelight.shell.platform

/*
 * Platform names of the running stream for the in-stream UI (loader, menu, statistics, exit). On Android they are the stream
 * activity and Android's picture types; DELOS for Linux has the same names for its own stream (shell-desktop platform/StreamActivity.kt:
 * StreamActivity is the host's StreamSession there).
 */
typealias StreamActivity = com.limelight.DelosStreamActivity

/** A copied stream picture (the screenshot's frame). */
typealias StreamBitmap = android.graphics.Bitmap

/** Where the video sits in the window, in pixels. */
typealias StreamRect = android.graphics.Rect
