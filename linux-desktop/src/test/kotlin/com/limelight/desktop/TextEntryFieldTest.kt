// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import com.limelight.shell.keyboard.LocalTextEntry
import com.limelight.shell.keyboard.TextEntry
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.MotionEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.TextFieldPill
import com.limelight.shell.ui.delosColors
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A desktop has no on-screen keyboard of its own: a finger and a pad open the DELOS keyboard over a text field, a mouse does not. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class TextEntryFieldTest {
    private class Field {
        val entry = TextEntry().apply { available = true; onlyKeyboard = true }
        val text = TextFieldState("PC")
        val focus = FocusRequester()
        private val home = java.nio.file.Files.createTempDirectory("delos-field").toFile().apply { deleteOnExit() }
        private var now = 0L
        val scene = ImageComposeScene(800, 300, coroutineContext = Dispatchers.Unconfined).apply {
            setContent {
                CompositionLocalProvider(LocalTextEntry provides entry, LocalContext provides Context(home, home, ShellText("en")),
                    LocalDelosColors provides delosColors(Appearance(), null),
                    LocalFeedback provides Feedback()) {
                    Box(Modifier.fillMaxSize()) { TextFieldPill(text, Symbols.EDIT, Modifier.focusRequester(focus)) }
                }
            }
        }

        init { frame() }

        fun frame() = repeat(3) { now += 16; scene.render(now * 1_000_000) }

        fun tap(type: PointerType) {
            for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                now += 20
                scene.sendPointerEvent(event, Offset(60f, 25f), timeMillis = now, type = type)
            }
            frame()
        }

        fun key(key: Key, codePoint: Int = 0) {
            for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene.sendKeyEvent(KeyEvent(key, type, codePoint))
            frame()
        }
    }

    private fun used(source: Int, tool: Int) = MotionEvent(MotionEvent.ACTION_DOWN, source, 0, toolTypes = intArrayOf(tool))

    private fun with(test: Field.() -> Unit) = Field().run { try { test() } finally { scene.close() } }

    @Test fun aFingersTapOpensItWithoutTheFieldsOwnInputMethod() = with {
        ControllerGlyphs.touch(used(InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER))
        tap(PointerType.Touch)
        assertTrue(entry.isOpen)
        assertTrue(entry.hides(text))
    }

    @Test fun aMouseClickOpensNone() = with {
        ControllerGlyphs.touch(used(InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE))
        tap(PointerType.Mouse)
        assertFalse(entry.isOpen)
    }

    @Test fun aPadsAOpensItAndStartFinishes() = with {
        ControllerGlyphs.preview(InputKind.CONTROLLER)
        focus.requestFocus()
        frame()
        key(Key.ButtonA)
        assertTrue(entry.isOpen)
        for (down in listOf(true, false)) entry.state.onKey(ShellKeys.KEYCODE_BUTTON_X, down, 0, false, 10)
        assertEquals("PC ", text.text.toString())
        for (down in listOf(true, false)) entry.state.onKey(ShellKeys.KEYCODE_BUTTON_START, down, 0, false, 20)
        assertFalse(entry.isOpen)
    }
}
