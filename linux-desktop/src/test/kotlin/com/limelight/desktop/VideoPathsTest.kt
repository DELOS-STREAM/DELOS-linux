// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.VideoPath
import com.limelight.desktop.nativeapi.VideoPathLog
import com.limelight.desktop.nativeapi.VideoPaths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VideoPathsTest {
    @Test fun gpuFramesAreTriedOnlyInAWindowThatDrawsWithOpenGl() {
        assertNull(VideoPaths.gpuFramesRefusal("OPENGL"))
        assertNull(VideoPaths.gpuFramesRefusal(null), "no window yet: the first frame's import check decides")
        assertEquals("the window draws with SOFTWARE_FAST, not OpenGL", VideoPaths.gpuFramesRefusal("SOFTWARE_FAST"))
    }

    @Test fun aFramesRouteFollowsWhereItStayedAndTheActiveDecoder() {
        assertEquals(VideoPath.GPU_FRAMES to "vaapi", VideoPaths.pathOf(true, "requested=auto active=vaapi device=/dev/dri/renderD128"))
        assertEquals(VideoPath.HARDWARE_PLANES to "vaapi",
            VideoPaths.pathOf(false, "requested=auto active=vaapi device=/dev/dri/renderD128 hardware-frames=12"))
        assertEquals(VideoPath.HARDWARE_PLANES to "cuda", VideoPaths.pathOf(false, "requested=auto active=cuda device=default"))
        assertEquals(VideoPath.SOFTWARE_PLANES to "software",
            VideoPaths.pathOf(false, "requested=auto active=software fallback=decode-error-vaapi"))
        assertNull(VideoPaths.pathOf(false, "decoder status pending"))
        assertNull(VideoPaths.pathOf(false, "requested=auto active=hardware-initialized awaiting-hardware-frame api=vaapi"))
    }

    @Test fun theRouteIsLoggedOnceAndAgainOnEachFallback() {
        val lines = mutableListOf<String>()
        val log = VideoPathLog { lines += it }
        val vaapi = "requested=auto active=vaapi device=/dev/dri/renderD128"
        log.frame(false, "decoder status pending")
        repeat(3) { log.frame(true, vaapi) }
        // The window's GL refused the GPU frames, then the hardware decoder failed
        repeat(3) { log.frame(false, vaapi) }
        repeat(3) { log.frame(false, "requested=auto active=software fallback=decode-error-vaapi") }
        assertEquals(3, lines.size)
        assertEquals("Video path: " + VideoPath.GPU_FRAMES.text, lines[0])
        assertEquals(true, lines[1].startsWith("Video path changed: hardware decoding (vaapi)"))
        assertEquals(true, lines[2].startsWith("Video path changed: software decoding (FFmpeg)"))
    }
}
