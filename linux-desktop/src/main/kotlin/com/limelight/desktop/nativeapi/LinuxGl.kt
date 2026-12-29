// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/**
 * The GL calls of the DELOS output's passes (DELOS Pearl, Sharpen only, DELOS Tide; native `delos_gl.cpp`) and of the launch tunnels:
 * what Android's Pearl.java, Tide.java, TideCamera.java and TunnelRenderer call on android.opengl.GLES31, with one value or array per call instead of Android's
 * array-and-offset forms. They run in the GL context current on the calling thread: the DELOS window's, inside its draw (Skiko's
 * GL, so the caller resets Skia's GL state after them), or the tests' offscreen one. An entry point the GL lacks throws
 * IllegalStateException.
 */
object LinuxGl {
    const val GL_NO_ERROR = 0
    const val GL_TEXTURE_2D = 0x0DE1
    const val GL_TEXTURE0 = 0x84C0
    const val GL_TEXTURE_MIN_FILTER = 0x2801
    const val GL_TEXTURE_MAG_FILTER = 0x2800
    const val GL_TEXTURE_WRAP_S = 0x2802
    const val GL_TEXTURE_WRAP_T = 0x2803
    const val GL_TEXTURE_MAX_LEVEL = 0x813D
    const val GL_TEXTURE_BASE_LEVEL = 0x813C
    const val GL_TEXTURE_INTERNAL_FORMAT = 0x1003
    const val GL_LINEAR = 0x2601
    const val GL_NEAREST = 0x2600
    const val GL_NEAREST_MIPMAP_NEAREST = 0x2700
    const val GL_LINEAR_MIPMAP_LINEAR = 0x2703
    const val GL_CLAMP_TO_EDGE = 0x812F
    const val GL_RGBA = 0x1908
    const val GL_RED = 0x1903
    const val GL_RG = 0x8227
    const val GL_RGBA8 = 0x8058
    const val GL_RGB10_A2 = 0x8059
    const val GL_RGBA16F = 0x881A
    const val GL_RGBA32F = 0x8814
    const val GL_R16F = 0x822D
    const val GL_R8 = 0x8229
    const val GL_RG16F = 0x822F
    const val GL_UNSIGNED_BYTE = 0x1401
    const val GL_HALF_FLOAT = 0x140B
    const val GL_FLOAT = 0x1406
    const val GL_UNSIGNED_INT_2_10_10_10_REV = 0x8368
    const val GL_FRAMEBUFFER = 0x8D40
    const val GL_COLOR_ATTACHMENT0 = 0x8CE0
    const val GL_FRAMEBUFFER_COMPLETE = 0x8CD5
    const val GL_TRIANGLES = 0x0004
    const val GL_TRIANGLE_STRIP = 0x0005
    const val GL_ONE = 1
    const val GL_ONE_MINUS_SRC_ALPHA = 0x0303
    const val GL_BLEND = 0x0BE2
    const val GL_SCISSOR_TEST = 0x0C11
    const val GL_STENCIL_TEST = 0x0B90
    const val GL_DEPTH_TEST = 0x0B71
    const val GL_CULL_FACE = 0x0B44
    const val GL_DITHER = 0x0BD0
    const val GL_FRAMEBUFFER_SRGB = 0x8DB9
    const val GL_MULTISAMPLE = 0x809D
    const val GL_VERTEX_SHADER = 0x8B31
    const val GL_FRAGMENT_SHADER = 0x8B30
    const val GL_COMPILE_STATUS = 0x8B81
    const val GL_LINK_STATUS = 0x8B82
    const val GL_MAJOR_VERSION = 0x821B
    const val GL_MINOR_VERSION = 0x821C
    const val GL_MAX_TEXTURE_SIZE = 0x0D33
    const val GL_VERSION = 0x1F02
    const val GL_RENDERER = 0x1F01
    const val GL_SHADING_LANGUAGE_VERSION = 0x8B8C
    const val GL_TIME_ELAPSED = 0x88BF
    const val GL_PIXEL_UNPACK_BUFFER = 0x88EC
    const val GL_PIXEL_PACK_BUFFER = 0x88EB

