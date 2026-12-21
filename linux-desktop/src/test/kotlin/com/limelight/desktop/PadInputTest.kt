// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.ui.input.key.Key
import com.limelight.desktop.input.PadEvent
import com.limelight.desktop.input.PadInput
import com.limelight.desktop.input.ShellKeyMap
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.ui.InputKinds
import org.junit.Assert.*
import org.junit.Test

class PadInputTest {
    private fun keys(out: List<PadInput.Output>) = out.filterIsInstance<PadInput.Output.Key>().map { it.event }

    private fun connected(): PadInput = PadInput().apply { handle(PadEvent.Added(3, 0x045e, 0x0b13, "Xbox Wireless Controller"), 0) }

    @Test fun theSteamDecksBackButtonsArePaddlesAndItsSelectStaysAPadKey() {
        val deck = PadInput().apply { handle(PadEvent.Added(5, 0x28de, 0x1205, "Steam Deck"), 0) }
        assertEquals(listOf(PadInput.Output.Paddle(PadInput.deviceId(5), 2, true)),
            deck.handle(PadEvent.Button(5, PadInput.SDL_PADDLE1 + 2, true), 10))
        // View/Select is the pad's Select, as on any pad: its state goes to the PC through SDL untouched
        assertEquals(ShellKeys.KEYCODE_BUTTON_SELECT, keys(deck.handle(PadEvent.Button(5, ShellKeyMap.SDL_BACK, true), 20)).single().keyCode)
    }

    @Test fun theSteamDecksSteamButtonIsSteamsAndAnotherPadsGuideStaysGuide() {
        val deck = PadInput().apply { handle(PadEvent.Added(5, 0x28de, 0x1205, "Steam Deck"), 0) }
        // Steam + X is Steam's shortcut: the Steam button reaches neither the shell nor the stream (the PC's Guide), L4 is Guide
        assertEquals(emptyList<PadInput.Output>(), deck.handle(PadEvent.Button(5, ShellKeyMap.SDL_GUIDE, true), 10))
        assertEquals(emptyList<PadInput.Output>(), deck.handle(PadEvent.Button(5, ShellKeyMap.SDL_GUIDE, false), 20))
        // An Xbox pad connected to the Deck: its Guide is Guide
        assertEquals(ShellKeys.KEYCODE_BUTTON_MODE, keys(connected().handle(PadEvent.Button(3, ShellKeyMap.SDL_GUIDE, true), 10)).single().keyCode)
    }

    @Test fun anotherPadsPaddlesAreNotTheMenusButtons() {
        assertEquals(emptyList<PadInput.Output>(), connected().handle(PadEvent.Button(3, PadInput.SDL_PADDLE1, true), 10))
    }

    @Test fun aConnectedControllerIsAGamepadDevice() {
        val out = PadInput().handle(PadEvent.Added(3, 0x045e, 0x0b13, "Xbox Wireless Controller"), 0)
        val device = (out.single() as PadInput.Output.Added).device
        assertEquals(PadInput.deviceId(3), device.id)
        assertTrue(device.supportsSource(InputDevice.SOURCE_GAMEPAD))
        assertFalse(InputKinds.isKeyboard(device))
    }

    @Test fun buttonsAreAndroidPadKeysFromThePad() {
        val pad = connected()
        val down = keys(pad.handle(PadEvent.Button(3, ShellKeyMap.SDL_B, true), 10)).single()
        val up = keys(pad.handle(PadEvent.Button(3, ShellKeyMap.SDL_B, false), 20)).single()
        assertEquals(ShellKeys.KEYCODE_BUTTON_B, down.keyCode)
        assertEquals(KeyEvent.ACTION_DOWN, down.action)
        assertEquals(KeyEvent.ACTION_UP, up.action)
        assertEquals(10L, up.downTime)
        assertTrue(InputKinds.fromPad(down.source))
        assertTrue(InputKinds.fromPad(keys(pad.handle(PadEvent.Button(3, ShellKeyMap.SDL_DPAD_LEFT, true), 30)).single().source))
    }

    @Test fun aHeldButtonRepeatsWithAndroidsTiming() {
        val pad = connected()
        pad.handle(PadEvent.Button(3, ShellKeyMap.SDL_DPAD_RIGHT, true), 0)
        assertTrue(pad.tick(PadInput.KEY_REPEAT_TIMEOUT_MS - 1).isEmpty())
        val first = keys(pad.tick(PadInput.KEY_REPEAT_TIMEOUT_MS)).single()
        val second = keys(pad.tick(PadInput.KEY_REPEAT_TIMEOUT_MS + PadInput.KEY_REPEAT_DELAY_MS)).single()
        assertEquals(listOf(1, 2), listOf(first.repeatCount, second.repeatCount))
        assertEquals(ShellKeys.KEYCODE_DPAD_RIGHT, second.keyCode)
        pad.handle(PadEvent.Button(3, ShellKeyMap.SDL_DPAD_RIGHT, false), 600)
        assertTrue(pad.tick(10_000).isEmpty())
    }

