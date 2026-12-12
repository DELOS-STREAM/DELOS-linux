// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.desktop.nativeapi.LinuxGl

/**
 * The DELOS output's shaders on the desktop's GL: Android's GLSL ES 3.10 sources (the assets in `delos/`, [TideShaders]) with
 * the version line of the desktop's GLSL, as `tools/pearl/check_glsl.py` runs them on the Mac. The rest of each source is Android's
 * byte for byte; desktop GLSL accepts its precision qualifiers and ignores them, so mediump runs in full precision here.
 */
internal object LinuxGlPrograms {
    /** Desktop GLSL 4.30 where the GL has it (Mesa, NVIDIA), else 4.10 (macOS's OpenGL, for the shader checks there). */
    fun desktopVersion(major: Int, minor: Int): String = if (major > 4 || (major == 4 && minor >= 3)) "#version 430" else "#version 410"

    /** [source] (GLSL ES, its first line the version) with [version] in place of that line. */
    fun desktop(source: String, version: String): String {
        val firstLine = source.indexOf('\n')
        val head = if (firstLine < 0) source else source.substring(0, firstLine)
        require(head.trim().startsWith("#version") && head.trim().endsWith("es")) { "not a GLSL ES source: $head" }
        return version + (if (firstLine < 0) "" else source.substring(firstLine))
    }

    /** The version line for the GL current on this thread. */
    fun currentVersion(): String = desktopVersion(LinuxGl.glGetInteger(LinuxGl.GL_MAJOR_VERSION), LinuxGl.glGetInteger(LinuxGl.GL_MINOR_VERSION))

    /** A linked program of the GLSL ES [vertex] and [fragment] in the current GL (DelosOutput.program); IllegalStateException otherwise. */
    fun program(vertex: String, fragment: String): Int {
        val version = currentVersion()
        val vs = shader(LinuxGl.GL_VERTEX_SHADER, desktop(vertex, version))
        var fs = 0
        var program = 0
        try {
            fs = shader(LinuxGl.GL_FRAGMENT_SHADER, desktop(fragment, version))
            program = LinuxGl.glCreateProgram()
            LinuxGl.glAttachShader(program, vs)
            LinuxGl.glAttachShader(program, fs)
            LinuxGl.glLinkProgram(program)
            check(LinuxGl.glGetProgram(program, LinuxGl.GL_LINK_STATUS) != 0) { "DELOS output link: " + LinuxGl.glGetProgramInfoLog(program) }
            return program
        } catch (e: RuntimeException) {
            if (program != 0) LinuxGl.glDeleteProgram(program)
            throw e
        } finally {
            LinuxGl.glDeleteShader(vs)
            if (fs != 0) LinuxGl.glDeleteShader(fs)
        }
    }

    private fun shader(type: Int, source: String): Int {
        val shader = LinuxGl.glCreateShader(type)
        LinuxGl.glShaderSource(shader, source)
        LinuxGl.glCompileShader(shader)
        if (LinuxGl.glGetShader(shader, LinuxGl.GL_COMPILE_STATUS) == 0) {
            val log = LinuxGl.glGetShaderInfoLog(shader)
            LinuxGl.glDeleteShader(shader)
            throw IllegalStateException("DELOS output shader: $log")
        }
        return shader
    }

    /** An Android asset (`app/src/main/assets/<name>`), which the desktop build carries as the class-path resource /delos/assets/<name>. */
    fun asset(name: String): String =
        checkNotNull(LinuxGlPrograms::class.java.getResourceAsStream("/delos/assets/$name")) { "missing asset $name" }
            .use { it.readBytes().toString(Charsets.UTF_8) }
}
