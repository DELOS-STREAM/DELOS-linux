package com.limelight.shell

import android.content.Intent
import android.opengl.GLES30
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.limelight.shell.settings.Appearance
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.CalmTunnel
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.HyperspaceConfig
import com.limelight.shell.ui.HyperspaceTravel
import com.limelight.shell.ui.HyperspaceTunnel
import com.limelight.shell.ui.LaunchCard
import com.limelight.shell.ui.LaunchHandoff
import com.limelight.shell.ui.LaunchScene
import com.limelight.shell.ui.LaunchTunnel
import com.limelight.shell.ui.LaunchTunnelScene
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.TunnelProbe
import com.limelight.shell.ui.TunnelRenderer
import com.limelight.shell.ui.rememberLaunchClock
import com.limelight.shell.ui.supportsHyperspaceTunnel
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

/** One launch tunnel at one moment (the pictures beside the prototype) or as a whole start, over a grey ground in the place of the video. */
@Composable
internal fun TunnelPreview(intent: Intent) {
    if (!supportsHyperspaceTunnel()) return
    val tunnel = remember { LaunchTunnel.entries.firstOrNull { it.name.equals(intent.getStringExtra("preview_state"), ignoreCase = true) } ?: LaunchTunnel.CLASSIC }
    val side = remember { PlatformSide.entries.firstOrNull { it.name.equals(intent.getStringExtra("preview_side"), ignoreCase = true) } ?: PlatformSide.PC }
    val colors = remember { side.passageColors(Appearance(), null, tunnel = true) }
    val time = intent.getFloatExtra("preview_time", 9f)
    val at = intent.getFloatExtra("preview_progress", .5f)
    val opening = intent.getFloatExtra("preview_opening", 0f)
    Box(Modifier.fillMaxSize().background(Color(0xFF30343A))) {
        // `--ez preview_arrival true`: a detailed picture as the stream's, through the real arrival pass, instead of the grey ground
        if (intent.getBooleanExtra("preview_arrival", false)) ArrivalPicture(opening)
        if (!intent.getBooleanExtra("preview_run", false)) {
            // As the prototype's still: every particle, flown at this speed since the start
            DisposableEffect(Unit) { TunnelRenderer.wholeDust = true; onDispose { TunnelRenderer.wholeDust = false } }
            val colours = remember {
                LaunchHandoff.travel = intent.getFloatExtra("preview_travel", time * HyperspaceTravel.speed(at))
                LaunchHandoff.speedProgress = at
                side.tunnelColours(colors)
            }
            // `--es preview_text <the game's name>`: with the information over it, `--es preview_line <words>` its line
            val name = intent.getStringExtra("preview_text")
            if (name != null) {
                LaunchHandoff.tunnel = tunnel
                val card = remember { LaunchCard(1, name, intent.getStringExtra("preview_line") ?: "Připojuji se k GAMING-PC…", GameArt("tunnel", 220f, 250f, side.deviceIcon, null), null, null, "1920 × 1080 · 60 FPS · HEVC", side = side) }
                CompositionLocalProvider(LocalDelosColors provides colors) { LaunchScene(card, stage = null, progress = { at }, opening = { opening }, clock = { time }) }
                return@Box
            }
            LaunchTunnelScene(tunnel, { at }, { opening }, { time }, colours, remember { SolidColor(Color.Transparent) }, judged = false)
            return@Box
        }
        // `--ei preview_slow <ms>`: as on a device whose GPU takes that long for a frame, down to the calm scene
        val slow = intent.getIntExtra("preview_slow", 0)
        val context = LocalContext.current
        // Before the first tunnel below is composed, which asks for it
        remember { context.also(CalmTunnel::forget) }
        if (slow > 0) DisposableEffect(Unit) {
            TunnelRenderer.probe = object : TunnelProbe {
                override fun begin() = Thread.sleep(slow.toLong())
                override fun end() = Unit
                override fun presented() = Unit
            }
            onDispose { TunnelRenderer.probe = null }
        }
        val start = remember { LaunchHandoff.reset(); LaunchHandoff.tunnel = tunnel; System.nanoTime() }
        val clock = rememberLaunchClock(start)
        val steps = remember { listOf(0f to .3f, 1.4f to .45f, 2.4f to .62f, 3.4f to .8f, 4.6f to 1f) }
        val card = remember { LaunchCard(1, "Skyward Echoes", "…", GameArt("tunnel", 220f, 250f, side.deviceIcon, null), null, null, "1920 × 1080 · 60 FPS · HEVC", side = side) }
        val scene = @Composable {
            LaunchScene(card, stage = null, progress = { steps.lastOrNull { clock() >= it.first }?.second ?: 0f }, opening = { ((clock() - 6f) * 1000f / HyperspaceConfig.OPENING_MS).coerceIn(0f, 1f) }, clock = clock)
        }
        var handedOver by remember { mutableStateOf(false) }
        if (intent.getBooleanExtra("preview_handover", false)) LaunchedEffect(Unit) { delay(HANDOVER_MS); handedOver = true }
        CompositionLocalProvider(LocalDelosColors provides colors) {
            scene()
            // A window of its own takes over, as the stream's does
            if (handedOver) Dialog({}, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { scene() }
        }
    }
}

/**
 * The stream's picture as it arrives at [opening]: a test picture through the app's own shader (`delos/arrival.frag`) and pose. The arrival's
 * renderer needs OpenGL ES 3.1, which an emulator on a Mac has not; the shader itself uses nothing of it.
 */
@Composable
private fun ArrivalPicture(opening: Float) {
    androidx.compose.ui.viewinterop.AndroidView({ context ->
        android.opengl.GLSurfaceView(context).apply {
            setEGLContextClientVersion(3)
            setRenderer(ArrivalPass(context.assets.open("delos/arrival.frag").bufferedReader().use { it.readText() }, opening))
            renderMode = android.opengl.GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
    }, Modifier.fillMaxSize())
}

private class ArrivalPass(private val shader: String, private val opening: Float) : android.opengl.GLSurfaceView.Renderer {
    private var program = 0

    override fun onSurfaceCreated(gl: javax.microedition.khronos.opengles.GL10?, config: javax.microedition.khronos.egl.EGLConfig?) {
        fun compiled(type: Int, source: String) = GLES30.glCreateShader(type).also { GLES30.glShaderSource(it, source); GLES30.glCompileShader(it); Log.i("ArrivalPass", GLES30.glGetShaderInfoLog(it)) }
        program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, compiled(GLES30.GL_VERTEX_SHADER, "#version 300 es\nout highp vec2 uv;void main(){vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1));gl_Position=vec4(p*2.0-1.0,0,1);uv=p;}"))
        GLES30.glAttachShader(program, compiled(GLES30.GL_FRAGMENT_SHADER, shader.replace("#version 310 es", "#version 300 es").replace("layout(location=0) in", "in")))
        GLES30.glLinkProgram(program)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0])
        // Its rows from below, as the pass has them
        val picture = testPicture().let { android.graphics.Bitmap.createBitmap(it, 0, 0, WIDTH, HEIGHT, android.graphics.Matrix().apply { setScale(1f, -1f) }, false) }
        android.opengl.GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, picture, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        for (axis in listOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, axis, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
    }

    override fun onSurfaceChanged(gl: javax.microedition.khronos.opengles.GL10?, width: Int, height: Int) = GLES30.glViewport(0, 0, width, height)

    override fun onDrawFrame(gl: javax.microedition.khronos.opengles.GL10?) {
        val pose = FloatArray(com.limelight.binding.video.LaunchArrival.POSE_FLOATS).also { com.limelight.binding.video.LaunchArrival.writePose(opening, it) }
        Log.i("ArrivalPass", "opening $opening: scale ${pose[0]} x ${pose[1]}, warp ${pose[3]}, blur ${pose[4]}, colours ${pose[5]}")
        GLES30.glUseProgram(program)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "sourceSize"), WIDTH.toFloat(), HEIGHT.toFloat())
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "presentationSize"), WIDTH.toFloat(), HEIGHT.toFloat())
        GLES30.glUniform4f(GLES30.glGetUniformLocation(program, "pose"), pose[0], pose[1], pose[2], pose[3])
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "effects"), pose[4], pose[5])
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** Fine lines, letters and hard edges, on which zoom, warp, blur and colour fringes show. */
    private fun testPicture() = android.graphics.Bitmap.createBitmap(WIDTH, HEIGHT, android.graphics.Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = android.graphics.Canvas(bitmap)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, HEIGHT.toFloat(), 0xFF6FA8DC.toInt(), 0xFF274E13.toInt(), android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        paint.shader = null
        paint.color = android.graphics.Color.WHITE
        paint.strokeWidth = 3f
        for (x in 0..WIDTH step 80) canvas.drawLine(x.toFloat(), 0f, x.toFloat(), HEIGHT.toFloat(), paint)
        for (y in 0..HEIGHT step 80) canvas.drawLine(0f, y.toFloat(), WIDTH.toFloat(), y.toFloat(), paint)
        paint.textSize = 34f
        paint.color = 0xFF101010.toInt()
        for (y in 0 until 7) for (x in 0 until 8) canvas.drawText("DELOS ${y * 8 + x}", 20f + x * 240f, 130f + y * 160f, paint)
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 10f
        paint.color = 0xFFE06666.toInt()
        for (r in 100..500 step 100) canvas.drawCircle(WIDTH / 2f, HEIGHT / 2f, r.toFloat(), paint)
    }

    private companion object {
        const val WIDTH = 1920
        const val HEIGHT = 1080
    }
}

