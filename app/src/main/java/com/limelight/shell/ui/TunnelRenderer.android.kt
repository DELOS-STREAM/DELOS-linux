package com.limelight.shell.ui

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.view.Surface
import androidx.compose.ui.graphics.Color
import com.limelight.shell.platform.Log
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.roundToInt

/** Told about every frame on the renderer's thread; the debug benchmark's. */
internal interface TunnelProbe {
    fun begin()
    fun end()
    fun presented()
}

/**
 * Draws the launch tunnels ([TunnelScenes]) with OpenGL ES 3 on a thread and in a context of its own, shared by the shell's window and the
 * stream's: what one of them made ready is ready for the other. The scene at [HyperspaceConfig.RENDER_SCALE] of the resolution into a
 * picture and a depth, then that picture and the dust over it at the full one, with the exit's opening left transparent.
 *
 * Compiling takes a while the first time, so it never happens in a frame of a window: [prepare] does it ahead, and an [Output] that is not
 * ready yet simply has no picture. The context goes some seconds after the last use.
 */
internal object TunnelRenderer {
    private const val TAG = "LaunchTunnel"
    private const val REST_MS = 5_000L

    /** A window's picture of one start: a queue of frames that a TextureView shows. */
    class Output internal constructor(val tunnel: LaunchTunnel, val colours: TunnelColours, width: Int, height: Int, internal val ceiling: Float, internal val judged: Boolean) {
        val texture = SurfaceTexture(false).apply { setDefaultBufferSize(width, height) }
        internal val surface = Surface(texture)
        internal var egl: EGLSurface = EGL14.EGL_NO_SURFACE
        internal var failed = false
        private val latest = AtomicReference<TunnelFrame?>()
        private val posted = AtomicBoolean()
        /** A frame was left out: the thread did not get to it before the next one was due. */
        internal val missed = AtomicBoolean()
        private val released = AtomicBoolean()
        private var drawn = false
        private val opened = System.nanoTime()

        /** The first frame is there; on the main thread. */
        @Volatile var onReady: (() -> Unit)? = null

        /** No frame comes any more; on the main thread. */
        @Volatile var onFailed: (() -> Unit)? = null

        /** This device cannot hold a tunnel ([TunnelBudget.calm]); once, on the main thread. Frames still come. */
        @Volatile var onCalm: (() -> Unit)? = null
        internal var calm = false

        /** The device was judged and holds the tunnel ([TunnelBudget.held]); once, on the main thread. */
        @Volatile var onHeld: (() -> Unit)? = null
        internal var held = false

        /** Shows [frame] as soon as the thread gets to it; one it did not get to in time is left out. */
        fun draw(frame: TunnelFrame) {
            if (released.get()) return
            latest.set(frame)
            if (!posted.compareAndSet(false, true)) missed.set(true) else handler.post {
                posted.set(false)
                val now = latest.getAndSet(null)
                if (now != null && !released.get() && !failed && guarded(this) { drawInto(this, now) } && !drawn) {
                    drawn = true
                    Log.i(TAG, "${tunnel.name.lowercase()}: first frame after ${since(opened)} ms")
                    main.post { onReady?.invoke() }
                }
            }
        }

        /** Frees the picture; its view is gone or shows it no more. */
        fun release() {
            if (!released.compareAndSet(false, true)) return
            onReady = null
            onFailed = null
            onCalm = null
            onHeld = null
            handler.post {
                if (drawn) Log.i(TAG, "${tunnel.name.lowercase()}: ended with ${if (calm) "the calm scene" else if (budget.count < TunnelScenes.DUST) "fewer particles, ${budget.count}" else "all particles"}")
                close(this)
                surface.release()
                texture.release()
            }
        }
    }

    private class Program(vertex: String, fragment: String) {
        val id: Int = GLES30.glCreateProgram()
        private val places = HashMap<String, Int>()

        init {
            val shaders = listOf(GLES30.GL_VERTEX_SHADER to vertex, GLES30.GL_FRAGMENT_SHADER to fragment).map { (type, source) ->
                GLES30.glCreateShader(type).also { GLES30.glShaderSource(it, source); GLES30.glCompileShader(it); GLES30.glAttachShader(id, it) }
            }
            GLES30.glLinkProgram(id)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0)
            val why = if (ok[0] != 0) null else shaders.joinToString(" ") { GLES30.glGetShaderInfoLog(it) } + GLES30.glGetProgramInfoLog(id)
            shaders.forEach(GLES30::glDeleteShader)
            check(why == null) { "a tunnel's program: $why" }
        }