    @Test fun theStickPastHalfIsTheDpadBothWays() {
        val pad = connected()
        val left = keys(pad.handle(PadEvent.Stick(3, -20000, 0), 0))
        assertEquals(listOf(ShellKeys.KEYCODE_DPAD_LEFT to KeyEvent.ACTION_DOWN), left.map { it.keyCode to it.action })
        assertTrue(keys(pad.handle(PadEvent.Stick(3, -20000, 0), 8)).isEmpty())
        val right = keys(pad.handle(PadEvent.Stick(3, 20000, 0), 16))
        assertEquals(listOf(ShellKeys.KEYCODE_DPAD_LEFT to KeyEvent.ACTION_UP, ShellKeys.KEYCODE_DPAD_RIGHT to KeyEvent.ACTION_DOWN),
            right.map { it.keyCode to it.action })
        assertEquals(listOf(ShellKeys.KEYCODE_DPAD_RIGHT to KeyEvent.ACTION_UP), keys(pad.handle(PadEvent.Stick(3, 0, 0), 24)).map { it.keyCode to it.action })
    }

    @Test fun triggersAreL2AndR2() {
        val pad = connected()
        assertEquals(listOf(ShellKeys.KEYCODE_BUTTON_R2), keys(pad.handle(PadEvent.Triggers(3, 0, 32767), 0)).map { it.keyCode })
        assertEquals(listOf(KeyEvent.ACTION_UP), keys(pad.handle(PadEvent.Triggers(3, 0, 0), 8)).map { it.action })
    }

    @Test fun removingAControllerCancelsItsHeldKey() {
        val pad = connected()
        pad.handle(PadEvent.Button(3, ShellKeyMap.SDL_A, true), 0)
        val out = pad.handle(PadEvent.Removed(3), 5)
        val cancel = keys(out).single()
        assertTrue(cancel.isCanceled)
        assertEquals(KeyEvent.ACTION_UP, cancel.action)
        assertEquals(PadInput.Output.Removed(PadInput.deviceId(3)), out.last())
    }

    @Test fun steamsVirtualPadDpadIsTheDpadBetweenStickSamples() {
        // Steam's virtual pad on the Deck: SDL reports its D-pad as controller buttons while the stick is sampled every poll
        val pad = PadInput().apply { handle(PadEvent.Added(0, 0x28de, 0x11ff, "Microsoft X-Box 360 pad 0"), 0) }
        val dpad = listOf(
            Triple(ShellKeyMap.SDL_DPAD_UP, ShellKeys.KEYCODE_DPAD_UP, Key.DirectionUp),
            Triple(ShellKeyMap.SDL_DPAD_DOWN, ShellKeys.KEYCODE_DPAD_DOWN, Key.DirectionDown),
            Triple(ShellKeyMap.SDL_DPAD_LEFT, ShellKeys.KEYCODE_DPAD_LEFT, Key.DirectionLeft),
            Triple(ShellKeyMap.SDL_DPAD_RIGHT, ShellKeys.KEYCODE_DPAD_RIGHT, Key.DirectionRight),
        )
        var now = 0L
        for ((button, keyCode, composeKey) in dpad) {
            assertTrue(keys(pad.handle(PadEvent.Stick(0, 120, -80), now)).isEmpty())
            val down = keys(pad.handle(PadEvent.Button(0, button, true), now + 4)).single()
            assertTrue(keys(pad.handle(PadEvent.Stick(0, 90, -40), now + 8)).isEmpty())
            val up = keys(pad.handle(PadEvent.Button(0, button, false), now + 60)).single()
            assertEquals(keyCode to KeyEvent.ACTION_DOWN, down.keyCode to down.action)
            assertEquals(keyCode to KeyEvent.ACTION_UP, up.keyCode to up.action)
            assertEquals(InputDevice.SOURCE_DPAD, down.source and InputDevice.SOURCE_DPAD)
            assertTrue(InputKinds.fromPad(down.source))
            // The focused element gets it as the Compose arrow key the shell moves focus with
            assertEquals(composeKey, ShellKeyMap.composeKey(down.keyCode))
            now += 100
        }
    }
}
