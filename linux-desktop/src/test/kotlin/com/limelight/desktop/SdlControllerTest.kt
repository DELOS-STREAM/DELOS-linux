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