    external fun glGetInteger(name: Int): Int
    external fun glGetString(name: Int): String?
    external fun hasExtension(name: String): Boolean
    external fun glGetError(): Int
    external fun glCreateShader(type: Int): Int
    external fun glShaderSource(shader: Int, source: String)
    external fun glCompileShader(shader: Int)
    external fun glGetShader(shader: Int, name: Int): Int
    external fun glGetShaderInfoLog(shader: Int): String?
    external fun glDeleteShader(shader: Int)
    external fun glCreateProgram(): Int
    external fun glAttachShader(program: Int, shader: Int)
    external fun glLinkProgram(program: Int)
    external fun glGetProgram(program: Int, name: Int): Int
    external fun glGetProgramInfoLog(program: Int): String?
    external fun glDeleteProgram(program: Int)
    external fun glUseProgram(program: Int)
    external fun glGetUniformLocation(program: Int, name: String): Int
    external fun glUniform1i(location: Int, x: Int)
    external fun glUniform2i(location: Int, x: Int, y: Int)
    external fun glUniform1f(location: Int, x: Float)
    external fun glUniform2f(location: Int, x: Float, y: Float)
    external fun glUniform3f(location: Int, x: Float, y: Float, z: Float)
    external fun glUniform4f(location: Int, x: Float, y: Float, z: Float, w: Float)
    external fun glUniform1fv(location: Int, count: Int, values: FloatArray)
    external fun glUniformMatrix3fv(location: Int, values: FloatArray)
    external fun glGenTexture(): Int
    external fun glDeleteTexture(texture: Int)
    external fun glBindTexture(target: Int, texture: Int)
    external fun glActiveTexture(unit: Int)
    external fun glTexParameteri(target: Int, name: Int, value: Int)
    /** Allocates [level] without pixels. */
    external fun glTexImage2D(target: Int, level: Int, internalFormat: Int, width: Int, height: Int, format: Int, type: Int)
    external fun glTexSubImage2DFloat(target: Int, level: Int, x: Int, y: Int, width: Int, height: Int, format: Int, pixels: FloatArray)
    external fun glTexStorage2D(target: Int, levels: Int, internalFormat: Int, width: Int, height: Int)
    external fun glGetTexLevelParameteri(target: Int, level: Int, name: Int): Int
    external fun glGenFramebuffer(): Int
    external fun glDeleteFramebuffer(framebuffer: Int)
    external fun glBindFramebuffer(target: Int, framebuffer: Int)
    external fun glFramebufferTexture2D(target: Int, attachment: Int, textureTarget: Int, texture: Int, level: Int)
    external fun glCheckFramebufferStatus(target: Int): Int
    external fun glDrawBuffers(buffers: IntArray)
    external fun glGenVertexArray(): Int
    external fun glBindVertexArray(array: Int)
    external fun glDeleteVertexArray(array: Int)
    external fun glBindSampler(unit: Int, sampler: Int)
    external fun glBindBuffer(target: Int, buffer: Int)
    external fun glViewport(x: Int, y: Int, width: Int, height: Int)
    external fun glDrawArrays(mode: Int, first: Int, count: Int)
    external fun glDrawArraysInstanced(mode: Int, first: Int, count: Int, instances: Int)
    external fun glGenerateMipmap(target: Int)
    external fun glBlendFunc(source: Int, destination: Int)
    external fun glEnable(capability: Int)
    external fun glDisable(capability: Int)
    external fun glColorMask(red: Boolean, green: Boolean, blue: Boolean, alpha: Boolean)
    external fun glFlush()
    external fun glFinish()
    /** Level 0 of [source] into level 0 of [target], [width] × [height] from the origin. */
    external fun glCopyImageSubData(source: Int, sourceTarget: Int, target: Int, targetTarget: Int, width: Int, height: Int)
    external fun glReadPixelsFloat(x: Int, y: Int, width: Int, height: Int, format: Int, out: FloatArray)
    external fun glReadPixelsBytes(x: Int, y: Int, width: Int, height: Int, format: Int, out: ByteArray)
    external fun glGenQuery(): Int
    external fun glDeleteQuery(query: Int)
    external fun glBeginQuery(target: Int, query: Int)
    external fun glEndQuery(target: Int)
    external fun glQueryCounter(query: Int)
    /** The GPU's clock now (GL_TIMESTAMP, ns): [glQueryCounter]'s results are in it; 0 where it cannot be read. */
    external fun glTimestamp(): Long
    external fun glQueryResultAvailable(query: Int): Boolean
    external fun glQueryResult(query: Int): Long
}
