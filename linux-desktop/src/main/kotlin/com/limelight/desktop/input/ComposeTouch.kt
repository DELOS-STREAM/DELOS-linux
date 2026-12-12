// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeScenePointer
import com.limelight.diag.DiagLog
import java.awt.Component
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Hands a window's touches ([TouchSequences]) to its Compose scene as touch pointers (PointerType.Touch), as Android's ComposeView gets
 * a finger: taps, drags, flings and long presses then behave as on Android (a scrollable takes a finger's drag, not a mouse's).
 * Compose for Desktop takes only AWT's mouse events, so the scene is reached through its window: ComposeWindow.composePanel →
 * ComposeWindowPanel.getComposeContainer() → ComposeContainer.mediator → ComposeSceneMediator.getScene() (Compose 1.12 and 1.13;
 * ComposeTouchTest fails when an update moves them). Positions follow the mediator's own mouse rule: the point in its container
 * times the density, less the scene's top left. Calls on the window's event thread.
 */
@OptIn(InternalComposeUiApi::class)
internal class ComposeTouch private constructor(private val mediator: Any) {
    private val container = SCENE_PATH.container.get(mediator) as Component

    /** The scene position of root pixel ([rootX], [rootY]); null while the window is not on screen. */
    fun position(rootX: Double, rootY: Double): Offset? {
        if (!container.isShowing) return null
        val origin = container.locationOnScreen
        val scale = container.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
        val bounds = SCENE_PATH.sceneBounds.invoke(mediator) as Rect?
        return scenePosition(rootX, rootY, origin.x, origin.y, scale, bounds?.left ?: 0f, bounds?.top ?: 0f)
    }

    fun send(event: TouchSequences.Event, timeMillis: Long) {
        val scene = SCENE_PATH.scene.invoke(mediator) as ComposeScene
        scene.sendPointerEvent(
            eventType = when (event.kind) {
                TouchSequences.Kind.PRESS -> PointerEventType.Press
                TouchSequences.Kind.MOVE -> PointerEventType.Move
                TouchSequences.Kind.RELEASE -> PointerEventType.Release
            },
            pointers = event.fingers.map { ComposeScenePointer(PointerId(it.id), Offset(it.x, it.y), it.pressed, PointerType.Touch) },
            timeMillis = timeMillis,
        )
    }

    /** The scene's size in pixels; null while the window is not on screen. */
    fun size(): Offset? {
        if (!container.isShowing) return null
        val bounds = SCENE_PATH.sceneBounds.invoke(mediator) as Rect?
        if (bounds != null && !bounds.isEmpty) return Offset(bounds.width, bounds.height)
        val scale = container.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
        return Offset((container.width * scale).toFloat(), (container.height * scale).toFloat())
    }

    /** A mouse event of the trackpads' pointer ([TrackpadPointer]), as AWT's mouse reaches the scene: hover, click, wheel. */
    fun sendMouse(event: TrackpadPointer.SceneEvent, timeMillis: Long) {
        val scene = SCENE_PATH.scene.invoke(mediator) as ComposeScene
        scene.sendPointerEvent(
            eventType = when (event.kind) {
                TrackpadPointer.Kind.MOVE -> PointerEventType.Move
                TrackpadPointer.Kind.PRESS -> PointerEventType.Press
                TrackpadPointer.Kind.RELEASE -> PointerEventType.Release
                TrackpadPointer.Kind.SCROLL -> PointerEventType.Scroll
                TrackpadPointer.Kind.FINGER -> return
            },
            position = Offset(event.x, event.y),
            scrollDelta = Offset(event.scrollX, event.scrollY),
            timeMillis = timeMillis,
            type = PointerType.Mouse,
            buttons = PointerButtons(isPrimaryPressed = event.primary, isSecondaryPressed = event.secondary),
            button = when (event.button) {
                TrackpadPointer.Button.PRIMARY -> PointerButton.Primary
                TrackpadPointer.Button.SECONDARY -> PointerButton.Secondary
                null -> null
            },
        )
    }

    /** The members on the way from a ComposeWindow to its scene, looked up once; any missing one fails the lookup. */
    internal class ScenePath {
        val composePanel: Field = ComposeWindow::class.java.getDeclaredField("composePanel").open()
        val composeContainer: Method = composePanel.type.getDeclaredMethod("getComposeContainer").open()
        val mediator: Field = composeContainer.returnType.getDeclaredField("mediator").open()
        val scene: Method = mediator.type.getDeclaredMethod("getScene").open()
        val container: Field = mediator.type.getDeclaredField("container").open()
        val sceneBounds: Method = mediator.type.getDeclaredMethod("getSceneBoundsInPx").open()

        private fun Field.open() = apply { isAccessible = true }
        private fun Method.open() = apply { isAccessible = true }
    }

    companion object {
        private val SCENE_PATH by lazy { ScenePath() }

        /** The touch route into [window]'s scene, or null (logged) when this Compose version has none: touches stay X's pointer then. */
        fun of(window: ComposeWindow): ComposeTouch? = runCatching {
            val panel = SCENE_PATH.composePanel.get(window)
            val container = SCENE_PATH.composeContainer.invoke(panel)
            ComposeTouch(SCENE_PATH.mediator.get(container))
        }.onFailure { DiagLog.w("Input", "Touches cannot reach Compose: $it") }.getOrNull() // l10n-ignore

        /**
         * The scene position of root pixel ([rootX], [rootY]) for a container at ([originX], [originY]) on screen (AWT's units) with
         * the screen scale [scale] (the density), the scene's top left at ([left], [top]) pixels.
         */
        fun scenePosition(rootX: Double, rootY: Double, originX: Int, originY: Int, scale: Double, left: Float, top: Float): Offset =
            Offset((rootX - originX * scale - left).toFloat(), (rootY - originY * scale - top).toFloat())
    }
}
