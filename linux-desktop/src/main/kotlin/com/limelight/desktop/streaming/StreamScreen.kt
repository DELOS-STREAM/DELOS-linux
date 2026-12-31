// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.binding.input.geranos.GeranosFinger
import com.limelight.binding.input.geranos.fingers
import com.limelight.binding.video.AmbientSettings
import com.limelight.desktop.input.VideoPointerMapper
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.PresentedVideoFrame
import com.limelight.desktop.nativeapi.WindowFramePacer
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.LocalActivity
import com.limelight.shell.platform.LocalBackDispatcher
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.LocalShellText
import com.limelight.DelosStreamActivity
import com.limelight.R
import com.limelight.shell.side.streamConsole
import com.limelight.shell.StreamLoader
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.LaunchCard
import com.limelight.shell.ui.LaunchHandoff
import com.limelight.shell.ui.LaunchScene
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.consumeAllTouches
import com.limelight.shell.ui.rememberLaunchClock
import com.limelight.shell.ui.systemAccentHue
import kotlinx.coroutines.delay
import org.jetbrains.skia.Rect
import java.awt.event.MouseEvent

/**
 * What the shell's window shows while an in-process stream runs (Android: DelosStreamActivity's window): the stream's [StreamLayer].
 * An HDR stream's own window ([HdrStreamWindow]) runs the very same [StreamLayer] from its opening, composed with this window's
 * composition locals and drawn on the GPU ([HdrOverlayScene]), the stream's launch included. Until that window shows its content
 * (the window manager opens it clear), the shell's own launch stays in front here ([NativeStream.holdsShell]): the stream's loader
 * goes on from it in the HDR window, and this window never shows the game; then it shows black under the HDR window. A launch
 * without the shell's (a PlayStation's, a shortcut's) shows the loader's scene here meanwhile ([LaunchStandIn]), so the tunnel
 * follows the tab at once, as on Android, and the HDR window's loader goes on from it.
 */
@Composable
internal fun StreamScreen(stream: NativeStream) {
    stream.hdrStreamWindow?.let { HdrInterface(stream, it) }
    when {
        stream.holdsShell -> if (!stream.shellLaunch) LaunchStandIn(stream)
        stream.entrance.inDelosWindow -> StreamLayer(stream, hdr = false)
        else -> Box(Modifier.fillMaxSize().background(Color.Black))
    }
}

/**
 * The stream loader's scene (StreamLoader.show's card, colours and interface scale) at the launch's clock, for the DELOS window while an
 * HDR stream window opens for a launch without the shell's own: the loader itself runs in the HDR window from its opening and goes
 * on from this picture there, as it goes on from the shell's launch (the clock and the tunnel's travel in [LaunchHandoff]). It owns
 * nothing of the loader: its stages, cancel and arrival stay with the loader. A return into a kept console session is black, as
 * the quiet loader is.
 */
@Composable
private fun LaunchStandIn(stream: NativeStream) {
    val intent = stream.intent
    if (intent.getBooleanExtra(DelosStreamActivity.EXTRA_RESUMED, false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).consumeAllTouches())
        return
    }
    val res = stream.resources
    val console = intent.streamConsole() != null
    val pcName = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME) ?: stream.getString(R.string.stream_result_default_pc)
    val title = if (console) pcName else intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME).orEmpty()
    val appearance = remember { AppearanceStore { ProfileStore.currentSettings(stream) }.appearance.value }
    val card = remember(stream) {
        val hue = ((title.hashCode() and 0x7fffffff) % 360).toFloat()
        LaunchCard(0, title, StreamLoader.greeting(res, pcName),
            GameArt("${intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID)}/${intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, 0)}",
                hue, (hue + 35f) % 360f, Symbols.SPORTS_ESPORTS),
            if (console) null else LaunchHandoff.background, if (console) null else LaunchHandoff.logo,
            StreamLoader.parameters(res, stream.prefConfig, 0, stream.prefConfig.width, stream.prefConfig.height), side = intent.streamSide())
    }
    val colors = intent.streamSide().passageColors(appearance, systemAccentHue(stream))
    val clock = if (appearance.reducedMotion) null else rememberLaunchClock(LaunchHandoff.startedAt)
    CompositionLocalProvider(LocalDelosColors provides colors) {
        Stage(appearance.stageSize) {
            LaunchScene(card, LaunchHandoff.line, progress = { LaunchHandoff.progress }, opening = { 0f }, clock = clock,
                modifier = Modifier.consumeAllTouches(), onCancel = { stream.cancelLoader() })
        }
    }
}

