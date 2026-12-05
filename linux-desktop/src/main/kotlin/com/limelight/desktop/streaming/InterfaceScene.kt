// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.Composable
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SkiaCanvasHolder
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.FrameRecomposer
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.scene.hasInvalidations
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.jetbrains.skia.Canvas
import kotlin.coroutines.CoroutineContext

/**
 * A Compose scene drawn into any Skia canvas, the GPU's included (Compose's ImageComposeScene draws only into a raster image of its
 * own): the HDR stream window's interface, drawn by Skia's Vulkan backend into the window's pictures ([HdrOverlayScene]). It is
 * ImageComposeScene's own setup (a frame recomposer on [coroutineContext], a canvas-layers scene, a focused window of the scene's
 * size), with [render] taking the canvas. [size] can change without composing the content again.
 */
@OptIn(InternalComposeUiApi::class)
internal class InterfaceScene(
    size: IntSize,
    density: Density,
    coroutineContext: CoroutineContext,
    content: @Composable () -> Unit,
) : AutoCloseable {
    init {
        // Compose's graphics for Skia, registered as ImageComposeScene and the windows do before their scenes
        registerSkikoComposeImplementation()
    }
    private val frameRecomposer = FrameRecomposer(coroutineContext)
    // The window's size is asked for while the scene is made, before [scene] is set
    private var sceneSize = size
    private val canvasHolder = SkiaCanvasHolder()
    private val windowInfo = object : WindowInfo {
        override val isWindowFocused: Boolean get() = true
        override val containerSize: IntSize get() = sceneSize
    }
    private val platformContext = object : PlatformContext by PlatformContext.Empty() {
        override val windowInfo: WindowInfo get() = this@InterfaceScene.windowInfo
    }
    private val scene = CanvasLayersComposeScene(frameRecomposer, density, LayoutDirection.Ltr, size, platformContext).also {
        it.setContent(content = content)
    }

    /** The scene's size in pixels; a change lays the content out again. */
    var size: IntSize
        get() = sceneSize
        set(value) {
            sceneSize = value
            scene.size = value
        }

    /** Recomposition, layout or drawing is due (an animation runs, a state changed). */
    fun hasInvalidations(): Boolean = frameRecomposer.hasPendingWork() || scene.hasInvalidations()

    /** Runs the frame at [nanoTime] (the animations' time) and draws the scene into [canvas]. */
    fun render(canvas: Canvas, nanoTime: Long) {
        frameRecomposer.performFrame(nanoTime)
        scene.measureAndLayout()
        canvasHolder.drawInto(canvas, scene::draw)
    }

    fun sendPointerEvent(eventType: PointerEventType, position: Offset, scrollDelta: Offset = Offset.Zero, buttons: PointerButtons? = null,
                         type: PointerType = PointerType.Mouse, nativeEvent: Any? = null, button: PointerButton? = null) {
        scene.sendPointerEvent(eventType, position, scrollDelta = scrollDelta, type = type, buttons = buttons, nativeEvent = nativeEvent,
            button = button)
    }

    fun sendPointerEvent(eventType: PointerEventType, pointers: List<ComposeScenePointer>, timeMillis: Long) {
        scene.sendPointerEvent(eventType, pointers, timeMillis = timeMillis)
    }

    override fun close() {
        scene.close()
        frameRecomposer.close()
    }
}
