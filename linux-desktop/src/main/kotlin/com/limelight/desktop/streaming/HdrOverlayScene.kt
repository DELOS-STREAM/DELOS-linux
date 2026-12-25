// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.limelight.desktop.input.VideoPointerMapper
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.BackdropBlur
import com.limelight.shell.LocalBackdropBlur
import com.limelight.shell.ui.EffectPace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import java.awt.EventQueue
import java.awt.event.MouseEvent
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport

/**
 * The stream's interface in the HDR stream window (DELOS-STREAM/DELOS-linux#7): the very [StreamLayer] the DELOS window shows in an
 * SDR stream (the launch tunnel and loader, the menu, the statistics, the toasts, the exit portal and the video's pointer), recorded
 * on the UI thread as a Skia picture and replayed on the GPU by the presenter's own thread ([HdrStreamWindow.interfaceRenderer]), as
 * Moonlight Qt's Vulkan renderer draws its overlays. It runs from the window's opening, so the whole launch is in the HDR window: the
 * game appears there once, already in HDR. It is recorded at the display's refresh rate while it changes ([tick]) and not at all
 * while it does not. What the interface does to the video in the DELOS window (the zoom and blur of its video layer, the launch's
 * arrival) the presenter does to the HDR picture ([pushEffect], [HdrArrival]), so the picture behind the menu stays HDR and live.
 *
 * The scene runs on the UI thread with the DELOS window's own composition locals ([locals]) and its layout in dp: its density is the
 * HDR window's pixels over the DELOS window's display width ([displayWidth], AWT units), so the interface has the size it would have
 * in a full-screen DELOS window.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
internal class HdrOverlayScene(
    private val stream: NativeStream,
    private val window: HdrStreamWindow,
    private val locals: Array<ProvidedValue<*>>,
    private val windowDensity: Density,
    private val displayWidth: Int,
    /** The interface's reduced motion (Remove letterboxing's trim jumps instead of easing). */
    private val reducedMotion: () -> Boolean = { false },
) {
    private var scene: InterfaceScene? = null
    private var drawn = false
    private var closed = false
    private var pointer = Offset.Zero
    private val held = BooleanArray(StreamInput.BUTTON_X2 + 1)
    private val fingers = LinkedHashMap<Long, Offset>()
    private val source = java.awt.Canvas()
    /** Records the interface's pictures (UI thread). */
    private val recorder = org.jetbrains.skia.PictureRecorder()
    private val ambient = HdrAmbient()
    /** The snapshot states that changed since the last turn (any thread): named in the log when the interface had to be drawn again. */
    private val applied = java.util.concurrent.ConcurrentLinkedQueue<Any>()
    private val observer = androidx.compose.runtime.snapshots.Snapshot.registerApplyObserver { changed, _ ->
        if (applied.size < MAX_CAUSES) applied.addAll(changed)
    }
    /** The interface's clock: a turn at each of the display's refreshes, handed to the UI thread unless the last one is still due. */
    private val clock = InterfaceClock(window.refreshHz(DEFAULT_REFRESH_HZ)) { tick() }

    /** The interface clock's ticks the UI thread was too late for. */
    val skippedTicks: Long get() = clock.skipped

    init {
        window.scene = this
        tick()
        clock.start()
    }

    fun close() {
        if (closed) return
        closed = true
        clock.stop()
        observer.dispose()
        if (window.scene === this) window.scene = null
        scene?.close()
        scene = null
        NativeHdrPresentation.overlayClear()
        recorder.close()
    }

    /**
     * One turn of the clock: the window's state, its pointer mode, the video's effect and Ambient mode, then the interface when it
     * changed, drawn on the GPU into the window's next picture. The window shows once its interface's first picture is in it; once it
     * shows its content, the stream leaves the DELOS window ([NativeStream.hdrWindowOnScreen]).
     */
    private fun tick() {
        if (closed) return
        window.checkOnScreen()
        if (window.onScreen) stream.hdrWindowOnScreen()
        val drawable = window.drawableSize() ?: return
        val current = scene ?: build(drawable)
        if (current.size != drawable) {
            System.err.println("[DELOS HDR] the stream window is now ${drawable.width}x${drawable.height}; its interface is laid out again")
            current.size = drawable
        }
        val input = stream.input
        window.pointer(captured = input.captured && input.mouseToHost,
            cursorVisible = !input.captured && (input.localCursorVisible || !input.mouseToHost))
        pushEffect()
        pushAmbient(drawable)
        if (current.hasInvalidations() || !drawn) {
            val frameNanos = System.nanoTime()
            // This window's frames and the DELOS window's come at two clocks. Sharing EffectPace's frames, as effects at rest do, the
            // one whose frame comes first after each step would take them all and the other's effects stand still: each keeps its own
            EffectPace.shared.input(frameNanos / 1_000_000)
            val changed = generateSequence { applied.poll() }.toList()
            val canvas = recorder.beginRecording(org.jetbrains.skia.Rect.makeWH(drawable.width.toFloat(), drawable.height.toFloat()))
            current.render(canvas, frameNanos)
            window.interfaceRenderer.publish(recorder.finishRecordingAsPicture())
            drawn = true
            window.interfaceRendered(changed, System.nanoTime() - frameNanos)
        } else {
            applied.clear()
        }
        if (drawn) window.show()
    }

    private fun build(drawable: IntSize): InterfaceScene {
        val density = if (displayWidth > 0) drawable.width / displayWidth.toFloat() else windowDensity.density
        return InterfaceScene(drawable, Density(density, windowDensity.fontScale), Dispatchers.Swing) {
            // The video is the presenter's, under this transparent layer: it blurs the video under the Compact capsule
            val capsule = remember { BackdropBlur(window::videoPill) }
            CompositionLocalProvider(*locals, LocalBackdropBlur provides capsule) { StreamLayer(stream, hdr = true) }
        }.also { scene = it }
    }

    /**
     * The video's zoom and blur as the DELOS window's video layer has them ([NativeStream.videoScale], [NativeStream.videoBlur]: a
     * Compose BlurEffect, whose Gaussian is Skia's, [videoBlurSigma]).
     */
    private fun pushEffect() = window.videoEffect(stream.videoScale.value, videoBlurSigma(stream.videoBlur))

    /** Ambient mode in the bars of the picture as the window places it (the presenter's `place`, VideoPointerMapper.area). */
    private fun pushAmbient(drawable: IntSize) {
        val picture = window.pictureSize()
        val mode = stream.prefConfig.videoScaleMode ?: PreferenceConfiguration.ScaleMode.FIT
        val area = VideoPointerMapper.area(drawable.width.toFloat(), drawable.height.toFloat(), picture.width, picture.height, mode, stream.prefConfig.alignDisplayTopCenter)
        ambient.update(stream.ambient, drawable.width.toFloat(), drawable.height.toFloat(),
            area?.let { com.limelight.binding.video.AmbientRect(it.left, it.top, it.width, it.height) }, reducedMotion())
    }

    // The window's pointer, in the scene's pixels (UI thread)

    fun mouseMoved(x: Float, y: Float) {
        pointer = Offset(x, y)
        scene?.sendPointerEvent(PointerEventType.Move, pointer, buttons = buttons(), type = PointerType.Mouse)
    }

    fun mouseButton(button: Int, down: Boolean, x: Float, y: Float) {
        pointer = Offset(x, y)
        held[button] = down
        val event = MouseEvent(source, if (down) MouseEvent.MOUSE_PRESSED else MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
            x.toInt(), y.toInt(), 1, false, awtButton(button))
        scene?.sendPointerEvent(if (down) PointerEventType.Press else PointerEventType.Release, pointer, buttons = buttons(),
            type = PointerType.Mouse, nativeEvent = event, button = composeButton(button))
    }

    /** The wheel in 120ths of a notch, [vertical] positive up, [horizontal] positive right (Compose's grow down and right). */
    fun mouseWheel(vertical: Int, horizontal: Int) {
        scene?.sendPointerEvent(PointerEventType.Scroll, pointer, scrollDelta = Offset(horizontal / 120f, -vertical / 120f),
            buttons = buttons(), type = PointerType.Mouse)
    }

    /** A finger: [action] 0 down, 1 move, 2 up, as Compose's touch pointers (ComposeTouch's way into a scene). */
    fun touch(action: Int, id: Long, x: Float, y: Float) {
        val position = Offset(x, y)
        if (action == 2) fingers.remove(id) else fingers[id] = position
        val pointers = buildList {
            fingers.forEach { (finger, at) -> add(ComposeScenePointer(PointerId(finger), at, true, PointerType.Touch)) }
            if (action == 2) add(ComposeScenePointer(PointerId(id), position, false, PointerType.Touch))
        }
        val type = when (action) {
            0 -> PointerEventType.Press
            1 -> PointerEventType.Move
            else -> PointerEventType.Release
        }
        scene?.sendPointerEvent(type, pointers, timeMillis = System.currentTimeMillis())
    }

    private fun buttons() = PointerButtons(
        isPrimaryPressed = held[StreamInput.BUTTON_LEFT],
        isSecondaryPressed = held[StreamInput.BUTTON_RIGHT],
        isTertiaryPressed = held[StreamInput.BUTTON_MIDDLE],
        isBackPressed = held[StreamInput.BUTTON_X1],
        isForwardPressed = held[StreamInput.BUTTON_X2],
    )

    private companion object {
        /** The refresh rate taken when the display does not report one. */
        const val DEFAULT_REFRESH_HZ = 60f

        /** At most this many changed snapshot states are kept between turns. */
        const val MAX_CAUSES = 64

        fun awtButton(button: Int) = when (button) {
            StreamInput.BUTTON_LEFT -> MouseEvent.BUTTON1
            StreamInput.BUTTON_MIDDLE -> MouseEvent.BUTTON2
            StreamInput.BUTTON_RIGHT -> MouseEvent.BUTTON3
            else -> button
        }

        fun composeButton(button: Int) = when (button) {
            StreamInput.BUTTON_LEFT -> PointerButton.Primary
            StreamInput.BUTTON_MIDDLE -> PointerButton.Tertiary
            StreamInput.BUTTON_RIGHT -> PointerButton.Secondary
            StreamInput.BUTTON_X1 -> PointerButton.Back
            else -> PointerButton.Forward
        }
    }
}