/** The HDR stream window's interface scene, with this window's composition locals and density, from the window's opening. */
@Composable
private fun HdrInterface(stream: NativeStream, window: HdrStreamWindow) {
    // The locals the shell gives its stream screen (LinuxShell.Content) and the window's lifecycle, as the scene's content needs them
    val locals = arrayOf(
        LocalContext provides LocalContext.current,
        LocalActivity provides LocalActivity.current,
        LocalShellText provides LocalShellText.current,
        LocalBackDispatcher provides LocalBackDispatcher.current,
        LocalConfiguration provides LocalConfiguration.current,
        LocalViewConfiguration provides LocalViewConfiguration.current,
        LocalLifecycleOwner provides LocalLifecycleOwner.current,
        com.limelight.shell.ui.LocalReducedMotion provides com.limelight.shell.ui.LocalReducedMotion.current,
        // Recorded here and drawn by Vulkan in that window: OpenGL's tunnels cannot follow
        com.limelight.shell.ui.LocalClassicTunnel provides true,
    )
    val density = LocalDensity.current
    val reducedMotion = androidx.compose.runtime.rememberUpdatedState(com.limelight.shell.ui.LocalReducedMotion.current)
    DisposableEffect(stream, window) {
        val scene = HdrOverlayScene(stream, window, locals, density, stream.displayWidth()) { reducedMotion.value }
        onDispose { scene.close() }
    }
}

/**
 * A stream's own screen: the video, zoomed and blurred as the stream's exit and menu ask ([NativeStream.videoScale],
 * [NativeStream.videoBlur]), and above it the stream's overlays (the loader, the stream menu, the statistics, the exit portal and the
 * toasts, [NativeStream.Overlays]). [hdr]: composed for the HDR stream window, which draws the video, its zoom and its blur itself;
 * here only the video's pointer remains, over a transparent picture.
 */
@Composable
internal fun StreamLayer(stream: NativeStream, hdr: Boolean) {
    // One layer keeps the stream's books: an HDR stream's own window's (this window's layer may still run the launch under it)
    if (hdr == (stream.hdrStreamWindow != null)) {
        // The pad is at rest for the PC exactly while the menu is open, and held keys and buttons are let go as it opens, however it opened
        LaunchedEffect(stream) { snapshotFlow { stream.menu?.isOpen == true }.collect {
            stream.input.menuChanged(it)
        } }
        LaunchedEffect(stream) {
            while (true) {
                delay(STATS_INTERVAL_MS)
                stream.updateStats()
            }
        }
    }
    // Until the first picture shows: that this window draws at all. Seldom, so that a long wait stays cheap
    if (!hdr && !stream.isInputOnly) LaunchedEffect(stream) {
        while (!stream.renderer.hasDrawnFrame) {
            androidx.compose.runtime.withFrameNanos { stream.windowDrew() }
            delay(NativeStream.WINDOW_DREW_MS)
        }
    }
    Box(if (hdr) Modifier.fillMaxSize() else Modifier.fillMaxSize().background(Color.Black)) {
        // The pan and zoom mode (PanZoom): the picture scaled from its top left and moved, in the window's pixels; the pointer below
        // gets the picture's own coordinates through the same transform, so touches and the mouse still land where they show
        val video = if (hdr) Modifier.fillMaxSize() else Modifier.fillMaxSize()
            .onSizeChanged { stream.panZoom.resize(it.width.toFloat(), it.height.toFloat()) }
            .pointerInput(stream) { panZoomFingers(stream) }
            .graphicsLayer {
                val zoom = stream.panZoom
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.x
                translationY = zoom.y
            }.graphicsLayer {
            val scale = stream.videoScale.value
            scaleX = scale
            scaleY = scale
            val blur = stream.videoBlur
            renderEffect = if (blur > 0f) BlurEffect(blur, blur, TileMode.Clamp) else null
        }
        // The touch controls over the picture, unzoomed and unblurred, in the window that keeps the stream's books: every finger is theirs
        // before the picture sees it, the mouse goes past
        val controls = stream.touchControls?.takeIf { hdr == (stream.hdrStreamWindow != null) }
        var height by remember { mutableStateOf(0) }
        val density = LocalDensity.current.density
        Box(Modifier.fillMaxSize().onSizeChanged { height = it.height }.then(if (controls == null) Modifier else Modifier.fingers(controls) { step, down, at ->
            val kind = when (step) {
                GeranosFinger.DOWN -> StreamTouchSwipe.Kind.PRESS
                GeranosFinger.MOVE -> StreamTouchSwipe.Kind.MOVE
                GeranosFinger.UP -> StreamTouchSwipe.Kind.RELEASE
            }
            if (step == GeranosFinger.DOWN) stream.input.pressSeen(touch = true)
            stream.input.touch(kind, down, at.x, at.y, height, density, controls)
        })) {
            StreamVideo(stream, video, hdr)
            // Under the touch controls, which it keeps clear of
            if (stream.showsInputOnly) InputOnlyLayer(stream)
            controls?.Picture()
        }
        stream.Overlays()
    }
}

