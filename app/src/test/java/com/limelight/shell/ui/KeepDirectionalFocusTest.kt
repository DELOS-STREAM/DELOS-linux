package com.limelight.shell.ui

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * The shell's root ([keepDirectionalFocus]): the D-pad moves the focus as Compose does, and a press toward nothing (Up from the start
 * screen's circles) is still taken, so Android's view system never gets it: left to it, the window took the focus back and Compose
 * cleared its own, leaving nothing focused (Odin, Steam Deck).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class KeepDirectionalFocusTest {
    @Test fun aPressTowardNothingKeepsTheFocusAndAPressTowardAnElementMovesIt() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val top = FocusRequester()
        var focused = ""
        activity.setContent {
            Box(Modifier.fillMaxSize().keepDirectionalFocus()) {
                Column {
                    Box(Modifier.size(100.dp).focusRequester(top).onFocusChanged { if (it.isFocused) focused = "top" }.focusable())
                    Box(Modifier.size(100.dp).onFocusChanged { if (it.isFocused) focused = "bottom" }.focusable())
                }
            }
        }
        ShadowLooper.idleMainLooper()
        top.requestFocus()
        ShadowLooper.idleMainLooper()
        assertEquals("top", focused)

        fun press(code: Int): Boolean {
            val down = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            val up = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            ShadowLooper.idleMainLooper()
            return down && up
        }
        // Nothing above, left or right of the top element: taken, the focus stays
        for (code in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) {
            assertTrue("key $code passed on to the view system", press(code))
            assertEquals("top", focused)
        }
        // Down still moves the focus, and Up brings it back
        assertTrue(press(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals("bottom", focused)
        assertTrue(press(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("top", focused)
        // Other keys are not the root's
        assertTrue(!activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)))
        controller.destroy()
    }
}
