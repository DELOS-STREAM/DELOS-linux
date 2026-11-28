// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

data class PresentedVideoFrame(
    val image: ImageBitmap,
    val width: Int,
    val height: Int,
    val frameNumber: Int,
    val presentationTimeUs: Long,
    val hdr: Boolean,
    val colorSpace: Int,
)

/** Triple-buffered Skia raster target for FFmpeg's BGRA output. Native audio is decoded and played separately. */
class FfmpegVideoRenderer : NativeStreamRenderer {
    private data class Slot(val bitmap: Bitmap, val image: ImageBitmap)

    private val mutableFrame = MutableStateFlow<PresentedVideoFrame?>(null)
    val frame: StateFlow<PresentedVideoFrame?> = mutableFrame
    private var slots: List<Slot> = emptyList()
    private var rowBytes = 0
    @Volatile private var running = false

    /** Allocates Skia-owned pixel memory; JNI/FFmpeg writes into these addresses without a frame copy. */
    @Synchronized
    override fun setupVideo(format: Int, width: Int, height: Int, frameRate: Int): LongArray {
        require(format == NativeMoonlightConnection.VIDEO_FORMAT_H264 ||
            format and 0x0f00 != 0) { "Linux FFmpeg renderer supports H.264 and HEVC" }
        require(width > 0 && height > 0 && frameRate > 0)
        if (slots.isNotEmpty() && slots.first().bitmap.width == width && slots.first().bitmap.height == height) {
            return addresses()
        }
        val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        val nextRowBytes = Math.multiplyExact(width, 4)
        val nextSlots = mutableListOf<Slot>()
        try {
            repeat(3) {
                val bitmap = Bitmap()
                try {
                    check(bitmap.setImageInfo(info, nextRowBytes) && bitmap.allocPixels()) {
                        "Could not allocate a Skia video frame buffer"
                    }
                    nextSlots += Slot(bitmap, bitmap.asComposeImageBitmap())
                } catch (failure: Throwable) {
                    bitmap.close()
                    throw failure
                }
            }
        } catch (failure: Throwable) {
            nextSlots.forEach { it.bitmap.close() }
            throw failure
        }

        // Keep the old decoder targets alive until all replacement surfaces have
        // distinct storage. Freeing first lets Skia immediately recycle the same
        // addresses, which can alias Moonlight's in-flight frame buffers during a
        // resolution change.
        val previousSlots = slots
        slots = nextSlots
        rowBytes = nextRowBytes
        mutableFrame.value = null
        previousSlots.forEach { it.bitmap.close() }
        return addresses()
    }

    @Synchronized
    private fun addresses(): LongArray = longArrayOf(pixelAddress(slots[0].bitmap), pixelAddress(slots[1].bitmap), pixelAddress(slots[2].bitmap), rowBytes.toLong())

    private fun pixelAddress(bitmap: Bitmap): Long {
        val pixmap = checkNotNull(bitmap.peekPixels()) { "Skia video bitmap has no pixels" }
        return try { pixmap.addr } finally { pixmap.close() }
    }

    override fun startVideo() { running = true }
    override fun stopVideo() { running = false }

    @Synchronized
    override fun cleanupVideo() {
        running = false
        mutableFrame.value = null
        slots.forEach { it.bitmap.close() }
        slots = emptyList()
        rowBytes = 0
    }

    override fun onVideoFramePresented(
        slot: Int, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long, hdr: Boolean, colorSpace: Int,
    ) {
        if (!running || slot !in slots.indices) return
        val target = slots[slot]
        target.bitmap.notifyPixelsChanged()
        mutableFrame.value = PresentedVideoFrame(target.image, width, height, frameNumber, presentationTimeUs, hdr, colorSpace)
    }

}