/**
 * The video and its pointer: what the mouse and a finger do over it goes to the PC ([StreamInput]): the mouse as absolute positions
 * on the picture, or relative motion while it is captured (the pointer is warped back to the middle and hidden); the fingers as the
 * touchscreen mode takes them ([StreamTouch]). [hdr]: the HDR stream window draws the picture and captures the mouse itself; only the
 * pointer is here.
 */
@Composable
private fun StreamVideo(stream: NativeStream, modifier: Modifier, hdr: Boolean) {
    val renderer = stream.renderer
    val mode = stream.scaleMode
    val alignTop = stream.prefConfig.alignDisplayTopCenter
    val input = stream.input
    var size by remember { mutableStateOf(IntSize.Zero) }
    val hidden = remember { PointerIcon(blankCursor()) }
    // The Delos keyboard's keys need the pointer: it shows while the keyboard is up
    val cursor = if (!input.keyboard.shown && (input.captured || !input.localCursorVisible)) hidden else PointerIcon.Default
    Box(modifier
        .onSizeChanged { size = it }
        .pointerHoverIcon(cursor)
        .pointerInput(stream, mode, alignTop) {
            val warp = PointerWarp()
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: continue
                    // The picture's size: the frame the window drew, or the HDR stream window's; without a picture the one the PC was asked for
                    val current = if (stream.isInputOnly) IntSize(stream.prefConfig.width, stream.prefConfig.height)
                        else if (hdr) stream.hdrStreamWindow?.pictureSize() else renderer.frame.value?.let { IntSize(it.width, it.height) }
                    val awt = event.nativeEvent as? MouseEvent
                    if (change.type == PointerType.Touch) {
                        // Without the fingers the touch controls took
                        val touches = event.changes.filter { !it.isConsumed }
                        if (touches.isEmpty()) continue
                        // The finger that went down or up: with two fingers down, the second one's release is not the first one's
                        val finger = touches.firstOrNull { it.pressed != it.previousPressed } ?: touches.first()
                        // The swipe up that opens the menu sees a finger first (DelosStreamActivity.dispatchTouchEvent); what it takes stays here
                        val swipeKind = when (event.type) {
                            PointerEventType.Press, PointerEventType.Move, PointerEventType.Release -> when {
                                finger.pressed == finger.previousPressed -> StreamTouchSwipe.Kind.MOVE
                                finger.pressed -> StreamTouchSwipe.Kind.PRESS
                                else -> StreamTouchSwipe.Kind.RELEASE
                            }
                            else -> null
                        }
                        if (swipeKind == StreamTouchSwipe.Kind.PRESS) input.pressSeen(touch = true)
                        val swiped = swipeKind != null &&
                            input.touch(swipeKind, touches.count { it.pressed }, finger.position.x, finger.position.y, size.height, density)
                        val area = current?.let { VideoPointerMapper.area(size.width.toFloat(), size.height.toFloat(), it.width, it.height, mode, alignTop) }
                        // In the pan and zoom mode the fingers move the picture (panZoomFingers), nothing reaches the PC
                        if (!swiped && area != null && !stream.zoomOn) {
                            val contacts = touches.map {
                                StreamTouch.Contact((it.id.value and 0xFFFF_FFFFL).toInt(), it.position.x, it.position.y, it.pressed,
                                    it.previousPressed, it.pressure)
                            }
                            StreamTouch.event(contacts, area.left, area.top)?.let { touch ->
                                input.finger(touch.action, touch.fingers, touch.index, finger.uptimeMillis, area)
                            }
                        }
                        touches.forEach { it.consume() }
                        continue
                    }
                    when (event.type) {
                        // Compose's wheel grows downwards and to the right; Moonlight's vertical wheel grows upwards
                        PointerEventType.Scroll -> input.scroll(VideoPointerMapper.wheelRotationToMoonlight(change.scrollDelta.y.toDouble()),
                            -VideoPointerMapper.wheelRotationToMoonlight(change.scrollDelta.x.toDouble()))
                        PointerEventType.Press, PointerEventType.Release -> {
                            val down = event.type == PointerEventType.Press
                            if (down) input.pressSeen(touch = false)
                            awt?.let { moonlightButton(it.button) }?.let { input.button(it, down) }
                        }
                        PointerEventType.Move, PointerEventType.Enter -> {
                            val relative = input.pointerCaptured && !hdr
                            // What the pointer did outside the picture or before the capture is no motion for the PC
                            if (!relative || event.type == PointerEventType.Enter) warp.restart()
                            when {
                                current == null -> Unit
                                // A move without AWT's event is Compose's own (the layout changed under the pointer): no motion
                                relative -> awt?.let { warp.moved(it, density, input) }
                                else -> input.pointerAt(change.position.x, change.position.y, size.width.toFloat(), size.height.toFloat(), current.width, current.height, mode)
                            }
                        }
                    }
                    change.consume()
                }
            }
        }) {
        if (!hdr && !stream.isInputOnly) StreamFrames(renderer, mode, { stream.ambient }, Modifier.fillMaxSize(), alignTop)
    }
}

