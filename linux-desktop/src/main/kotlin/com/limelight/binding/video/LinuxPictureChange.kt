// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.desktop.nativeapi.LinuxGl

/**
 * How much a picture changed, ported 1:1 from Android's PictureChange.java: DELOS Tide's repeat test and DELOS Pearl's test before
 * it shows a near-empty frame's previous picture again (#116). Two pictures are compared on a [TideDecisions.CELLS_X] ×
 * [TideDecisions.CELLS_Y] grid of cells of 4 × 4 samples each ([TideShaders.DIFF]), drawn on the GPU and read back (about 9 KB, one
 * short wait); the result is in [difference]. For a stream of decoded frames only each frame's grid of samples is kept ([sample]):
 * the newest one and a reference. Drawing thread only, with its GL context current; [vertexArray] is the caller's (a core context
 * draws only with one bound).
 */
internal class LinuxPictureChange(private val vertexArray: Int) : AutoCloseable {
    /** The latest comparison. */
    val difference = TideDecisions.Difference()
    private val pixels = java.nio.ByteBuffer.allocate(TideDecisions.CELLS_X * TideDecisions.CELLS_Y * 4)
    private val bytes = ByteArray(TideDecisions.CELLS_X * TideDecisions.CELLS_Y * 4)
    private val samples = IntArray(2)
    private var framebuffer = 0
    private var sampleProgram = 0
    private var diffProgram = 0
    private var diffTexture = 0
    // The slot of the reference frame's samples and of the newest frame's (-1: none)
    private var kept = -1
    private var newest = -1

    /** Draws the grid of samples of a decoded frame in [source] (any size) as the newest frame. True when a reference frame is kept to [compareNewest] it with. */
    fun sample(source: Int): Boolean {
        LinuxGl.glBindVertexArray(vertexArray)
        if (samples[0] == 0) {
            sampleProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, SAMPLES)
            samples[0] = texture(LinuxGl.GL_RGBA16F, SAMPLES_WIDTH, SAMPLES_HEIGHT)
            samples[1] = texture(LinuxGl.GL_RGBA16F, SAMPLES_WIDTH, SAMPLES_HEIGHT)
        }
        newest = if (kept == 0) 1 else 0
        bindTarget(samples[newest], SAMPLES_WIDTH, SAMPLES_HEIGHT)
        LinuxGl.glUseProgram(sampleProgram)
        LinuxTide.sampler(sampleProgram, 0, "src", source)
        LinuxGl.glDrawArrays(LinuxGl.GL_TRIANGLE_STRIP, 0, 4)
        return kept >= 0
    }

    /** Compares the newest frame's samples with the reference's into [difference]. */
    fun compareNewest() = compare(samples[newest], samples[kept])

    /** The newest frame becomes the reference. */
    fun keepNewest() { kept = newest }

    /** Forgets the reference: the next frame starts over. */
    fun forget() {
        kept = -1
        newest = -1
    }

    /** Compares the pictures [a] and [b] (any sizes, read at the grid's sample positions) into [difference]. */
    fun compare(a: Int, b: Int) {
        LinuxGl.glBindVertexArray(vertexArray)
        if (diffProgram == 0) {
            diffProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.DIFF)
            diffTexture = texture(LinuxGl.GL_RGBA8, TideDecisions.CELLS_X, TideDecisions.CELLS_Y)
        }
        bindTarget(diffTexture, TideDecisions.CELLS_X, TideDecisions.CELLS_Y)
        LinuxGl.glUseProgram(diffProgram)
        LinuxTide.sampler(diffProgram, 0, "a", a)
        LinuxTide.sampler(diffProgram, 1, "b", b)
        LinuxGl.glDrawArrays(LinuxGl.GL_TRIANGLE_STRIP, 0, 4)
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
        LinuxGl.glReadPixelsBytes(0, 0, TideDecisions.CELLS_X, TideDecisions.CELLS_Y, LinuxGl.GL_RGBA, bytes)
        pixels.clear()
        pixels.put(bytes)
        pixels.flip()
        difference.read(pixels)
    }

    private fun bindTarget(texture: Int, w: Int, h: Int) {
        if (framebuffer == 0) framebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, texture, 0)
        LinuxGl.glDrawBuffers(LinuxTide.DRAW_BUFFER)
        LinuxGl.glViewport(0, 0, w, h)
    }

    override fun close() {
        for (p in intArrayOf(sampleProgram, diffProgram)) if (p != 0) LinuxGl.glDeleteProgram(p)
        for (t in intArrayOf(diffTexture, samples[0], samples[1])) if (t != 0) LinuxGl.glDeleteTexture(t)
        if (framebuffer != 0) LinuxGl.glDeleteFramebuffer(framebuffer)
        sampleProgram = 0
        diffProgram = 0
        diffTexture = 0
        framebuffer = 0
        samples.fill(0)
        forget()
    }

    private companion object {
        // PictureChange.SAMPLES: each sample at its texel centre in a CELLS_X·4 × CELLS_Y·4 picture (what DIFF reads of a full one)
        const val SAMPLES_WIDTH = TideDecisions.CELLS_X * 4
        const val SAMPLES_HEIGHT = TideDecisions.CELLS_Y * 4
        const val SAMPLES = "#version 310 es\nprecision highp float; uniform sampler2D src; out vec4 color;\n" +
            "void main(){ color=vec4(texture(src,gl_FragCoord.xy/vec2($SAMPLES_WIDTH.0,$SAMPLES_HEIGHT.0)).rgb,1.0); }"

        fun texture(format: Int, w: Int, h: Int): Int {
            val id = LinuxGl.glGenTexture()
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, id)
            LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, format, w, h)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MIN_FILTER, LinuxGl.GL_LINEAR)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAG_FILTER, LinuxGl.GL_LINEAR)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_S, LinuxGl.GL_CLAMP_TO_EDGE)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_T, LinuxGl.GL_CLAMP_TO_EDGE)
            return id
        }
    }
}