/** When the second window comes: in the middle of the flight. */
private const val HANDOVER_MS = 2_000L

private const val TAG = "TunnelBenchmark"

/** The first second of a tunnel does not count: its program compiles and the clocks of the GPU settle. */
private const val SETTLE_S = 1

/**
 * Flies every tunnel for [seconds] at full speed on every side, and the app's tunnel before them (one shader in the window's own renderer),
 * and writes a line for each: the time between shown frames (average, 95th percentile, worst) and the GPU's work per frame where the
 * device tells it.
 */
@Composable
internal fun TunnelBenchmark(seconds: Int) {
    if (!supportsHyperspaceTunnel()) return
    val view = LocalView.current
    val runs = remember { PlatformSide.entries.flatMap { side -> (listOf(null) + LaunchTunnel.entries).map { side to it } } }
    var index by remember { mutableStateOf(0) }
    val (side, tunnel) = runs.getOrNull(index) ?: return LaunchedEffect(Unit) { Log.i(TAG, "done") }
    val colors = remember(side) { side.passageColors(Appearance(), null, tunnel = true) }
    key(index) {
        val time = remember { mutableFloatStateOf(0f) }
        val colours = remember { LaunchHandoff.travel = 0f; LaunchHandoff.speedProgress = 1f; side.tunnelColours(colors) }
        val frames = remember { Frames() }
        if (tunnel != null) DisposableEffect(Unit) {
            TunnelRenderer.probe = GlProbe(frames)
            onDispose { TunnelRenderer.probe = null }
        } else {
            val window = remember(view) { generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().first().window }
            DisposableEffect(Unit) {
                val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                    frames.shown(metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) + metrics.getMetric(FrameMetrics.TOTAL_DURATION))
                    if (android.os.Build.VERSION.SDK_INT >= 31) frames.gpu(metrics.getMetric(FrameMetrics.GPU_DURATION))
                }
                window.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
                onDispose { window.removeOnFrameMetricsAvailableListener(listener) }
            }
        }
        LaunchedEffect(Unit) {
            val start = withFrameNanos { it }
            while (true) withFrameNanos { time.floatValue = (it - start) / 1e9f }
        }
        LaunchedEffect(Unit) {
            delay(SETTLE_S * 1000L)
            frames.clear()
            delay(seconds * 1000L)
            Log.i(TAG, "${side.name.lowercase()} ${tunnel?.name?.lowercase() ?: "app"} ${view.width}x${view.height}: ${frames.line()}${if (tunnel != null) ", ${TunnelRenderer.dust} particles" else ""}")
            index++
        }
        if (tunnel != null) LaunchTunnelScene(tunnel, { 1f }, { 0f }, { time.floatValue }, colours, remember { Brush.verticalGradient(listOf(Color.Black, Color.Black)) }, judged = false)
        else HyperspaceTunnel({ 1f }, { 0f }, { time.floatValue }, colours)
    }
}

