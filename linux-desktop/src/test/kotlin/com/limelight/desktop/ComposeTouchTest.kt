// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.scene.ComposeScene
import com.limelight.desktop.input.ComposeTouch
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.MotionEvent
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.InputKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeTouchTest {
    @OptIn(InternalComposeUiApi::class)
    @Test fun theWayFromAComposeWindowToItsSceneIsThere() {
        // Fails when a Compose update renames or moves a member on the way: a finger would then stay X's pointer (logged)
        val path = ComposeTouch.ScenePath()
        assertTrue(ComposeScene::class.java.isAssignableFrom(path.scene.returnType))
        assertTrue(java.awt.Component::class.java.isAssignableFrom(path.container.type))
    }

    @Test fun aRootPixelIsTheScenePixelUnderIt() {
        // The Deck at scale 1: a window at (100, 40) on screen, the scene at its top left
        assertEquals(Offset(540f, 360f), ComposeTouch.scenePosition(640.0, 400.0, 100, 40, 1.0, 0f, 0f))
        // A 2x screen: AWT's units are half the pixels; a scene that starts 10 px into its container
        assertEquals(Offset(430f, 310f), ComposeTouch.scenePosition(640.0, 400.0, 100, 40, 2.0, 10f, 10f))
    }

    @Test fun aFingerUsesAndroidsThresholds() {
        val desktop = object : androidx.compose.ui.platform.ViewConfiguration {
            override val longPressTimeoutMillis = 500L
            override val doubleTapTimeoutMillis = 300L
            override val doubleTapMinTimeMillis = 40L
            override val touchSlop = 18f
        }
        val touch = com.limelight.desktop.input.AndroidTouchConfiguration(desktop, density = 1.5f)
        assertEquals("A drag starts after 8 dp, as on Android", 12f, touch.touchSlop, 0f)
        assertEquals(400L, touch.longPressTimeoutMillis)
        assertEquals(75f, touch.minimumFlingVelocity, 0f)
        assertEquals(12_000f, touch.maximumFlingVelocity, 0f)
        assertEquals("The rest stays the desktop's", 300L, touch.doubleTapTimeoutMillis)
    }

    @Test fun thePointerShowsOnlyWhileTheMouseIsTheInput() {
        ControllerGlyphs.touch(MotionEvent(MotionEvent.ACTION_DOWN, InputDevice.SOURCE_TOUCHSCREEN, 3, toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_FINGER)))
        assertFalse("A finger hides it", WindowChrome.pointerShown(ControllerGlyphs.kind))
        ControllerGlyphs.motion(MotionEvent(MotionEvent.ACTION_HOVER_MOVE, InputDevice.SOURCE_MOUSE, 2, toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_MOUSE)))
        assertTrue("The first mouse move shows it", WindowChrome.pointerShown(ControllerGlyphs.kind))
        // A finger's own moves are no mouse: the pointer stays hidden while a finger swipes
        ControllerGlyphs.touch(MotionEvent(MotionEvent.ACTION_DOWN, InputDevice.SOURCE_TOUCHSCREEN, 3, toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_FINGER)))
        ControllerGlyphs.motion(MotionEvent(MotionEvent.ACTION_MOVE, InputDevice.SOURCE_TOUCHSCREEN, 3, toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_FINGER)))
        assertFalse(WindowChrome.pointerShown(ControllerGlyphs.kind))
        for (kind in InputKind.entries) assertEquals(kind == InputKind.POINTER, WindowChrome.pointerShown(kind))
    }
}
