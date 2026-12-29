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
import com.limelight.shell.ui.TunnelBudget
import com.limelight.shell.ui.TunnelColours
import com.limelight.shell.ui.TunnelFrame
import com.limelight.shell.ui.TunnelHost
import com.limelight.shell.ui.TunnelPicture
import com.limelight.shell.ui.TunnelScenes
import com.limelight.shell.ui.TunnelText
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
    /** Whether the player sees the window in front: a covered or minimised one is drawn seldom, whatever the computer can do. */
    private val inFront: () -> Boolean = { true },
    /** The refresh rate of the window's own screen. */
    private val refreshHz: () -> Int = { WindowPacingMode.displayRefreshHz() },
    private val nanoTime: () -> Long = System::nanoTime,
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
        fun texture(name: String, unit: Int) = LinuxGl.glUniform1i(place(name), unit)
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

    /** How many particles this computer keeps up with; kept while the app runs (TunnelRenderer.android.kt:170). */
    private val budget = TunnelBudget()
    private var lastDraw = 0L
    /** Longer from one draw to the next: a frame was left out. No shorter than [SMOOTH_NS], so a fast display alone costs no particles. */
    private var lateNs = SMOOTH_NS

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
        judge(picture, frame, first, nanoTime())
        var image: Image? = null
        val drawn = guarded(context) {
            val output = output(context, picture, width, height)
            passes(picture, frame, output.framebuffer, width, height)
            image = output.image
        }
        if (!drawn) return false
        if (first) DiagLog.i(TAG, "${picture.tunnel.name.lowercase()}: first frame after ${since(start)} ms") // l10n-ignore
        canvas.drawImage(image!!, 0f, 0f)
        return true
    }

    /** Whether this computer keeps up (TunnelRenderer.android.kt:277). The window draws the tunnel in its own frames, so their distance tells. */
    private fun judge(picture: TunnelPicture, frame: TunnelFrame, first: Boolean, now: Long) {
        if (first) {
            budget.begin()
            lastDraw = 0L
            lateNs = max(SMOOTH_NS, 1_500_000_000L / refreshHz())
        }
        if (!inFront()) {
            lastDraw = 0L
            return
        }
        val behind = lastDraw != 0L && now - lastDraw > lateNs
        lastDraw = now
        // A long wait flies at fewer pictures on purpose: they tell nothing
        if (picture.waits) return
        budget.frame(now, behind, frame.opening > 0f)
        if (budget.calm) picture.calm = true
        if (budget.held) picture.held = true
    }

    override fun release(picture: TunnelPicture) {
        if (picture.resources != null) DiagLog.i(TAG, "${picture.tunnel.name.lowercase()}: ended with " + // l10n-ignore
            if (picture.calm) "the calm scene" else if (budget.count < TunnelScenes.DUST) "fewer particles, ${budget.count}" else "all particles") // l10n-ignore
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
        val context = gpuContext()?.takeIf { output.handle == NativeVideoFrames.currentGlContext() }
        // As long as its framebuffer lives, the texture keeps its memory
        if (context == null) left += output.handle to output.framebuffer
        else guarded(context) {
            LinuxGl.glDeleteFramebuffer(output.framebuffer)
            world?.takeIf { outputs.isEmpty() && it.handle == output.handle }?.shrink()
        }
    }

    /** The scene, then its picture and the dust into [target] (TunnelRenderer.android.kt:295). */
    private fun passes(picture: TunnelPicture, frame: TunnelFrame, target: Int, width: Int, height: Int) {
        val colours = picture.colours
        val recipe = TunnelScenes.recipe(picture.tunnel)
        val w = ready(picture.tunnel)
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
        w.scene(picture.tunnel).apply {
            use()
            set("uResolution", w.width.toFloat(), w.height.toFloat())
            set("uTime", frame.time)
            set("uTravel", frame.travel)
            set("uProgress", frame.progress)
            set("uOpening", frame.opening)
            set("uPace", recipe.pace)
            set("uGain", recipe.gain * colours.gain)
            set("uCeiling", picture.ceiling)
            text(frame.text)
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
            w.dust.apply {
                use()
                texture("uScene", 0)
                texture("uDepth", 1)
                set("uSize", width.toFloat(), height.toFloat())
                set("uTime", frame.time)
                set("uTravel", (frame.travel + HyperspaceTravel.exit(frame.progress, frame.opening)) * recipe.pace)
                set("uPace", recipe.pace)
                set("uGlint", colours.glints)
                set("uProgress", frame.progress)
                set("uOpening", frame.opening)
                set("uPx", height / 1080f)
                set("uStream", recipe.streams, recipe.spread, recipe.helix, 0f)
                set("uKinds", TunnelScenes.MOTES, TunnelScenes.GLINTS, TunnelScenes.SLIVERS, 0f)
                set("uR", recipe.from, recipe.to, 1f)
                set("uMode", recipe.mode)
                set("uK", recipe.bend)
                text(frame.text)
                shades(colours)
            }
            LinuxGl.glEnable(LinuxGl.GL_BLEND)
            // Light adds up and covers nothing, also over the opening (its alpha is 0); only a glint covers what lies under it
            LinuxGl.glBlendFunc(LinuxGl.GL_ONE, LinuxGl.GL_ONE_MINUS_SRC_ALPHA)
            LinuxGl.glDrawArraysInstanced(LinuxGl.GL_TRIANGLE_STRIP, 0, 4, budget.count)
            LinuxGl.glDisable(LinuxGl.GL_BLEND)
        }
        LinuxGl.glBindVertexArray(0)
        val error = LinuxGl.glGetError()
        check(error == LinuxGl.GL_NO_ERROR) { "GL $error" }
    }

    private fun Program.text(place: TunnelText) = set("uText", place.x, place.y, place.halfWidth, place.halfHeight)

    private fun Program.shades(colours: TunnelColours) = colours.shades.run {
        set("P0", deep)
        set("P1", main)
        set("P2", accent)
        set("P3", third)
        set("PW", white)
        set("PG", glint)
    }

    private companion object {
        const val TAG = "LaunchTunnel" // l10n-ignore

        /** Frames no longer than this (40 a second) are smooth enough for every particle. */
        const val SMOOTH_NS = 25_000_000L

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