        fun use() = GLES30.glUseProgram(id)
        private fun place(name: String) = places.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }
        fun set(name: String, x: Float) = GLES30.glUniform1f(place(name), x)
        fun set(name: String, x: Float, y: Float) = GLES30.glUniform2f(place(name), x, y)
        fun set(name: String, x: Float, y: Float, z: Float) = GLES30.glUniform3f(place(name), x, y, z)
        fun set(name: String, x: Float, y: Float, z: Float, w: Float) = GLES30.glUniform4f(place(name), x, y, z, w)
        fun set(name: String, c: Color) = set(name, c.red, c.green, c.blue)
        fun set(name: String, c: FloatArray) = set(name, c[0], c[1], c[2])
        fun texture(name: String, unit: Int) = GLES30.glUniform1i(place(name), unit)
    }

    /** All that lives in the context. */
    private class World(val display: EGLDisplay, val context: EGLContext, val config: EGLConfig, val rest: EGLSurface) {
        val scenes = HashMap<LaunchTunnel, Program>()
        val copy by lazy { Program(TunnelScenes.FULL_VERTEX, TunnelScenes.COPY_FRAGMENT) }
        val dust by lazy { Program(TunnelScenes.DUST_VERTEX, TunnelScenes.DUST_FRAGMENT) }
        /** The scene's picture and its depth. */
        val textures = IntArray(2).also { GLES30.glGenTextures(2, it, 0) }
        val target = IntArray(1).also { GLES30.glGenFramebuffers(1, it, 0) }
        var width = 0
        var height = 0

        fun scene(tunnel: LaunchTunnel) = scenes.getOrPut(tunnel) { Program(TunnelScenes.FULL_VERTEX, TunnelScenes.fragment(tunnel)) }

        fun size(w: Int, h: Int) {
            if (w == width && h == height) return
            width = w
            height = h
            for ((i, texture) in textures.withIndex()) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
                GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, if (i == 0) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_NEAREST)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, if (i == 0) GLES30.GL_LINEAR else GLES30.GL_NEAREST)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target[0])
            for ((i, texture) in textures.withIndex())
                GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0 + i, GLES30.GL_TEXTURE_2D, texture, 0)
            GLES30.glDrawBuffers(2, intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1), 0)
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val handler by lazy { Handler(HandlerThread(TAG, Process.THREAD_PRIORITY_DISPLAY).apply { start() }.looper) }

    // Only on the thread
    private var world: World? = null
    private val outputs = HashSet<Output>()
    /** What this device could not make ready: tried again only by a start itself, not whenever the shell comes back. */
    private val broken = HashSet<LaunchTunnel>()

    /** How many particles this device keeps up with; kept while the app runs. */
    private val budget = TunnelBudget()
    val dust get() = budget.count

    /** Set by the debug tools: every particle, however long a frame takes. */
    @Volatile var wholeDust = false

    /** Set by the debug benchmark. */
    @Volatile var probe: TunnelProbe? = null

    /** Makes [tunnel] ready ahead of a start. */
    fun prepare(tunnel: LaunchTunnel) {
        handler.post {
            if (tunnel in broken) return@post
            // The end the last use planned would take this one away again
            handler.removeCallbacks(end)
            // Beside the interface, not against it: compiling keeps a core busy
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val start = System.nanoTime()
            if (guarded(null) { ready(tunnel) }) Log.i(TAG, "${tunnel.name.lowercase()}: ready ahead in ${since(start)} ms") else broken += tunnel
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        }
    }

    /** The shell left the screen: without a tunnel running, its context goes. */
    fun rest() {
        handler.removeCallbacks(end)
        handler.postDelayed(end, REST_MS)
    }

    /** [ceiling]: the brightest the scene may be behind the information ([TunnelText.ceiling]); [judged]: whether a device that is too slow is told ([Output.onCalm]). */
    fun open(tunnel: LaunchTunnel, colours: TunnelColours, width: Int, height: Int, ceiling: Float, judged: Boolean = false): Output =
        Output(tunnel, colours, max(1, width), max(1, height), ceiling, judged)

    private fun since(start: Long) = (System.nanoTime() - start) / 1_000_000

    private val end = Runnable { if (outputs.isEmpty()) destroy() }

    /** Runs [work]; false when it failed: the tunnel is then left out ([Output] stays without a picture) and the next start tries again. */
    private fun guarded(output: Output?, work: () -> Unit): Boolean = try {
        work()
        true
    } catch (e: RuntimeException) {
        Log.w(TAG, "no tunnel: ${e.message}")
        if (output != null) {
            output.failed = true
            main.post { output.onFailed?.invoke() }
        }
        destroy()
        false
    }

    private fun ready(tunnel: LaunchTunnel): World = (world ?: create().also { world = it }).also { it.scene(tunnel); it.copy; it.dust }

    private fun create(): World {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) { "EGL ${EGL14.eglGetError()}" }
        val configs = arrayOfNulls<EGLConfig>(1)
        EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE), 0, configs, 0, 1, IntArray(1), 0)
        val config = checkNotNull(configs[0]) { "no EGL config" }
        val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "no context, EGL ${EGL14.eglGetError()}" }
        val rest = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        if (!EGL14.eglMakeCurrent(display, rest, rest, context)) {
            val error = EGL14.eglGetError()
            EGL14.eglDestroySurface(display, rest)
            EGL14.eglDestroyContext(display, context)
            error("not current, EGL $error")
        }
        return World(display, context, config, rest)
    }

    private fun destroy() {
        val gone = world ?: return
        world = null
        for (output in outputs) EGL14.eglDestroySurface(gone.display, output.egl).also { output.egl = EGL14.EGL_NO_SURFACE }
        outputs.clear()
        // The programs and textures go with their context
        EGL14.eglMakeCurrent(gone.display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(gone.display, gone.rest)
        EGL14.eglDestroyContext(gone.display, gone.context)
    }

    private fun close(output: Output) {
        val w = world
        if (outputs.remove(output) && w != null) {
            EGL14.eglMakeCurrent(w.display, w.rest, w.rest, w.context)
            EGL14.eglDestroySurface(w.display, output.egl)
            output.egl = EGL14.EGL_NO_SURFACE
        }
        rest()
    }

    private fun drawInto(output: Output, frame: TunnelFrame) {
        val w = ready(output.tunnel)
        if (output.egl == EGL14.EGL_NO_SURFACE) {
            output.egl = EGL14.eglCreateWindowSurface(w.display, w.config, output.surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(output.egl != EGL14.EGL_NO_SURFACE) { "no surface, EGL ${EGL14.eglGetError()}" }
            outputs += output
            budget.begin()
        }
        check(EGL14.eglMakeCurrent(w.display, output.egl, output.egl, w.context)) { "not current, EGL ${EGL14.eglGetError()}" }
        // The windows' own frames set the pace: waiting here would hold up the other one
        EGL14.eglSwapInterval(w.display, 0)
        val size = IntArray(2)
        EGL14.eglQuerySurface(w.display, output.egl, EGL14.EGL_WIDTH, size, 0)
        EGL14.eglQuerySurface(w.display, output.egl, EGL14.EGL_HEIGHT, size, 1)
        budget.frame(System.nanoTime(), output.missed.getAndSet(false), frame.opening > 0f)
        if (budget.calm && output.judged && !output.calm) {
            output.calm = true
            main.post { output.onCalm?.invoke() }
        }
        if (budget.held && output.judged && !output.held) {
            output.held = true
            main.post { output.onHeld?.invoke() }
        }
        val probe = probe
        probe?.begin()
        draw(w, output, frame, size[0], size[1])
        probe?.end()
        // The view is gone already: the next frame does not come
        if (!EGL14.eglSwapBuffers(w.display, output.egl)) check(EGL14.eglGetError() != EGL14.EGL_CONTEXT_LOST) { "context lost" }
        probe?.presented()
    }

    private fun draw(w: World, output: Output, frame: TunnelFrame, width: Int, height: Int) {
        val sceneWidth = max(480, (width * HyperspaceConfig.RENDER_SCALE).roundToInt())
        w.size(sceneWidth, (sceneWidth.toFloat() * height / width).roundToInt())
        val colours = output.colours
        val recipe = TunnelScenes.recipe(output.tunnel)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, w.target[0])
        GLES30.glViewport(0, 0, w.width, w.height)
        w.scene(output.tunnel).apply {
            use()
            set("uResolution", w.width.toFloat(), w.height.toFloat())
            set("uTime", frame.time)
            set("uTravel", frame.travel)
            set("uProgress", frame.progress)
            set("uOpening", frame.opening)
            set("uPace", recipe.pace)
            set("uGain", recipe.gain * colours.gain)
            set("uCeiling", output.ceiling)
            text(frame.text)
            shades(colours)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, w.textures[1])
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, w.textures[0])
        // The dust reads the light around it from the small levels
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glViewport(0, 0, width, height)
        w.copy.apply {
            use()
            texture("uPicture", 0)
            set("uSize", width.toFloat(), height.toFloat())
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        if (frame.opening >= 1f) return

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
        GLES30.glEnable(GLES30.GL_BLEND)
        // Light adds up and covers nothing, also over the opening (its alpha is 0); only a glint covers what lies under it
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, if (wholeDust) TunnelScenes.DUST else budget.count)
        val error = GLES30.glGetError()
        check(error == GLES30.GL_NO_ERROR) { "GL $error" }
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
}
