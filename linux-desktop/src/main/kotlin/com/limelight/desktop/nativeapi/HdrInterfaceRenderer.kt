// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.Color
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.Picture
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import org.jetbrains.skiko.ExperimentalSkikoApi
import java.util.concurrent.atomic.AtomicReference

/**
 * The HDR stream window's interface on the GPU (DELOS-STREAM/DELOS-linux#7). The UI thread records the interface as a Skia picture
 * (no GPU work) and [publish]es it; the HDR presenter's own thread, the only thread that uses its Vulkan device, replays the newest
 * picture with Skia's Vulkan backend straight into the picture the window shows over the video ([draw]). No thread but the
 * presenter's ever locks the device's queue or waits for the GPU, and nothing is drawn on the CPU, read back or uploaded (except by
 * the opt-in diagnostic [HdrInterfaceDump]).
 */
class HdrInterfaceRenderer {
    /** The newest recorded picture, not drawn yet. */
    private val waiting = AtomicReference<Picture?>()

    // The presenter thread's alone
    private var context: DirectContext? = null
    private var unavailable = false
    private val surfaces = HashMap<Long, Pair<BackendRenderTarget, Surface>>()
    /** DELOS_HDR_DUMP_INTERFACE's diagnostic (#12), null normally. */
    private val dump = HdrInterfaceDump.fromEnvironment()

    /** UI thread: [picture] (owned from now on) is the interface from the window's next picture on. Never waits. */
    fun publish(picture: Picture) {
        waiting.getAndSet(picture)?.close()
        NativeHdrPresentation.interfaceChanged()
    }

    /**
     * The presenter's thread (hdr_presenter_bridge.cpp), the queue locked for it: replays the newest picture into the VkImage [image]
     * of [width] × [height] (its VkFormat, VkImageUsageFlags and VkImageLayout) and submits the drawing. False when there was none.
     */
    @Suppress("unused")
    fun draw(image: Long, format: Int, usage: Int, layout: Int, width: Int, height: Int): Boolean {
        val picture = waiting.getAndSet(null) ?: return false
        try {
            val context = context() ?: return false
            val surface = surface(context, image, format, usage, layout, width, height) ?: return false
            val canvas = surface.canvas
            canvas.clear(Color.TRANSPARENT)
            drawScaled(canvas, picture, width, height)
            context.flushAndSubmit(surface, false)
            dump?.capture(context, picture, width, height, ::drawScaled)
            return true
        } finally {
            picture.close()
        }
    }

    /** Draws [picture], recorded at the window's size; a picture of an earlier size is scaled until the next one comes. */
    private fun drawScaled(canvas: Canvas, picture: Picture, width: Int, height: Int) {
        val recorded = picture.cullRect
        val scaled = recorded.width > 0f && recorded.height > 0f && (recorded.width != width.toFloat() || recorded.height != height.toFloat())
        if (scaled) {
            canvas.save()
            canvas.scale(width / recorded.width, height / recorded.height)
        }
        canvas.drawPicture(picture)
        if (scaled) canvas.restore()
    }

    /** The presenter's thread, as its device goes: frees Skia's surfaces and context (and a picture never drawn). */
    @Suppress("unused")
    fun release() {
        for ((renderTarget, surface) in surfaces.values) {
            surface.close()
            renderTarget.close()
        }
        surfaces.clear()
        context?.close()
        context = null
        unavailable = false
        waiting.getAndSet(null)?.close()
    }

    @OptIn(ExperimentalSkikoApi::class)
    private fun context(): DirectContext? {
        context?.let { return it }
        if (unavailable) return null
        val device = NativeHdrPresentation.vulkanDevice()
        val made = device?.let {
            runCatching {
                DirectContext.makeVulkan(it.instance, it.physicalDevice, it.device, it.queue, it.queueFamily, it.getInstanceProcAddr,
                    it.getDeviceProcAddr, it.apiVersion)
            }.onFailure { failure ->
                System.err.println("[DELOS HDR] the interface cannot be drawn on the GPU: ${failure.message ?: failure}")
            }.getOrNull()
        }
        if (made == null) unavailable = true
        context = made
        return made
    }

    /** Skia's surface over [image], kept while the image is the presenter's (a new size makes new images). */
    private fun surface(context: DirectContext, image: Long, format: Int, usage: Int, layout: Int, width: Int, height: Int): Surface? {
        surfaces[image]?.let { (_, surface) -> if (surface.width == width && surface.height == height) return surface }
        surfaces.remove(image)?.let { (renderTarget, surface) ->
            surface.close()
            renderTarget.close()
        }
        // The presenter keeps two pictures: older images are gone
        if (surfaces.size >= MAX_SURFACES) {
            for ((renderTarget, surface) in surfaces.values) {
                surface.close()
                renderTarget.close()
            }
            surfaces.clear()
        }
        val renderTarget = BackendRenderTarget.makeVulkan(width, height, image, VK_IMAGE_TILING_OPTIMAL, layout, format, usage, 1, 1)
        val surface = Surface.makeFromBackendRenderTarget(context, renderTarget, SurfaceOrigin.TOP_LEFT, SurfaceColorFormat.RGBA_8888,
            null, null)
        if (surface == null) {
            renderTarget.close()
            System.err.println("[DELOS HDR] Skia cannot draw into the HDR window's ${width}x$height interface picture")
            return null
        }
        surfaces[image] = renderTarget to surface
        return surface
    }

    private companion object {
        /** The presenter's pictures (hdr_presenter.cpp's kInterfaceSlots). */
        const val MAX_SURFACES = 2
        const val VK_IMAGE_TILING_OPTIMAL = 0
    }
}
