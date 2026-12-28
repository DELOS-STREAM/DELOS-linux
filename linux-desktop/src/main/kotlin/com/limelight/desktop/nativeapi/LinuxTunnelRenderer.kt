// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.limelight.binding.video.LinuxGlPrograms
import com.limelight.diag.DiagLog
import com.limelight.shell.ui.HyperspaceConfig
import com.limelight.shell.ui.HyperspaceTravel
import com.limelight.shell.ui.LaunchTunnel
import com.limelight.shell.ui.TunnelColours
import com.limelight.shell.ui.TunnelFrame
import com.limelight.shell.ui.TunnelHost
import com.limelight.shell.ui.TunnelPicture
import com.limelight.shell.ui.TunnelScenes
import org.jetbrains.skia.BackendTexture
import org.jetbrains.skia.Canvas as SkiaCanvas
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.Image
import org.jetbrains.skia.SurfaceOrigin
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Android's launch tunnels in the DELOS window (TunnelRenderer.android.kt, the shaders shared as [TunnelScenes]): the scene at
 * [HyperspaceConfig.RENDER_SCALE] of the resolution into a picture and a depth, then that picture and the dust over it at the full one,
 * with the exit's opening left transparent. The passes run at once in the window's own GL context, before Skia flushes the frame, as
 * [DelosOutputPass]'s do; Skia then draws the result like any image. What follows from that: there is no context of its own to give up, and
 * a tunnel compiles ahead in a draw of the window ([Ahead]). All but [prepare] on the drawing thread.
 */