/**
 * The decoded frames: each new frame invalidates only this layer's drawing and is drawn as soon as the window can, the newest one
 * winning ([FfmpegVideoRenderer.publish]); [WindowFramePacer] keeps the window from waiting for vsync meanwhile, so that is at once.
 * [mode] is the video scale mode; [ambient] is Ambient mode as the stream has it now (read while drawing, so a change redraws), whose
 * fill the bars of a fitted picture show ([FfmpegVideoRenderer.drawAmbient]); while its letterbox trim eases, the layer is drawn on
 * every frame of the window.
 */
@Composable
internal fun StreamFrames(renderer: FfmpegVideoRenderer, mode: PreferenceConfiguration.ScaleMode, ambient: () -> AmbientSettings,
                          modifier: Modifier = Modifier, alignTop: Boolean = false) {
    val frame = renderer.frame.collectAsState()
    val arrival = renderer.arrival.progress.collectAsState()
    val copy = renderer.copyRequested.collectAsState()
    val reducedMotion = com.limelight.shell.ui.LocalReducedMotion.current
    // Remove letterboxing (DELOS-android #289): the trim eases on the window's frames, also while the game sends none
    var trimStep by remember { mutableStateOf(0L) }
    LaunchedEffect(renderer) {
        renderer.ambient.trimMoving.collect { moving ->
            while (moving && renderer.ambient.moving()) androidx.compose.runtime.withFrameMillis { trimStep = it }
        }
    }
    val pacer = remember(renderer) {
        WindowFramePacer(renderer) { System.err.println("[DELOS render ts=${java.time.Instant.now()} session=${renderer.sessionId}] $it") }
    }
    DisposableEffect(renderer) {
        renderer.attachComposeSurface()
        onDispose {
            pacer.detach()
            renderer.logRenderCounters()
            renderer.releaseGpuImages()
            renderer.releaseDelosOutput()
            renderer.arrival.release()
            renderer.ambient.release()
            renderer.detachComposeSurface()
        }
    }
    Spacer(modifier.drawBehind {
        frame.value // a new frame redraws this layer
        arrival.value // and so does each step of the launch arrival
        copy.value // and a screenshot's copy, which a still picture would otherwise never get
        val settings = ambient() // and a change of Ambient mode
        trimStep // and each step of the letterbox trim
        if (renderer.frame.value == null) return@drawBehind
        // The window draws the stream now: from here its frames are paced for it
        pacer.attach()
        try {
            pacer.drawableFrame()?.let { drawFrame(renderer, it, mode, settings, alignTop, reducedMotion) }
        } finally {
            pacer.pictureDrawn()
        }
    })
}

