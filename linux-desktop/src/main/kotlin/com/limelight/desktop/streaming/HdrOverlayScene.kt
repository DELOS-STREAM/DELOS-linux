// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidedValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import org.jetbrains.skia.ColorType
import java.awt.event.MouseEvent
import javax.swing.Timer

/**
 * The stream's interface in the HDR stream window (DELOS-STREAM/DELOS-linux#7): the very [StreamLayer] the DELOS window shows in an
 * SDR stream (the menu, the statistics, the toasts, the exit portal and the video's pointer), composed off screen at the HDR window's
 * size and handed to the presenter as an overlay, as Moonlight Qt's Vulkan renderer draws its overlays. It starts once the launch
 * tunnel has opened in the DELOS window, and the window shows with its first picture ([HdrStreamWindow.show]). It is drawn again
 * only when it changed. What the interface does to the video in the DELOS window (the zoom and blur of its video layer) the presenter
 * does to the HDR picture ([pushEffect]), so the picture behind the menu stays HDR and live.
 *
 * The scene runs on the UI thread with the DELOS window's own composition locals ([locals]) and its layout in dp: its density is the
 * HDR window's pixels over the DELOS window's display width ([displayWidth], AWT units), so the interface has the size it would have
 * in a full-screen DELOS window.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
internal class HdrOverlayScene(
    private val stream: NativeStream,
    private val window: HdrStreamWindow,
    private val locals: Array<ProvidedValue<*>>,
    private val windowDensity: Density,
    private val displayWidth: Int,
) {
    private var scene: ImageComposeScene? = null
    private var size = IntSize.Zero
    private val timer = Timer(TICK_MS) { tick() }
    private var pointer = Offset.Zero
    private val held = BooleanArray(StreamInput.BUTTON_X2 + 1)
    private val fingers = LinkedHashMap<Long, Offset>()
    private val effect = FloatArray(2)
    private val sent = FloatArray(2) { Float.NaN }
    private val source = java.awt.Canvas()
    private val ambient = HdrAmbient(handOff = stream.renderer.ambient.glowFrames)
    /** The snapshot states that changed since the last turn (any thread): named in the log when the interface had to be drawn again. */
    private val applied = java.util.concurrent.ConcurrentLinkedQueue<Any>()
    private val observer = androidx.compose.runtime.snapshots.Snapshot.registerApplyObserver { changed, _ ->
        if (applied.size < MAX_CAUSES) applied.addAll(changed)
    }

    init {
        window.scene = this
        timer.start()
        tick()
    }

    fun close() {
        timer.stop()
        observer.dispose()
        if (window.scene === this) window.scene = null
        scene?.close()
        scene = null
        NativeHdrPresentation.setOverlay(0L, 0, 0, 0, false)
    }

    /**
     * One turn of the UI thread's clock: the window's pointer mode, the video's effect and Ambient mode, then the interface when it
     * changed: drawn again when Compose has invalidations, handed to the presenter only when its pixels differ from the last picture
     * (the presenter compares them). The window shows once its interface's first picture is in it (or at once while its size is
     * unknown, so it is never left hidden).
     */
    private fun tick() {
        window.checkOnScreen()
        val drawable = window.drawableSize() ?: return window.show()
        if (drawable != size || scene == null) build(drawable)
        val input = stream.input
        window.pointer(captured = input.captured && input.mouseToHost,
            cursorVisible = !input.captured && (input.localCursorVisible || !input.mouseToHost))
        pushEffect()
        pushAmbient(drawable)
        val current = scene ?: return
        if (current.hasInvalidations()) {
            window.interfaceRendered(generateSequence { applied.poll() }.toList())
            current.render(System.nanoTime()).use { image ->
                val pixels = image.peekPixels() ?: return
                pixels.use {
                    if (NativeHdrPresentation.setOverlay(it.addr, it.info.width, it.info.height, it.rowBytes, it.info.colorType == ColorType.RGBA_8888))
                        window.interfacePictureSent()
                }
            }
        } else {
            applied.clear()
        }
        window.show()
    }

    private fun build(drawable: IntSize) {
        if (scene != null) System.err.println("[DELOS HDR] the stream window is now ${drawable.width}x${drawable.height}; its interface starts again")
        scene?.close()
        size = drawable
        val density = if (displayWidth > 0) drawable.width / displayWidth.toFloat() else windowDensity.density
        scene = ImageComposeScene(drawable.width, drawable.height, Density(density, windowDensity.fontScale), Dispatchers.Swing) {
            CompositionLocalProvider(*locals) { StreamLayer(stream, hdr = true) }
        }
    }

    /**
     * The video's zoom and blur as the DELOS window's video layer has them ([NativeStream.videoScale], [NativeStream.videoBlur]: a
     * Compose BlurEffect, whose Gaussian is Skia's, [videoBlurSigma]).
     */
    private fun pushEffect() {
        effect[0] = stream.videoScale.value
        effect[1] = videoBlurSigma(stream.videoBlur)
        if (effect.contentEquals(sent)) return
        effect.copyInto(sent)
        NativeHdrPresentation.setEffect(effect[0], effect[1])
    }

    /** Ambient mode in the bars of the picture as the window places it (the presenter's `place`, VideoPointerMapper.area). */
    private fun pushAmbient(drawable: IntSize) {
        val picture = window.pictureSize()
        val mode = stream.prefConfig.videoScaleMode ?: PreferenceConfiguration.ScaleMode.FIT
        val area = VideoPointerMapper.area(drawable.width.toFloat(), drawable.height.toFloat(), picture.width, picture.height, mode)
        ambient.update(stream.ambient, drawable.width.toFloat(), drawable.height.toFloat(),
            area?.let { com.limelight.binding.video.AmbientRect(it.left, it.top, it.width, it.height) })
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
        /** The interface's clock: two turns per 120 Hz frame at most, nothing drawn while nothing changed. */
        const val TICK_MS = 8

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
