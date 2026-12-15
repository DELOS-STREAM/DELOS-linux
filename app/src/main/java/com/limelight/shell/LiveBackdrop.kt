package com.limelight.shell

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap

/**
 * The stream's picture as it is now, for liquid glass over the stream (owner, 2026-12-16: the stream menu hint's glass blurs the
 * live game under it, not only the menu). The picture lies in another window than the menu, so the menu cannot blur it in its own
 * drawing: the host copies it, small, several times a second while [run] is on, and [frame] is the newest copy.
 */
internal interface LiveBackdrop {
    /** The newest copy of the picture, null before the first one; a snapshot state, so a drawing that reads it follows it. */
    val frame: BackdropFrame?

    /** Copies run only while something shows glass over the stream. */
    fun run(on: Boolean)
}

/** One copy: [image] (smaller than the picture) stretched over [bounds], the picture's place in the menu's window in pixels. */
internal class BackdropFrame(val image: ImageBitmap, val bounds: Rect)
