// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.PadEvent
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.input.ShellKeyMap
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class SdlControllerTest {
    @Test fun nativeRecordsDecodeInOrder() {
        val records = intArrayOf(
            4, 7, 0x28de, 0x1205,
            1, 7, 0, 1,
            2, 7, -20000, 300,
            3, 7, 0, 32767,
            1, 7, 0, 0,
            5, 7, 0, 0,
        )
        val events = SdlController.decode(records) { if (it == 7) "Steam Deck" else "" }
        assertEquals(listOf(
            PadEvent.Added(7, 0x28de, 0x1205, "Steam Deck"),
            PadEvent.Button(7, 0, true),
            PadEvent.Stick(7, -20000, 300),
            PadEvent.Triggers(7, 0, 32767),
            PadEvent.Button(7, 0, false),
            PadEvent.Removed(7),
        ), events)
    }

    @Test fun remoteGameplayInputUsesMoonlightXboxPlayerOnePacketMapping() {
        val mapped = SdlController.mappingSmoke()
        // A/B + D-pad up + Elite paddle 1, analog triggers, Y-axis orientation, Xbox host type and the active mask of gcmap=1.
        assertArrayEquals(intArrayOf(0x13001, 255, 0, -32767, 32767, 1, 1), mapped)
    }

    @Test fun theNativePadRulesFollowAndroid() {
        val result = SdlController.padRulesSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        // The touchpad click is the touchpad flag; a Steam Deck's back buttons never reach the PC, another pad's paddles do; a pad
        // without Guide sends Start+Select as Guide until Select comes up; a pad with Guide sends Start+Select as they are; a 10 %
        // dead zone rests a stick at 3000 and passes 4000 as it is; without one a 1 % zone still centres the stick; a right adaptive
        // trigger lands in SDL's DualSense effects report (enable bit, type, payload) and leaves the left one empty
        assertArrayEquals(intArrayOf(0x100000, 0x1000, 0x1000 or 0xF0000, 0x0400, 0x0010, 0x0030, 0, 4000, 0, 0x04, 0x21, 1, 10, 0, 1), result)
    }

    @Test fun theSteamDeckAndSteamsVirtualPadArriveAsXboxPadsForThePc() {
        val result = SdlController.arrivalSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        // Types (PadArrival.type): the Deck (28de:1205) LI_CTYPE_STEAM, Steam's virtual pad (28de:11ff) unknown, Xbox, a DualSense by
        // vendor and by name. The Deck with its gyroscope and trackpads announces neither (the PC keeps an Xbox 360 pad), a DualSense
        // both; with "Gyroscope on other gamepads" the Deck sends motion as an unknown pad, still without its trackpads
        assertArrayEquals(intArrayOf(4, 0, 1, 2, 2, 4, 0, 0, 2, 1, 1, 0, 1, 0), result)
    }

    @Test fun theDecksTrackpadsAreThePcsMouseAndWheelAndAConsolesTouchpad() {
        val result = SdlController.trackpadSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        assertArrayEquals(intArrayOf(
            // On a PC the Deck's right trackpad is the mouse and its left one the wheel; on a console both are the DualSense touchpad.
            // A DualSense's touchpad sends touches to a PC, another pad's one touchpad (the PC was not told of it) is the mouse; no
            // touchpad or a third does nothing. "Touchpad as mouse" makes a DualSense's the mouse too, but never on a console
            2, 3, 1, 1, 2, 0, 0, 2, 1,
            // The right trackpad moved by an eighth right and up: 150 pixels each way (its square pad); a second finger and a move
            // after the lift send nothing
            150, -150, 0, 0,
            // The left trackpad moved the same: 90 of 120 per notch right and up (six notches a stroke)
            90, 90,
            // A DualSense's wide touchpad as the mouse: 150 sideways, half that per stroke up and down
            150, 75,
            // On a console the Deck's left trackpad is the left half of the touchpad, its right one the right half, each its own
            // finger; a DualSense's finger stays where it is
            0, 25, 8, 75, 1, 50,
            // The window's pointer is Steam's copy while the finger is down and 100 ms after it lifts; then the wheel's
            1, 1, 0, 2,
            // The touchpad click is the left mouse button where the touchpad is the mouse, not where it sends touches
            1, 0,
        ), result)
    }

    @Test fun eachPadTakesTheLowestFreeControllerNumberOnItsFirstInputAsOnAndroid() {
        // The native bridge exists on Linux only; elsewhere there is nothing to check
        val result = SdlController.numberingSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        // Three pads at the start: mask 0b111. The third pad's input first takes 0, the first then 1; the untouched second stays
        // present. The first goes: 1 is free and leaves the mask; a new pad takes 1. Without multi-controller: 0 and player 1 only.
        assertArrayEquals(intArrayOf(0b111, 0, 1, 0b111, 0b101, 1, 0b111, 0, 1), result)
    }

    @Test fun theLaunchAnnouncesEveryAttachedPadOnlyWithMultiController() {
        assertEquals(0, SdlController.attachedGamepadMask(0, multiController = true))
        assertEquals(0b111, SdlController.attachedGamepadMask(3, multiController = true))
        assertEquals(0xFFFF, SdlController.attachedGamepadMask(20, multiController = true))
        // Player 1 only, even with no pad (DelosStreamActivity: games that miss a pad plugged in later)
        assertEquals(1, SdlController.attachedGamepadMask(0, multiController = false))
        assertEquals(1, SdlController.attachedGamepadMask(3, multiController = false))
    }

    @Test fun aDpadPressStillArrivesAfterTheStickFilledSdlsQueue() {
        // The native bridge and SDL exist on Linux only; elsewhere there is nothing to check
        val result = SdlController.queueSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        val smoke = result!!
        assertTrue("SDL took no joystick events", smoke[0] > 0)
        assertEquals("SDL refused the press: its queue was still full", 1, smoke[1])
        // sdl2-compat (SDL 3 under the SDL 2 API, as on SteamOS) gives an event of no real controller instance -1
        val press = SdlController.decode(smoke.copyOfRange(2, smoke.size)) { "" }.single() as PadEvent.Button
        assertEquals(ShellKeyMap.SDL_DPAD_UP to true, press.button to press.down)
    }
}
