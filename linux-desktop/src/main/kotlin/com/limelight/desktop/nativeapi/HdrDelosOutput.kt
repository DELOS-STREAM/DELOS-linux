// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.binding.video.LinuxDelosOutput

/**
 * The DELOS output in an HDR stream's window (DELOS-STREAM/DELOS-linux#29, #30): the stream's [stage] (DELOS Pearl, Sharpen only,
 * DELOS Tide, with the stream menu's live controls) on the HDR presenter's pictures. The presenter's thread calls it through the
 * stream bridge (hdr_stage_gl.cpp, hdr_presenter_api.h's DelosHdrStage) with a GL context of the bridge's own current: the frame's
 * RGBA16F copy in its PQ code values goes in, the stage's RGBA16F picture comes out and the presenter draws it with the frame's
 * colour and HDR metadata. [pacer] gives each draw its refresh (MAILBOX shows a picture at the refresh after its submission) and the
 * display's period, as the DELOS window's presents do for an SDR stream.
 */
internal class HdrDelosOutput(private val stage: LinuxDelosOutput, private val pacer: HdrFramePacer?) {
    /**
     * Presenter thread, the bridge's GL context [glContext] current: the picture [texture] ([width] × [height], RGBA16F, its top row
     * first, PQ or HLG code values when [hdr]) of decoded frame [picture] at [timestampNs] through the stage for a presentation of
     * [presentationWidth] × [presentationHeight]. Null: the stage does not run (the presenter draws the frame directly).
     */
    @Suppress("unused") // hdr_stage_gl.cpp
    fun render(texture: Int, width: Int, height: Int, hdr: Boolean, presentationWidth: Int, presentationHeight: Int,
               picture: Long, timestampNs: Long, glContext: Long): LinuxDelosOutput.Output? {
        val now = System.nanoTime()
        val present = pacer?.presentAfter(now) ?: now
        val refreshHz = pacer?.refreshHz ?: WindowPacingMode.displayRefreshHz()
        return stage.render(texture, width, height, false, presentationWidth, presentationHeight, picture, glContext, timestampNs,
            present, (1e9 / refreshHz).toLong(), tenBit = true, hdr = hdr)
    }

    /**
     * Presenter thread, before each picture: true while neither the upscaler nor frame generation runs, so the presenter skips the
     * picture's copy and its wait for the GPU ([render] would answer null).
     */
    @Suppress("unused") // hdr_stage_gl.cpp
    fun idle(): Boolean = !stage.active

    /** Presenter thread, the bridge's GL context current, as the presenter's device goes: the stage frees its GL objects. */
    @Suppress("unused") // hdr_stage_gl.cpp
    fun release() = stage.release()

    /** The bridge's GL cannot take the presenter's pictures here ([reason]): the menu shows the upscaler and frame generation unavailable. */
    @Suppress("unused") // hdr_stage_gl.cpp
    fun unavailable(reason: String) = stage.unavailable(reason)
}