/** The times of one run. */
private class Frames {
    private val between = ArrayList<Long>()
    private val gpu = ArrayList<Long>()
    private var last = 0L

    @Synchronized fun clear() { between.clear(); gpu.clear(); last = 0L }
    @Synchronized fun shown(at: Long) { if (last != 0L) between += at - last; last = at }
    @Synchronized fun gpu(ns: Long) { if (ns > 0) gpu += ns }
    @Synchronized fun line() = "frame ${of(between)}, GPU ${of(gpu)}"

    private fun of(times: List<Long>): String {
        if (times.isEmpty()) return "not known"
        val sorted = times.sorted()
        fun ms(ns: Double) = "%.2f".format(java.util.Locale.ROOT, ns / 1e6)
        return "avg ${ms(sorted.average())} p95 ${ms(sorted[(sorted.size * 95 / 100).coerceAtMost(sorted.size - 1)].toDouble())} worst ${ms(sorted.last().toDouble())} ms (${sorted.size})"
    }
}

/** On the renderer's thread: EXT_disjoint_timer_query through the ES 3.0 entry points, a few frames behind. */
private class GlProbe(private val frames: Frames) : TunnelProbe {
    private val free = ArrayDeque<Int>()
    private val waiting = ArrayDeque<Int>()
    private val value = IntArray(1)
    private var open = 0
    private val timer by lazy {
        (GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty().contains("GL_EXT_disjoint_timer_query")).also { if (it) IntArray(6).also { ids -> GLES30.glGenQueries(6, ids, 0) }.forEach(free::add) }
    }

    override fun begin() {
        if (!timer) return
        while (waiting.isNotEmpty()) {
            GLES30.glGetQueryObjectuiv(waiting.first(), GLES30.GL_QUERY_RESULT_AVAILABLE, value, 0)
            if (value[0] == 0) break
            val id = waiting.removeFirst()
            GLES30.glGetQueryObjectuiv(id, GLES30.GL_QUERY_RESULT, value, 0)
            val ns = value[0].toLong() and 0xFFFFFFFFL
            GLES30.glGetIntegerv(GPU_DISJOINT, value, 0)
            if (value[0] == 0) frames.gpu(ns)
            free += id
        }
        open = free.removeFirstOrNull() ?: return
        GLES30.glBeginQuery(TIME_ELAPSED, open)
    }

    override fun end() {
        if (open == 0) return
        GLES30.glEndQuery(TIME_ELAPSED)
        waiting += open
        open = 0
    }

    override fun presented() = frames.shown(System.nanoTime())

    private companion object {
        const val TIME_ELAPSED = 0x88BF
        const val GPU_DISJOINT = 0x8FBB
    }
}
