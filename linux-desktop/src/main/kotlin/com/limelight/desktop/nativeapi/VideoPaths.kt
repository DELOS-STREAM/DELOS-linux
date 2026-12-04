// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/**
 * The routes a stream's video can take into the DELOS window, best first. Each one falls back to the next at the stream's start
 * and in the middle of it, without a crash:
 * 1. [GPU_FRAMES]: VA-API frames stay on the GPU (video engine → dma-buf → the window's GL texture). Needs VA-API video
 *    processing, dma-buf export and a window that draws with OpenGL whose GL has GL_EXT_memory_object_fd (Mesa on AMD and Intel;
 *    NVIDIA only through nvidia-vaapi-driver).
 * 2. [HARDWARE_PLANES]: a hardware decoder's frames mapped or copied to the CPU, their planes uploaded to Skia, colour made by a
 *    shader on the window's GPU (any GL).
 * 3. [SOFTWARE_PLANES]: FFmpeg's software decoder (no hardware decoder, e.g. NVIDIA without nvidia-vaapi-driver, virtual
 *    machines), the same planes and shader.
 */
enum class VideoPath(val text: String) {
    GPU_FRAMES("VA-API frames stay on the GPU (video engine -> dma-buf -> the window's GL texture)"),
    HARDWARE_PLANES("hardware decoding (%s), its frames copied to the CPU as planes, colour made on the GPU"),
    SOFTWARE_PLANES("software decoding (FFmpeg), its planes uploaded, colour made on the GPU"),
}

internal object VideoPaths {
    /**
     * Why GPU frames cannot work in a window that draws with [renderApi] (Skiko's graphics API name), or null when they can be
     * tried. Unknown (null, no window) is tried: the first frame's import check decides.
     */
    fun gpuFramesRefusal(renderApi: String?): String? =
        if (renderApi == null || renderApi == "OPENGL") null else "the window draws with $renderApi, not OpenGL"

    /**
     * The route of a delivered frame: [gpuFrame] when it stayed on the GPU, else by the decoder's [decoderStatus] ("active=<api>");
     * null while the decoder has not said yet.
     */
    fun pathOf(gpuFrame: Boolean, decoderStatus: String): Pair<VideoPath, String>? {
        if (gpuFrame) return VideoPath.GPU_FRAMES to "vaapi"
        val active = Regex("""active=([\w-]+)""").find(decoderStatus)?.groupValues?.get(1)
        return when (active) {
            null, "hardware-initialized" -> null
            "software" -> VideoPath.SOFTWARE_PLANES to "software"
            else -> VideoPath.HARDWARE_PLANES to active
        }
    }
}

/** Logs the route a stream's video takes: once at its first frame, and again whenever it changes (a fallback). */
internal class VideoPathLog(private val log: (String) -> Unit) {
    private var current: Pair<VideoPath, String>? = null
    private var lastStatus: String? = null
    private var lastGpu = false

    fun frame(gpuFrame: Boolean, decoderStatus: String) {
        if (current != null && gpuFrame == lastGpu && decoderStatus === lastStatus) return
        lastGpu = gpuFrame
        lastStatus = decoderStatus
        val path = VideoPaths.pathOf(gpuFrame, decoderStatus) ?: return
        if (path == current) return
        val previous = current
        current = path
        val text = path.first.text.format(path.second)
        log(if (previous == null) "Video path: $text" else "Video path changed: $text (was: ${previous.first.text.format(previous.second)})")
    }
}
