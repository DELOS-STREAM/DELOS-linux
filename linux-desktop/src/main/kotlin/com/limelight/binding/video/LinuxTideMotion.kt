// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.desktop.nativeapi.LinuxGl

/**
 * DELOS Tide's own motion on the desktop's GL: Android's TideMotion.java line for line (the stand-in for the Adreno driver's motion
 * estimation, which no desktop GL offers; Android uses it on every GPU without that), with the shared passes and constants
 * ([TideShaders] MOTION_BLUR, MOTION_LEVEL, MOTION_FLOW; [TideFlow]): DELOS for Apple's pyramidal Lucas-Kanade flow, one vector per
 * 8 × 8 luma px block. Its vectors point where a block's content was in the older picture ([TideFlow.SIGN]).
 *
 * Per picture of the pair: [build] blurs the luma (3 × 3 binomial) into level 0 and halves it three times (2 × 2 means); per estimate,
 * [estimate] runs the flow from the coarsest level (a ±3 texel block match there, ±24 luma px) to level 0.
 */
internal class LinuxTideMotion(val width: Int, val height: Int, private val vertexArray: Int) : AutoCloseable {
    val motionWidth = width / TideFlow.BLOCK
    val motionHeight = height / TideFlow.BLOCK
    private val framebuffer = LinuxGl.glGenFramebuffer()
    private val blurProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.MOTION_BLUR)
    private val levelProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.MOTION_LEVEL)
    private val flowProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.MOTION_FLOW)
    private val flowCurrent = LinuxGl.glGetUniformLocation(flowProgram, "current")
    private val flowPrevious = LinuxGl.glGetUniformLocation(flowProgram, "previous")
    private val flowCoarse = LinuxGl.glGetUniformLocation(flowProgram, "coarse")
    private val flowCoarsest = LinuxGl.glGetUniformLocation(flowProgram, "coarsest")
    private val flowLevelSize = LinuxGl.glGetUniformLocation(flowProgram, "levelSize")
    // The flow per level of an estimate; level 0 goes into the caller's field
    private val levels = IntArray(TideFlow.LEVELS - 1) { level ->
        texture(LinuxGl.GL_RGBA16F, TideFlow.cells(TideFlow.levelSize(width, level + 1)), TideFlow.cells(TideFlow.levelSize(height, level + 1)), true)
    }
    private val unused = texture(LinuxGl.GL_RGBA16F, 1, 1, false)

    /** A luma pyramid: [LEVELS] textures, level 0 at the luma size. */
    inner class Pyramid : AutoCloseable {
        val textures = IntArray(TideFlow.LEVELS) { level -> texture(LinuxGl.GL_R8, TideFlow.levelSize(width, level), TideFlow.levelSize(height, level), true) }
        override fun close() { for (t in textures) LinuxGl.glDeleteTexture(t) }
    }

    fun pyramid(): Pyramid = Pyramid()

    /** [sharp] (the LUMA pass's luma at the luma size) blurred into [into]'s level 0, then its means into the coarser levels. */
    fun build(sharp: Int, into: Pyramid) {
        LinuxGl.glBindVertexArray(vertexArray)
        bind(into.textures[0], width, height)
        LinuxGl.glUseProgram(blurProgram)
        sampler(blurProgram, 0, "sharp", sharp)
        draw()
        LinuxGl.glUseProgram(levelProgram)
        for (level in 1 until TideFlow.LEVELS) {
            bind(into.textures[level], TideFlow.levelSize(width, level), TideFlow.levelSize(height, level))
            sampler(levelProgram, 0, "finer", into.textures[level - 1])
            draw()
        }
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
    }

    /** The flow from [newer] back to [older] (pyramids), level 0 into [field] ([motionWidth] × [motionHeight], RGBA16F). */
    fun estimate(newer: Pyramid, older: Pyramid, field: Int) {
        LinuxGl.glBindVertexArray(vertexArray)
        LinuxGl.glUseProgram(flowProgram)
        for (level in TideFlow.LEVELS - 1 downTo 0) {
            val w = TideFlow.levelSize(width, level)
            val h = TideFlow.levelSize(height, level)
            val output = if (level == 0) field else levels[level - 1]
            bind(output, TideFlow.cells(w), TideFlow.cells(h))
            LinuxGl.glUniform1i(flowCoarsest, if (level == TideFlow.LEVELS - 1) 1 else 0)
            LinuxGl.glUniform2i(flowLevelSize, w, h)
            unit(0, flowCurrent, newer.textures[level])
            unit(1, flowPrevious, older.textures[level])
            unit(2, flowCoarse, if (level == TideFlow.LEVELS - 1) unused else levels[level])
            draw()
        }
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
    }

    override fun close() {
        for (t in levels) LinuxGl.glDeleteTexture(t)
        LinuxGl.glDeleteTexture(unused)
        for (p in intArrayOf(blurProgram, levelProgram, flowProgram)) LinuxGl.glDeleteProgram(p)
        LinuxGl.glDeleteFramebuffer(framebuffer)
    }

    private fun bind(texture: Int, w: Int, h: Int) {
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, texture, 0)
        LinuxGl.glDrawBuffers(DRAW_BUFFER)
        LinuxGl.glViewport(0, 0, w, h)
    }

    private fun unit(unit: Int, location: Int, texture: Int) {
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0 + unit)
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, texture)
        LinuxGl.glBindSampler(unit, 0)
        LinuxGl.glUniform1i(location, unit)
    }

    private fun sampler(program: Int, unit: Int, name: String, texture: Int) =
        unit(unit, LinuxGl.glGetUniformLocation(program, name), texture)

    private fun draw() = LinuxGl.glDrawArrays(LinuxGl.GL_TRIANGLE_STRIP, 0, 4)

    companion object {
        private val DRAW_BUFFER = intArrayOf(LinuxGl.GL_COLOR_ATTACHMENT0)

        private fun texture(format: Int, w: Int, h: Int, linear: Boolean): Int {
            val id = LinuxGl.glGenTexture()
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, id)
            LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, format, maxOf(1, w), maxOf(1, h))
            val filter = if (linear) LinuxGl.GL_LINEAR else LinuxGl.GL_NEAREST
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MIN_FILTER, filter)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAG_FILTER, filter)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_S, LinuxGl.GL_CLAMP_TO_EDGE)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_T, LinuxGl.GL_CLAMP_TO_EDGE)
            return id
        }
    }
}
