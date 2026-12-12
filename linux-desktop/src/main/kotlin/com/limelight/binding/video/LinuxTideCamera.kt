// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.desktop.nativeapi.LinuxGl
import com.limelight.binding.video.TideCameraFit.BLOCK
import com.limelight.binding.video.TideCameraFit.CAP_X
import com.limelight.binding.video.TideCameraFit.CAP_Y
import com.limelight.binding.video.TideCameraFit.FAST_CAP_SHARE
import com.limelight.binding.video.TideCameraFit.FAST_MEAN
import com.limelight.binding.video.TideCameraFit.RANGE_X
import com.limelight.binding.video.TideCameraFit.RANGE_Y
import com.limelight.binding.video.TideCameraFit.SPARSE_HALF
import com.limelight.binding.video.TideCameraFit.SPARSE_LUMA

/**
 * DELOS Tide on fast camera motion, ported 1:1 from Android's TideCamera.java (its passes, sizes and formats; the shaders are the
 * shared [TideShaders], the camera fit the shared [TideCameraFit]): on a pair the previous pair's field shows as fast, its own
 * search finds the camera's motion, a robust homography is fitted to it on the CPU, and each block keeps the camera's motion, the
 * search's local vector or its own vector (the ladder), then the vector median once more. GL thread only.
 */
