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

/** Triple-buffered Skia raster target for FFmpeg's BGRA output. Audio remains intentionally unavailable. */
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
        cleanupVideo()
        val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        rowBytes = Math.multiplyExact(width, 4)
        slots = List(3) {
            val bitmap = Bitmap()
            check(bitmap.setImageInfo(info, rowBytes) && bitmap.allocPixels()) { "Could not allocate a Skia video frame buffer" }
            Slot(bitmap, bitmap.asComposeImageBitmap())
        }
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

    /** No silent audio sink: native connection setup fails until a real Linux audio renderer is supplied. */
    override fun initAudio(audioConfiguration: Int, sampleRate: Int, channels: Int, streams: Int, coupledStreams: Int, samplesPerFrame: Int, mapping: ByteArray): Boolean = false
    override fun startAudio() = Unit
    override fun stopAudio() = Unit
    override fun cleanupAudio() = Unit
    override fun submitAudioSample(data: ByteArray) = Unit
}