/**
 * Draws [frame] where the picture belongs (the video scale mode): a GPU slot as it is, CPU planes with their colour made on the GPU;
 * then the bars around it, and with Remove letterboxing the game's own bars inside it, get Ambient mode's fill as [ambient] asks.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFrame(
    renderer: FfmpegVideoRenderer, frame: PresentedVideoFrame, mode: PreferenceConfiguration.ScaleMode, ambient: AmbientSettings, alignTop: Boolean,
    reducedMotion: Boolean,
) {
    val drawStart = System.nanoTime()
    val area = VideoPointerMapper.area(size.width, size.height, frame.width, frame.height, mode, alignTop) ?: return
    val destination = Rect.makeXYWH(area.left, area.top, area.width, area.height)
    renderer.beginComposeDraw(frame)
    try {
        var drawn = false
        drawIntoCanvas {
            drawn = renderer.drawFrame(it.nativeCanvas, frame, destination)
            renderer.drawAmbient(it.nativeCanvas, frame, ambient, size.width, size.height, destination, reducedMotion)
        }
        if (drawn) renderer.recordComposeDraw(frame, drawStart)
    } finally {
        renderer.endComposeDraw(frame)
    }
}

/**
 * StreamPointerHandler's pan and zoom mode: while it is on, the fingers held on the window zoom and pan the picture ([PanZoom.fingers]),
 * seen before the picture's own pointer input, in the window's pixels (outside the picture's transform).
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.panZoomFingers(stream: NativeStream) = awaitPointerEventScope {
    while (true) {
        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
        if (!stream.zoomOn || event.changes.none { it.type == PointerType.Touch && !it.isConsumed }) continue
        val held = event.changes.filter { it.type == PointerType.Touch && it.pressed && it.previousPressed }
        stream.panZoom.fingers(held.map { it.previousPosition.x to it.previousPosition.y }, held.map { it.position.x to it.position.y })
    }
}

/** Moonlight's button of AWT's mouse [button]; null for one it has none for. */
private fun moonlightButton(button: Int): Int? = when (button) {
    MouseEvent.BUTTON1 -> StreamInput.BUTTON_LEFT
    MouseEvent.BUTTON2 -> StreamInput.BUTTON_MIDDLE
    MouseEvent.BUTTON3 -> StreamInput.BUTTON_RIGHT
    4 -> StreamInput.BUTTON_X1
    5 -> StreamInput.BUTTON_X2
    else -> null
}

/**
 * The captured mouse: its moves are relative motion for the PC ([CapturedPointer]), and the pointer is sent back to the window's middle
 * (Robot's warp, which XWayland turns into a locked pointer while the cursor is hidden), so it never leaves the window.
 */
private class PointerWarp {
    private val robot = runCatching { java.awt.Robot() }.getOrNull()
    /** The component's top-left corner on the screen (AWT's logical pixels, as all positions here). */
    private var left = 0
    private var top = 0
    private val pointer = CapturedPointer { x, y -> robot?.mouseMove(left + x, top + y) }
    /** The parts of a pixel not sent yet (a display scale that is no whole number). */
    private var restX = 0f
    private var restY = 0f

    fun restart() {
        pointer.restart()
        restX = 0f
        restY = 0f
    }

    fun moved(awt: MouseEvent, density: Float, input: StreamInput) {
        val width = awt.component.width
        val height = awt.component.height
        left = awt.xOnScreen - awt.x
        top = awt.yOnScreen - awt.y
        pointer.moved(awt.x, awt.y, width / 2, height / 2, minOf(width, height) / 4, System.nanoTime() / 1_000_000)
        restX += pointer.dx * density
        restY += pointer.dy * density
        val dx = restX.toInt()
        val dy = restY.toInt()
        if (dx == 0 && dy == 0) return
        restX -= dx
        restY -= dy
        input.pointerMoved(dx, dy)
    }
}

/** An invisible cursor: the PC draws its own, or the mouse is captured. */
private fun blankCursor(): java.awt.Cursor = java.awt.Toolkit.getDefaultToolkit().createCustomCursor(
    java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "DELOS stream cursor", // l10n-ignore
)

private const val STATS_INTERVAL_MS = 1000L