/**
 * The standard deviation in pixels of the Gaussian Skia blurs with for a Compose BlurEffect of [radius] (the DELOS window's video
 * blur, Compose's convertRadiusToSigma): 0.57735 r + 0.5, 0 for no blur. The presenter draws a sigma below 0.75 as none, as a blur
 * that small shows nothing.
 */
internal fun videoBlurSigma(radius: Float): Float = if (radius <= 0f) 0f else 0.57735f * radius + 0.5f

/**
 * A clock at [refreshHz]: [turn] runs on the UI thread at each tick, unless the last turn has not run yet (a slow turn skips ticks
 * instead of queueing them; [skipped] counts them). The ticks are kept on their grid of the period, as the display's refreshes are.
 */
internal class InterfaceClock(refreshHz: Float, private val turn: () -> Unit) {
    private val periodNanos = (1e9 / refreshHz.coerceIn(MIN_HZ, MAX_HZ)).toLong()
    private val due = AtomicBoolean(false)
    @Volatile private var running = true
    private val thread = Thread(::run, "DELOS HDR interface clock").apply { isDaemon = true }
    private val skips = java.util.concurrent.atomic.AtomicLong()

    /** Ticks skipped because the UI thread had not run the last turn yet. */
    val skipped: Long get() = skips.get()

    fun start() = thread.start()

    fun stop() {
        running = false
        LockSupport.unpark(thread)
    }

    private fun run() {
        var next = System.nanoTime()
        while (running) {
            next += periodNanos
            if (next - System.nanoTime() <= 0) next = System.nanoTime()
            while (running && next - System.nanoTime() > 0) LockSupport.parkNanos(next - System.nanoTime())
            if (!running) break
            if (due.getAndSet(true)) {
                skips.incrementAndGet()
                continue
            }
            EventQueue.invokeLater {
                due.set(false)
                if (running) turn()
            }
        }
    }

    private companion object {
        const val MIN_HZ = 24f
        const val MAX_HZ = 240f
    }
}