internal class LinuxTideCamera(private val lumaWidth: Int, private val lumaHeight: Int, private val motionWidth: Int,
                               private val motionHeight: Int, private val blockX: Int, private val blockY: Int,
                               private val vertexArray: Int) : AutoCloseable {
    private val levelWidth = IntArray(3)
    private val levelHeight = IntArray(3)
    private val older = IntArray(3)
    private val newer = IntArray(3)
    private val search = IntArray(4)
    private var statTiles = 0
    private var statTexture = 0
    private var rowsTexture = 0
    private var localTexture = 0
    private var ladderTexture = 0
    private var output = 0
    private var framebuffer = 0
    private var statProgram = 0
    private var statSumProgram = 0
    private var poolProgram = 0
    private var searchProgram = 0
    private var rowsProgram = 0
    private var ladderProgram = 0
    private var medianProgram = 0
    private val statPixel = FloatArray(4)
    private val tilesWidth = (motionWidth + 7) / 8
    private val tilesHeight = (motionHeight + 7) / 8
    private val gridWidth: Int
    private val gridHeight: Int
    private val vectors: FloatArray
    private val vx: DoubleArray
    private val vy: DoubleArray
    private val px: DoubleArray
    private val py: DoubleArray
    private val weight: DoubleArray
    private val matrix = FloatArray(9)
    var pairs = 0L
        private set
    var fastPairs = 0L
        private set
    private var statPending = false

    init {
        var w = lumaWidth
        var h = lumaHeight
        for (k in 0 until 3) {
            w /= 2
            h /= 2
            levelWidth[k] = w
            levelHeight[k] = h
        }
        gridWidth = levelWidth[2] / BLOCK
        gridHeight = levelHeight[2] / BLOCK
        val n = gridWidth * gridHeight
        vectors = FloatArray(maxOf(1, n) * 4)
        vx = DoubleArray(n)
        vy = DoubleArray(n)
        px = DoubleArray(n)
        py = DoubleArray(n)
        weight = DoubleArray(n)
        val span = BLOCK * 8
        for (j in 0 until gridHeight) for (i in 0 until gridWidth) {
            px[j * gridWidth + i] = (i + .5) * span
            py[j * gridWidth + i] = (j + .5) * span
        }
    }

    /** Whether the luma size leaves a search grid worth fitting a camera to. */
    fun usable(): Boolean = gridWidth >= 4 && gridHeight >= 3

    /** The field the ladder made (valid after [draw] returned true). */
    fun field(): Int = output

    /** A new start (a stream reset): the next pair does not take the previous one's statistics. */
    fun forget() { statPending = false }

    /** TideCamera.draw (TideCamera.java:154-229). */
    fun draw(field: Int, olderLuma: Int, newerLuma: Int, signX: Float, signY: Float): Boolean {
        if (statProgram == 0) allocate()
        LinuxGl.glBindVertexArray(vertexArray)
        pairs++
        var fast = false
        if (statPending) {
            bind(statTexture, 1, 1)
            LinuxGl.glReadPixelsFloat(0, 0, 1, 1, LinuxGl.GL_RGBA, statPixel)
            val count = maxOf(1f, statPixel[2])
            val mean = statPixel[0] / count
            val capShare = statPixel[1] / count
            fast = mean >= FAST_MEAN || capShare >= FAST_CAP_SHARE
        }
        bind(statTiles, tilesWidth, tilesHeight)
        LinuxGl.glUseProgram(statProgram)
        LinuxTide.sampler(statProgram, 0, "field", field)
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(statProgram, "cap"), CAP_X, CAP_Y)
        draw()
        bind(statTexture, 1, 1)
        LinuxGl.glUseProgram(statSumProgram)
        LinuxTide.sampler(statSumProgram, 0, "tiles", statTiles)
        draw()
        statPending = true
        if (!fast) return false
        fastPairs++
        LinuxGl.glUseProgram(poolProgram)
        for (k in 0 until 3) {
            pool(if (k == 0) olderLuma else older[k - 1], older[k], k)
            pool(if (k == 0) newerLuma else newer[k - 1], newer[k], k)
        }
        search(older[2], newer[2], 0, BLOCK, 1, RANGE_X, RANGE_Y, search[0])
        search(older[1], newer[1], search[0], BLOCK * 2, 1, 2, 2, search[1])
        search(older[0], newer[0], search[1], BLOCK * 4, SPARSE_HALF, 2, 2, search[2])
        search(olderLuma, newerLuma, search[2], BLOCK * 8, SPARSE_LUMA, 1, 1, search[3])
        LinuxGl.glReadPixelsFloat(0, 0, gridWidth, gridHeight, LinuxGl.GL_RGBA, vectors)
        for (i in vx.indices) {
            vx[i] = vectors[i * 4].toDouble()
            vy[i] = vectors[i * 4 + 1].toDouble()
            val best = vectors[i * 4 + 2].toDouble()
            val zero = vectors[i * 4 + 3].toDouble()
            weight[i] = maxOf(0.0, zero - best) / (zero + 1)
        }
        val h = TideCameraFit.fitCamera(vx, vy, px, py, weight, lumaWidth.toDouble(), lumaHeight.toDouble())
        // Column-major: q = H (px, py, 1)
        matrix[0] = h[0].toFloat(); matrix[3] = h[1].toFloat(); matrix[6] = h[2].toFloat()
        matrix[1] = h[3].toFloat(); matrix[4] = h[4].toFloat(); matrix[7] = h[5].toFloat()
        matrix[2] = h[6].toFloat(); matrix[5] = h[7].toFloat(); matrix[8] = 1f
        bind(localTexture, gridWidth, gridHeight)
        LinuxGl.glUseProgram(medianProgram)
        LinuxTide.sampler(medianProgram, 0, "motion", search[3])
        draw()
        bind(ladderTexture, motionWidth, motionHeight)
        LinuxGl.glUseProgram(ladderProgram)
        LinuxTide.sampler(ladderProgram, 0, "own", field)
        LinuxTide.sampler(ladderProgram, 1, "local", localTexture)
        LinuxTide.sampler(ladderProgram, 2, "older", olderLuma)
        LinuxTide.sampler(ladderProgram, 3, "newer", newerLuma)
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(ladderProgram, "block"), blockX / lumaWidth.toFloat(), blockY / lumaHeight.toFloat())
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(ladderProgram, "scale"), signX / lumaWidth, signY / lumaHeight)
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(ladderProgram, "sgn"), signX, signY)
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(ladderProgram, "blockPx"), blockX.toFloat(), blockY.toFloat())
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(ladderProgram, "span"), gridWidth * BLOCK * 8f, gridHeight * BLOCK * 8f)
        LinuxGl.glUniform2f(LinuxGl.glGetUniformLocation(ladderProgram, "lumaSize"), lumaWidth.toFloat(), lumaHeight.toFloat())
        LinuxGl.glUniformMatrix3fv(LinuxGl.glGetUniformLocation(ladderProgram, "camera"), matrix)
        draw()
        bind(output, motionWidth, motionHeight)
        LinuxGl.glUseProgram(medianProgram)
        LinuxTide.sampler(medianProgram, 0, "motion", ladderTexture)
        draw()
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
        return true
    }

    private fun pool(source: Int, target: Int, level: Int) {
        bind(target, levelWidth[level], levelHeight[level])
        LinuxTide.sampler(poolProgram, 0, "src", source)
        draw()
    }

    private fun search(olderLevel: Int, newerLevel: Int, base: Int, blk: Int, stride: Int, rangeX: Int, rangeY: Int, target: Int) {
        val rows = 2 * rangeY + 1
        bind(rowsTexture, gridWidth, gridHeight * rows)
        LinuxGl.glUseProgram(searchProgram)
        LinuxTide.sampler(searchProgram, 0, "older", olderLevel)
        LinuxTide.sampler(searchProgram, 1, "newer", newerLevel)
        LinuxTide.sampler(searchProgram, 2, "base", if (base != 0) base else search[3]) // unused then; never the target
        LinuxGl.glUniform1i(LinuxGl.glGetUniformLocation(searchProgram, "blk"), blk)
        LinuxGl.glUniform1i(LinuxGl.glGetUniformLocation(searchProgram, "stride"), stride)
        LinuxGl.glUniform2i(LinuxGl.glGetUniformLocation(searchProgram, "range"), rangeX, rangeY)
        LinuxGl.glUniform1i(LinuxGl.glGetUniformLocation(searchProgram, "useBase"), if (base != 0) 1 else 0)
        draw()
        bind(target, gridWidth, gridHeight)
        LinuxGl.glUseProgram(rowsProgram)
        LinuxTide.sampler(rowsProgram, 0, "rowsBest", rowsTexture)
        LinuxGl.glUniform1i(LinuxGl.glGetUniformLocation(rowsProgram, "rows"), rows)
        draw()
    }

    private fun bind(texture: Int, w: Int, h: Int) {
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, texture, 0)
        LinuxGl.glDrawBuffers(LinuxTide.DRAW_BUFFER)
        LinuxGl.glViewport(0, 0, w, h)
    }

    private fun draw() = LinuxGl.glDrawArrays(LinuxGl.GL_TRIANGLE_STRIP, 0, 4)

    private fun allocate() {
        framebuffer = LinuxGl.glGenFramebuffer()
        statTiles = texture(LinuxGl.GL_RGBA32F, tilesWidth, tilesHeight, false)
        statTexture = texture(LinuxGl.GL_RGBA32F, 1, 1, false)
        rowsTexture = texture(LinuxGl.GL_RGBA32F, gridWidth, gridHeight * (2 * RANGE_Y + 1), false)
        for (k in 0 until 3) {
            older[k] = texture(LinuxGl.GL_R16F, levelWidth[k], levelHeight[k], false)
            newer[k] = texture(LinuxGl.GL_R16F, levelWidth[k], levelHeight[k], false)
        }
        for (k in search.indices) search[k] = texture(LinuxGl.GL_RGBA32F, gridWidth, gridHeight, false)
        localTexture = texture(LinuxGl.GL_RGBA16F, gridWidth, gridHeight, true)
        ladderTexture = texture(LinuxGl.GL_RGBA16F, motionWidth, motionHeight, false)
        output = texture(LinuxGl.GL_RGBA16F, motionWidth, motionHeight, true)
        statProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.STAT)
        statSumProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.STAT_SUM)
        rowsProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.ROWS)
        poolProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.POOL)
        searchProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.SEARCH)
        ladderProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.LADDER)
        medianProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, TideShaders.MEDIAN)
    }

    override fun close() {
        for (t in intArrayOf(statTiles, rowsTexture, statTexture, older[0], older[1], older[2], newer[0], newer[1], newer[2],
                search[0], search[1], search[2], search[3], localTexture, ladderTexture, output)) if (t != 0) LinuxGl.glDeleteTexture(t)
        for (p in intArrayOf(statProgram, statSumProgram, poolProgram, searchProgram, rowsProgram, ladderProgram, medianProgram)) {
            if (p != 0) LinuxGl.glDeleteProgram(p)
        }
        if (framebuffer != 0) LinuxGl.glDeleteFramebuffer(framebuffer)
        statTexture = 0
        statProgram = 0
        framebuffer = 0
    }

    private companion object {
        fun texture(format: Int, w: Int, h: Int, linear: Boolean): Int {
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
