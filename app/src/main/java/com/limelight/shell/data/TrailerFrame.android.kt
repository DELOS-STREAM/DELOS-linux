package com.limelight.shell.data

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.OutputStream

/** A frame decoded from a trailer (an Android Bitmap); DELOS for Linux has a Skia twin (shell-desktop/.../data/TrailerFrame.kt). */
class TrailerFrame internal constructor(private val bitmap: Bitmap) {
    /** The frame scaled with filtering to [width] x [height], as ARGB pixels row by row. */
    fun pixels(width: Int, height: Int): IntArray {
        val small = Bitmap.createScaledBitmap(bitmap, width, height, true)
        val pixels = IntArray(width * height)
        small.getPixels(pixels, 0, width, 0, 0, width, height)
        if (small !== bitmap) small.recycle()
        return pixels
    }

    /** Writes the frame to [out] as a JPEG of [quality] (0–100). */
    fun writeJpeg(out: OutputStream, quality: Int) {
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
    }

    /** Frees the frame's pixels. */
    fun recycle() = bitmap.recycle()

    companion object {
        /** The first frame of the video file at [path] (the sync frame closest to its start); null when there is none. */
        fun first(path: String): TrailerFrame? = MediaMetadataRetriever().run {
            try {
                setDataSource(path)
                getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let(::TrailerFrame)
            } finally {
                release()
            }
        }
    }
}