internal class LinuxTunnelRenderer(
    private val gpuContext: () -> DirectContext? = SkikoGlContext::current,
    private val hdrMayOpen: () -> Boolean = { false },
) : TunnelHost {
    private class Program(vertex: String, fragment: String) {
        val id: Int = LinuxGlPrograms.program(vertex, fragment)
        private val places = HashMap<String, Int>()

        fun use() = LinuxGl.glUseProgram(id)
        private fun place(name: String) = places.getOrPut(name) { LinuxGl.glGetUniformLocation(id, name) }
        fun set(name: String, x: Float) = LinuxGl.glUniform1f(place(name), x)
        fun set(name: String, x: Float, y: Float) = LinuxGl.glUniform2f(place(name), x, y)
        fun set(name: String, x: Float, y: Float, z: Float) = LinuxGl.glUniform3f(place(name), x, y, z)
        fun set(name: String, x: Float, y: Float, z: Float, w: Float) = LinuxGl.glUniform4f(place(name), x, y, z, w)
        fun set(name: String, c: Color) = set(name, c.red, c.green, c.blue)
        fun set(name: String, c: FloatArray) = set(name, c[0], c[1], c[2])
        fun texture(name: String, unit: Int) = LinuxGl.glUniform1i(place(name), unit)
    }

    /**
     * The dust of a tunnel (TunnelRenderer.android.kt:122, the same numbers): how many particles, in how many streams (0: everywhere) of which
     * [spread] and [helix] per depth, how far from the middle they fly ([from] to [to] of the wall), the shares of motes, glints, slivers and
     * squares (the rest: fine points), and the mapping of `place()` they go through ([mode], [bend]).
     */
    private class Dust(val count: Int, val streams: Float, val spread: Float, val helix: Float, val from: Float, val to: Float,
                       val mote: Float, val glint: Float, val sliver: Float, val square: Float, val mode: Float, val bend: Float = 0f)

    private fun dust(tunnel: LaunchTunnel) = when (tunnel) {
        LaunchTunnel.CLASSIC -> Dust(4250, 0f, .55f, 0f, .40f, .99f, .30f, .05f, .03f, 0f, 5f)
        LaunchTunnel.GATES -> Dust(3750, 3f, .9f, .10f, .45f, 1.35f, .34f, .07f, .04f, 0f, 1f)
        LaunchTunnel.HONEYCOMB -> Dust(3750, 0f, 1f, 0f, .45f, 1f, .34f, .05f, .06f, 0f, 0f, bend = .15f)
        LaunchTunnel.COASTER -> Dust(4250, 0f, .6f, 0f, .20f, .85f, .28f, .05f, 0f, 0f, 4f)
        LaunchTunnel.EQUALIZER -> Dust(3250, 0f, 1f, 0f, .30f, 1.15f, .22f, .04f, 0f, .34f, 3f)
        LaunchTunnel.SPIRAL -> Dust(4250, 0f, 1f, 0f, .55f, 1f, .34f, .07f, .03f, 0f, 7f, bend = .17f)
    }

    /** All that every start shares in the GL context [handle]. */
    private class World(val handle: Long) {
        val scenes = HashMap<LaunchTunnel, Program>()
        val copy by lazy { Program(TunnelScenes.FULL_VERTEX, TunnelScenes.COPY_FRAGMENT) }
        val dust by lazy { Program(TunnelScenes.DUST_VERTEX, TunnelScenes.DUST_FRAGMENT) }
        val array = LinuxGl.glGenVertexArray()
        /** The scene's picture and its depth. */
        val textures = IntArray(2) { LinuxGl.glGenTexture() }
        val target = LinuxGl.glGenFramebuffer()
        var width = 0
        var height = 0

        fun scene(tunnel: LaunchTunnel) = scenes.getOrPut(tunnel) { Program(TunnelScenes.FULL_VERTEX, TunnelScenes.fragment(tunnel)) }

        fun size(w: Int, h: Int) {
            if (w == width && h == height) return
            width = w
            height = h
            for ((i, texture) in textures.withIndex())
                allocate(texture, w, h, if (i == 0) LinuxGl.GL_LINEAR_MIPMAP_LINEAR else LinuxGl.GL_NEAREST, if (i == 0) LinuxGl.GL_LINEAR else LinuxGl.GL_NEAREST)
            LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, target)
            for ((i, texture) in textures.withIndex())
                LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0 + i, LinuxGl.GL_TEXTURE_2D, texture, 0)
            LinuxGl.glDrawBuffers(intArrayOf(LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_COLOR_ATTACHMENT0 + 1))
            check(LinuxGl.glCheckFramebufferStatus(LinuxGl.GL_FRAMEBUFFER) == LinuxGl.GL_FRAMEBUFFER_COMPLETE) { "the tunnel's framebuffer" }
        }

        /** The textures of a size go once no start needs them; the programs stay for the next one. */
        fun shrink() {
            if (width == 0) return
            width = 0
            height = 0
            for (texture in textures) allocate(texture, 1, 1, LinuxGl.GL_NEAREST, LinuxGl.GL_NEAREST)
        }
    }

    /** A start's own picture: a texture a Skia image owns, and the framebuffer that draws into it. */
    private class Output(val handle: Long, val context: DirectContext, val texture: Int, val framebuffer: Int, val image: Image, val width: Int, val height: Int)

    private var world: World? = null
    private val outputs = HashSet<Output>()
    /** Framebuffers of the closed ones, deleted at the next draw in their context. */
    private val left = ArrayList<Pair<Long, Int>>()

    /** What this computer could not make ready: tried again only by a start itself, not whenever the shell comes back. */
    private val broken = HashSet<LaunchTunnel>()

    /** The tunnel to compile while nothing else happens; [Ahead] draws once for it. */
    private var ahead by mutableStateOf<LaunchTunnel?>(null)

    override fun classicOnly(): Boolean = hdrMayOpen()

    override fun prepare(tunnel: LaunchTunnel) { ahead = tunnel }

    /** Part of the window's content: compiles the tunnel [prepare] asked for in a draw of its own, where the window's GL is current. */
    @Composable
    fun Ahead() {
        val tunnel = ahead ?: return
        Canvas(Modifier.size(1.dp)) {
            if (tunnel in broken) return@Canvas
            if (tunnel !in (world?.scenes ?: emptyMap()) || world?.handle != NativeVideoFrames.currentGlContext()) {
                val context = gpuContext() ?: return@Canvas
                val start = System.nanoTime()
                if (guarded(context) { ready(tunnel) }) DiagLog.i(TAG, "${tunnel.name.lowercase()}: ready ahead in ${since(start)} ms") // l10n-ignore
                else broken += tunnel
            }
        }
    }

    override fun draw(canvas: SkiaCanvas, picture: TunnelPicture, frame: TunnelFrame, width: Int, height: Int): Boolean {
        val context = gpuContext() ?: return false
        val first = picture.resources == null
        val start = System.nanoTime()
        var image: Image? = null
        val drawn = guarded(context) {
            val output = output(context, picture, width, height)
            passes(picture.tunnel, picture.colours, frame, output.framebuffer, width, height)
            image = output.image
        }
        if (!drawn) return false
        if (first) DiagLog.i(TAG, "${picture.tunnel.name.lowercase()}: first frame after ${since(start)} ms") // l10n-ignore
        canvas.drawImage(image!!, 0f, 0f)
        return true
    }

    override fun release(picture: TunnelPicture) {
        (picture.resources as Output?)?.let(::close)
        picture.resources = null
    }

    private fun since(start: Long) = (System.nanoTime() - start) / 1_000_000

    /** Runs [work] in the window's GL, whose state Skia must not trust afterwards; false when it failed: the classic scene takes over. */
    private fun guarded(context: DirectContext, work: () -> Unit): Boolean = try {
        work()
        true
    } catch (e: RuntimeException) {
        DiagLog.w(TAG, "no tunnel: ${e.message}") // l10n-ignore
        false
    } finally {
        context.resetGLAll()
    }

    private fun ready(tunnel: LaunchTunnel): World {
        val handle = NativeVideoFrames.currentGlContext()
        clearErrors()
        // A context that is gone took everything of it along
        val w = world?.takeIf { it.handle == handle } ?: World(handle).also { world = it }
        w.scene(tunnel)
        w.copy
        w.dust
        left.removeAll { (of, framebuffer) -> (of == handle).also { if (it) LinuxGl.glDeleteFramebuffer(framebuffer) } }
        return w
    }

    private fun clearErrors() = repeat(8) { if (LinuxGl.glGetError() == LinuxGl.GL_NO_ERROR) return }

    private fun output(context: DirectContext, picture: TunnelPicture, width: Int, height: Int): Output {
        val handle = NativeVideoFrames.currentGlContext()
        (picture.resources as Output?)?.let { if (it.handle == handle && it.context === context && it.width == width && it.height == height) return it else close(it) }
        picture.resources = null
        val texture = LinuxGl.glGenTexture()
        allocate(texture, width, height, LinuxGl.GL_LINEAR, LinuxGl.GL_LINEAR)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAX_LEVEL, 0)
        val framebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, texture, 0)
        check(LinuxGl.glCheckFramebufferStatus(LinuxGl.GL_FRAMEBUFFER) == LinuxGl.GL_FRAMEBUFFER_COMPLETE) { "the picture's framebuffer" }
        context.resetGLAll()
        // GL's first row is the lowest one
        val image = BackendTexture.makeGL(width = width, height = height, isMipmapped = false, textureId = texture, textureTarget = LinuxGl.GL_TEXTURE_2D,
            textureFormat = LinuxGl.GL_RGBA8).use { Image.adoptTextureFrom(context, it, SurfaceOrigin.BOTTOM_LEFT, ColorType.RGBA_8888) }
        return Output(handle, context, texture, framebuffer, image, width, height).also { outputs += it; picture.resources = it }
    }

    private fun close(output: Output) {
        if (!outputs.remove(output)) return
        // The image takes its texture along
        output.image.close()
        left += output.handle to output.framebuffer
        val w = world ?: return
        if (outputs.isEmpty() && w.handle == NativeVideoFrames.currentGlContext()) gpuContext()?.let { context -> guarded(context) { w.shrink() } }
    }

    /** The scene, then its picture and the dust into [target] (TunnelRenderer.android.kt:260). */
    internal fun passes(tunnel: LaunchTunnel, colours: TunnelColours, frame: TunnelFrame, target: Int, width: Int, height: Int) {
        val w = ready(tunnel)
        // Skia's state that the passes must not inherit (LinuxDelosOutput.prepareState)
        for (capability in intArrayOf(LinuxGl.GL_SCISSOR_TEST, LinuxGl.GL_BLEND, LinuxGl.GL_STENCIL_TEST, LinuxGl.GL_DEPTH_TEST, LinuxGl.GL_CULL_FACE,
            LinuxGl.GL_FRAMEBUFFER_SRGB, LinuxGl.GL_DITHER)) LinuxGl.glDisable(capability)
        LinuxGl.glColorMask(true, true, true, true)
        LinuxGl.glBindSampler(0, 0)
        LinuxGl.glBindSampler(1, 0)
        LinuxGl.glBindVertexArray(w.array)
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
        val sceneWidth = max(480, (width * HyperspaceConfig.RENDER_SCALE).roundToInt())
        w.size(sceneWidth, max(1, (sceneWidth.toFloat() * height / width).roundToInt()))
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, w.target)
        LinuxGl.glViewport(0, 0, w.width, w.height)
        w.scene(tunnel).apply {
            use()
            set("uResolution", w.width.toFloat(), w.height.toFloat())
            set("uTime", frame.time)
            set("uTravel", frame.travel)
            set("uProgress", frame.progress)
            set("uOpening", frame.opening)
            set("uGround", colours.ground)
            set("uAccent", colours.accentLight)
            set("uBody", colours.bodyLight)
            set("uDeep", colours.deepLight)
            shades(colours)
        }
        LinuxGl.glDrawArrays(LinuxGl.GL_TRIANGLES, 0, 3)

        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, target)
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0 + 1)
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, w.textures[1])
        LinuxGl.glActiveTexture(LinuxGl.GL_TEXTURE0)
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, w.textures[0])
        // The dust reads the light around it from the small levels
        LinuxGl.glGenerateMipmap(LinuxGl.GL_TEXTURE_2D)
        LinuxGl.glViewport(0, 0, width, height)
        w.copy.apply {
            use()
            texture("uPicture", 0)
            set("uSize", width.toFloat(), height.toFloat())
        }
        LinuxGl.glDrawArrays(LinuxGl.GL_TRIANGLES, 0, 3)
        if (frame.opening < 1f) {
            val dust = dust(tunnel)
            w.dust.apply {
                use()
                texture("uScene", 0)
                texture("uDepth", 1)
                set("uSize", width.toFloat(), height.toFloat())
                set("uTime", frame.time)
                set("uTravel", frame.travel + HyperspaceTravel.exit(frame.progress, frame.opening))
                set("uProgress", frame.progress)
                set("uOpening", frame.opening)
                set("uPx", height / 1080f)
                set("uStream", dust.streams, dust.spread, dust.helix, 0f)
                set("uKinds", dust.mote, dust.glint, dust.sliver, dust.square)
                set("uR", dust.from, dust.to, 1f)
                set("uMode", dust.mode)
                set("uK", dust.bend)
                shades(colours)
            }
            LinuxGl.glEnable(LinuxGl.GL_BLEND)
            // Light alone: it adds up and covers nothing, also over the opening
            LinuxGl.glBlendFunc(LinuxGl.GL_ONE, LinuxGl.GL_ONE)
            LinuxGl.glDrawArraysInstanced(LinuxGl.GL_TRIANGLE_STRIP, 0, 4, dust.count)
            LinuxGl.glDisable(LinuxGl.GL_BLEND)
        }
        LinuxGl.glBindVertexArray(0)
        val error = LinuxGl.glGetError()
        check(error == LinuxGl.GL_NO_ERROR) { "GL $error" }
    }

    private fun Program.shades(colours: TunnelColours) = colours.shades.run {
        set("P0", deep)
        set("P1", main)
        set("P2", accent)
        set("P3", third)
        set("PW", white)
    }

    private companion object {
        const val TAG = "LaunchTunnel" // l10n-ignore

        fun allocate(texture: Int, width: Int, height: Int, min: Int, mag: Int) {
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, texture)
            LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA8, width, height, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_BYTE)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MIN_FILTER, min)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAG_FILTER, mag)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_S, LinuxGl.GL_CLAMP_TO_EDGE)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_T, LinuxGl.GL_CLAMP_TO_EDGE)
        }
    }
}
