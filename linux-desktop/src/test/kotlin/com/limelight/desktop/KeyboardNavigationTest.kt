// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.dp
import com.limelight.desktop.input.ShellKeyMap
import com.limelight.shell.GlobalKeys
import com.limelight.shell.platform.ShellKeys
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.event.KeyEvent as AwtKeyEvent

class KeyboardNavigationTest {
    @Test fun keyboardKeysAreAndroidKeyCodes() {
        assertEquals(ShellKeys.KEYCODE_DPAD_LEFT, ShellKeyMap.fromAwt(AwtKeyEvent.VK_LEFT))
        assertEquals(ShellKeys.KEYCODE_DPAD_RIGHT, ShellKeyMap.fromAwt(AwtKeyEvent.VK_RIGHT))
        assertEquals(ShellKeys.KEYCODE_DPAD_UP, ShellKeyMap.fromAwt(AwtKeyEvent.VK_UP))
        assertEquals(ShellKeys.KEYCODE_DPAD_DOWN, ShellKeyMap.fromAwt(AwtKeyEvent.VK_DOWN))
        assertEquals(ShellKeys.KEYCODE_ESCAPE, ShellKeyMap.fromAwt(AwtKeyEvent.VK_ESCAPE))
        assertEquals(ShellKeys.KEYCODE_NUMPAD_ENTER, ShellKeyMap.fromAwt(AwtKeyEvent.VK_ENTER, AwtKeyEvent.KEY_LOCATION_NUMPAD))
        assertEquals(ShellKeys.KEYCODE_F, ShellKeyMap.fromAwt(AwtKeyEvent.VK_F))
        assertEquals(ShellKeys.KEYCODE_SHIFT_RIGHT, ShellKeyMap.fromAwt(AwtKeyEvent.VK_SHIFT, AwtKeyEvent.KEY_LOCATION_RIGHT))
    }

    @Test fun theArrowsStayArrowsAndEscapeIsB() {
        // ShellActivity.keyboardAsPad: the arrows are the D-pad already, so they reach the focus unchanged
        for (arrow in listOf(AwtKeyEvent.VK_LEFT, AwtKeyEvent.VK_RIGHT, AwtKeyEvent.VK_UP, AwtKeyEvent.VK_DOWN)) {
            assertEquals(null, GlobalKeys.keyboardButton(ShellKeyMap.fromAwt(arrow), typing = false, modified = false))
        }
        assertEquals(ShellKeys.KEYCODE_BUTTON_B, GlobalKeys.keyboardButton(ShellKeyMap.fromAwt(AwtKeyEvent.VK_ESCAPE), typing = false, modified = false))
    }

    @Test fun padButtonsAreTheComposeKeysTheShellComparesWith() {
        for ((code, key) in listOf(ShellKeys.KEYCODE_BUTTON_A to Key.ButtonA, ShellKeys.KEYCODE_DPAD_LEFT to Key.DirectionLeft,
                ShellKeys.KEYCODE_BUTTON_R1 to Key.ButtonR1)) {
            val (awt, location) = ShellKeyMap.awtCode(ShellKeyMap.composeKey(code)!!)
            assertEquals(key, androidx.compose.ui.input.key.Key(awt, location))
        }
    }

    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    @Test fun leftAndRightMoveTheFocusLikeAndroid() {
        val scene = ImageComposeScene(400, 200, coroutineContext = Dispatchers.Unconfined)
        try {
            var focused = -1
            scene.setContent {
                val first = remember { FocusRequester() }
                Box(Modifier.arrowFocus()) {
                    Row {
                        repeat(3) { index ->
                            Box(Modifier.size(50.dp).then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                                .onFocusChanged { if (it.isFocused) focused = index }.focusable())
                        }
                    }
                }
                LaunchedEffect(Unit) { first.requestFocus() }
            }
            scene.render(0)
            assertEquals(0, focused)
            fun press(key: Key) {
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
                scene.render(0)
            }
            press(Key.DirectionRight)
            assertEquals(1, focused)
            press(Key.DirectionRight)
            assertEquals(2, focused)
            press(Key.DirectionLeft)
            assertEquals(1, focused)
        } finally {
            scene.close()
        }
    }
}
