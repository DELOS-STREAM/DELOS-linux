// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Picture
import org.jetbrains.skia.Surface
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * A diagnostic for the HDR exit portal's specks (DELOS-STREAM/DELOS-linux#12), on only with `DELOS_HDR_DUMP_INTERFACE=<directory>`:
 * every interface picture the HDR window gets is drawn twice more, by Skia's Vulkan backend into a surface of its own on the
 * presenter's device (the same GPU path as the window's picture, without touching the presenter's image) and by Skia's CPU
 * rasterizer, and both are saved as PNG (`interface-<n>-gpu.png`, `interface-<n>-cpu.png`). Only the newest [KEEP] pairs stay, so
 * after a stream the directory holds its last pictures: the exit portal's first phase. Specks in the GPU picture but not the CPU one
 * put the cause in Skia's Vulkan drawing; clean pictures put it in libplacebo's overlay conversion or the blend into the PQ target.
 * The presenter's thread only draws and reads back; PNG encoding runs on a thread of its own and a busy encoder skips pictures.
 */
internal class HdrInterfaceDump private constructor(private val directory: File) {
    private var sequence = 0L
    private val encoder = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(QUEUED),
        { task -> Thread(task, "DELOS HDR interface dump").apply { isDaemon = true } }, ThreadPoolExecutor.DiscardPolicy())

    /** The presenter's thread: draws [picture] at [width] × [height] with [draw] on the GPU ([context]) and the CPU, and saves both. */
    fun capture(context: DirectContext, picture: Picture, width: Int, height: Int, draw: (Canvas, Picture, Int, Int) -> Unit) {
        if (encoder.queue.remainingCapacity() == 0) return
        val info = ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL)
        val gpu = Surface.makeRenderTarget(context, false, info)?.use { surface -> rendered(surface, info, picture, draw) }
        val cpu = Surface.makeRaster(info).use { surface -> rendered(surface, info, picture, draw) }
        val n = sequence++
        encoder.execute {
            gpu?.let { save(it, "interface-$n-gpu.png") }
            cpu?.let { save(it, "interface-$n-cpu.png") }
            File(directory, "interface-${n - KEEP}-gpu.png").delete()
            File(directory, "interface-${n - KEEP}-cpu.png").delete()
        }
    }

    private fun rendered(surface: Surface, info: ImageInfo, picture: Picture, draw: (Canvas, Picture, Int, Int) -> Unit): Bitmap? {
        surface.canvas.clear(org.jetbrains.skia.Color.TRANSPARENT)
        draw(surface.canvas, picture, info.width, info.height)
        val bitmap = Bitmap()
        if (!bitmap.allocPixels(info) || !surface.readPixels(bitmap, 0, 0)) {
            bitmap.close()
            return null
        }
        return bitmap
    }

    private fun save(bitmap: Bitmap, name: String) {
        try {
            Image.makeFromBitmap(bitmap).use { it.encodeToData(EncodedImageFormat.PNG) }?.use { File(directory, name).writeBytes(it.bytes) }
        } finally {
            bitmap.close()
        }
    }

    companion object {
        /** The pictures kept: about two seconds at 60 Hz, more than the exit portal's first phase. */
        private const val KEEP = 120L
        private const val QUEUED = 4

        /** The dump the environment asks for, or null (the normal case). */
        fun fromEnvironment(): HdrInterfaceDump? {
            val path = System.getenv("DELOS_HDR_DUMP_INTERFACE")?.takeIf { it.isNotBlank() } ?: return null
            val directory = File(path)
            if (!directory.isDirectory && !directory.mkdirs()) {
                System.err.println("[DELOS HDR] DELOS_HDR_DUMP_INTERFACE: no directory $path") // l10n-ignore
                return null
            }
            System.err.println("[DELOS HDR] saving the interface pictures (GPU and CPU) to $path") // l10n-ignore
            return HdrInterfaceDump(directory)
        }
    }
}
