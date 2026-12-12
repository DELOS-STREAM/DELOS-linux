// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.desktop.nativeapi.LinuxGl

/**
 * DELOS Tide's motion source on the desktop: the stand-in for Android's driver motion estimation (`glTexEstimateMotionQCOM`,
 * Tide.java:587), which no desktop GL offers (a technical limit; docs: GRAPHICS_ARCHITECTURE.md, DELOS Tide). It is DELOS for
 * Apple's (MetalTide.swift `TideMotion`, TideShaders.metal `tideLumaPyramid` and `tideFlow`) in GLSL: a pyramidal Lucas-Kanade flow
 * at the luma size giving one vector per 8 × 8 luma px block, the Odin driver's grid, with the same arithmetic; the compute kernels
 * become fragment passes (a texel's centre is gl_FragCoord, as Apple's kernels count it). Its vectors point where a block's content was
 * in the older picture ([SIGN] reads them as Android reads its driver's), so every pass after it is Android's.
 *
 * Per picture of the pair: [pyramid] blurs the luma (3 × 3 binomial) into level 0 and halves it three times (2 × 2 means); per estimate,
 * [estimate] runs the flow from the coarsest level (a ±3 texel block match there, ±24 luma px) to level 0.
 */
internal class LinuxTideMotion(val width: Int, val height: Int, private val vertexArray: Int) : AutoCloseable {
    val motionWidth = width / BLOCK
    val motionHeight = height / BLOCK
    private val framebuffer = LinuxGl.glGenFramebuffer()
    private val blurProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, BLUR)
    private val levelProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, LEVEL)
    private val flowProgram = LinuxGlPrograms.program(TideShaders.FULLSCREEN, FLOW)
    private val flowCurrent = LinuxGl.glGetUniformLocation(flowProgram, "current")
    private val flowPrevious = LinuxGl.glGetUniformLocation(flowProgram, "previous")
    private val flowCoarse = LinuxGl.glGetUniformLocation(flowProgram, "coarse")
    private val flowCoarsest = LinuxGl.glGetUniformLocation(flowProgram, "coarsest")
    private val flowLevelSize = LinuxGl.glGetUniformLocation(flowProgram, "levelSize")
    // The flow per level of an estimate; level 0 goes into the caller's field
    private val levels = IntArray(LEVELS - 1) { level ->
        val w = ((width shr (level + 1)) + 7) / 8
        val h = ((height shr (level + 1)) + 7) / 8
        texture(LinuxGl.GL_RGBA16F, w, h, true)
    }
    private val unused = texture(LinuxGl.GL_RGBA16F, 1, 1, false)

    /** A luma pyramid: [LEVELS] textures, level 0 at the luma size. */
    inner class Pyramid : AutoCloseable {
        val textures = IntArray(LEVELS) { level -> texture(LinuxGl.GL_R8, width shr level, height shr level, true) }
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
        for (level in 1 until LEVELS) {
            bind(into.textures[level], width shr level, height shr level)
            sampler(levelProgram, 0, "finer", into.textures[level - 1])
            draw()
        }
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
    }

    /** The flow from [newer] back to [older] (pyramids), level 0 into [field] ([motionWidth] × [motionHeight], RGBA16F). */
    fun estimate(newer: Pyramid, older: Pyramid, field: Int) {
        LinuxGl.glBindVertexArray(vertexArray)
        LinuxGl.glUseProgram(flowProgram)
        for (level in LEVELS - 1 downTo 0) {
            val w = width shr level
            val h = height shr level
            val output = if (level == 0) field else levels[level - 1]
            bind(output, (w + 7) / 8, (h + 7) / 8)
            LinuxGl.glUniform1i(flowCoarsest, if (level == LEVELS - 1) 1 else 0)
            LinuxGl.glUniform2i(flowLevelSize, w, h)
            unit(0, flowCurrent, newer.textures[level])
            unit(1, flowPrevious, older.textures[level])
            unit(2, flowCoarse, if (level == LEVELS - 1) unused else levels[level])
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
        /** The pyramid's levels (TideMotion.levels). */
        const val LEVELS = 4
        /** The block (luma px) one vector stands for: the Odin driver's search block (TideMotion.block). */
        const val BLOCK = 8
        /** The flow's vectors point back to the older picture (MetalTide.sign): Android reads them with this orientation. */
        const val SIGN = -1f
        private val DRAW_BUFFER = intArrayOf(LinuxGl.GL_COLOR_ATTACHMENT0)

        /** The luma size: half the picture's, rounded down to whole blocks (Tide.java:1032-1033). */
        fun lumaSize(width: Int, height: Int): Pair<Int, Int> =
            maxOf(BLOCK, width / 2 / BLOCK * BLOCK) to maxOf(BLOCK, height / 2 / BLOCK * BLOCK)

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

        /** tideLumaPyramid's level 0: the luma with a 3 × 3 binomial filter (1 2 1 × 1 2 1, edges repeated). */
        const val BLUR = "#version 310 es\n" +
            "precision highp float; uniform sampler2D sharp; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy); ivec2 last=textureSize(sharp,0)-ivec2(1); float v=0.0;\n" +
            " for(int y=-1;y<=1;y++) for(int x=-1;x<=1;x++)\n" +
            "  v+=texelFetch(sharp,clamp(p+ivec2(x,y),ivec2(0),last),0).r*float((2-abs(x))*(2-abs(y)));\n" +
            " color=vec4(v/16.0,0.0,0.0,1.0); }"

        /** tideLumaPyramid's levels 1-3: each texel the mean of the 2 × 2 below it. */
        const val LEVEL = "#version 310 es\n" +
            "precision highp float; uniform sampler2D finer; out vec4 color;\n" +
            "void main(){ ivec2 p=ivec2(gl_FragCoord.xy)*2; ivec2 last=textureSize(finer,0)-ivec2(1);\n" +
            " float v=texelFetch(finer,min(p,last),0).r+texelFetch(finer,min(p+ivec2(1,0),last),0).r\n" +
            "  +texelFetch(finer,min(p+ivec2(0,1),last),0).r+texelFetch(finer,min(p+ivec2(1,1),last),0).r;\n" +
            " color=vec4(0.25*v,0.0,0.0,1.0); }"

        /**
         * tideFlow: pyramidal Lucas-Kanade on an 8-pixel grid, from [current] to [previous], inverse compositional (the current
         * picture's gradients and their matrix once per cell, then only the previous picture per iteration). RG: where the cell's
         * centre was in the previous picture, relative to now, in pixels of this level. The coarsest level starts from a bounded
         * block match (±3 texels), every finer one from twice the coarser level's or from no motion where that matches better.
         */
        const val FLOW = "#version 310 es\n" +
            "precision highp float; uniform sampler2D current; uniform sampler2D previous; uniform sampler2D coarse;\n" +
            "uniform int coarsest; uniform ivec2 levelSize; out vec4 color;\n" +
            "float prev(vec2 position){ return texture(previous,(position+0.5)/vec2(levelSize)).r; }\n" +
            "float cur(ivec2 p){ return texelFetch(current,clamp(p,ivec2(0),levelSize-ivec2(1)),0).r; }\n" +
            "ivec2 tap(ivec2 center,int i){ return clamp(center+ivec2((i&3)*2-3,(i>>2)*2-3),ivec2(0),levelSize-ivec2(1)); }\n" +
            "float cost(ivec2 center,vec2 motion){ float c=0.0; for(int i=0;i<16;i++){ ivec2 p=tap(center,i);\n" +
            "  c+=abs(cur(p)-prev(vec2(p)+motion)); } return c; }\n" +
            "void main(){ ivec2 cell=ivec2(gl_FragCoord.xy); ivec2 center=min(cell*8+ivec2(4),levelSize-ivec2(1)); vec2 motion=vec2(0.0);\n" +
            " float values[16]; for(int i=0;i<16;i++) values[i]=cur(tap(center,i));\n" +
            " if(coarsest==0){ vec2 parentPixel=(vec2(center)+0.5)*0.5-0.5;\n" +
            "  vec2 gridUv=(parentPixel/8.0)/vec2(textureSize(coarse,0)); motion=texture(coarse,gridUv).xy*2.0;\n" +
            "  if(cost(center,vec2(0.0))<cost(center,motion)) motion=vec2(0.0);\n" +
            " } else {\n" +
            "  float best=0.0; for(int i=0;i<16;i++){ ivec2 p=tap(center,i); best+=abs(values[i]-texelFetch(previous,p,0).r); }\n" +
            "  for(int y=-3;y<=3;y++) for(int x=-3;x<=3;x++){ if(best<=0.0) break; float c=0.0;\n" +
            "   for(int i=0;i<16;i++){ ivec2 q=clamp(tap(center,i)+ivec2(x,y),ivec2(0),levelSize-ivec2(1));\n" +
            "    c+=abs(values[i]-texelFetch(previous,q,0).r); if(c>=best) break; }\n" +
            "   if(c<best){ best=c; motion=vec2(x,y); } }\n" +
            " }\n" +
            " ivec2 last=levelSize-ivec2(1); vec2 gradients[16]; vec3 m=vec3(0.0);\n" +
            " for(int i=0;i<16;i++){ ivec2 p=tap(center,i);\n" +
            "  vec2 g=0.5*vec2(cur(clamp(p+ivec2(1,0),ivec2(0),last))-cur(clamp(p-ivec2(1,0),ivec2(0),last)),\n" +
            "   cur(clamp(p+ivec2(0,1),ivec2(0),last))-cur(clamp(p-ivec2(0,1),ivec2(0),last)));\n" +
            "  gradients[i]=g; m+=vec3(g.x*g.x,g.x*g.y,g.y*g.y); }\n" +
            " float determinant=m.x*m.z-m.y*m.y;\n" +
            " if(determinant>=1e-8){ for(int iteration=0;iteration<6;iteration++){ vec2 rhs=vec2(0.0);\n" +
            "  for(int i=0;i<16;i++){ ivec2 p=tap(center,i); rhs+=gradients[i]*(prev(vec2(p)+motion)-values[i]); }\n" +
            "  vec2 delta=vec2(m.z*rhs.x-m.y*rhs.y,m.x*rhs.y-m.y*rhs.x)/determinant;\n" +
            "  motion-=delta/max(1.0,length(delta)/2.0); if(dot(delta,delta)<0.0001) break; } }\n" +
            " color=vec4(motion,0.0,1.0); }"
    }
}
