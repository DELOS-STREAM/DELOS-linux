// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.ControllerAction
import com.limelight.desktop.input.SdlController
import org.junit.Assert.*
import org.junit.Test

class SdlControllerTest {
    @Test fun standardizedSdlXboxButtonsMapToDelosActions() {
        assertEquals(ControllerAction.LEFT, SdlController.mapAction(1))
        assertEquals(ControllerAction.RIGHT, SdlController.mapAction(2))
        assertEquals(ControllerAction.UP, SdlController.mapAction(3))
        assertEquals(ControllerAction.DOWN, SdlController.mapAction(4))
        assertEquals(ControllerAction.ACCEPT, SdlController.mapAction(5))
        assertEquals(ControllerAction.BACK, SdlController.mapAction(6))
        assertEquals(ControllerAction.SECONDARY, SdlController.mapAction(7))
        assertEquals(ControllerAction.MENU, SdlController.mapAction(9))
        assertEquals(ControllerAction.EXIT_STREAM, SdlController.mapAction(10))
        assertNull(SdlController.mapAction(99))
    }

    @Test fun remoteGameplayInputUsesMoonlightXboxPlayerOnePacketMapping() {
        val mapped = SdlController.mappingSmoke()
        // A/B + D-pad up + Elite paddle 1, analog triggers, Y-axis orientation,
        // Xbox host type, player 0 and the active mask corresponding to gcmap=1.
        assertArrayEquals(intArrayOf(0x13001, 255, 0, -32767, 32767, 1, 1, 2, 3, 0), mapped)
    }

    @Test fun gameplayActionsAreNotConsumedByLocalMenuWhileStreaming() {
        ControllerAction.entries.filter { it != ControllerAction.EXIT_STREAM }.forEach { action ->
            assertFalse("$action must remain gameplay input during streaming", SdlController.shouldHandleLocalActionWhileStreaming(action, workerStreaming = false))
        }
        assertTrue(SdlController.shouldHandleLocalActionWhileStreaming(ControllerAction.EXIT_STREAM, workerStreaming = false))
    }

    @Test fun aWorkerStreamKeepsEveryButtonIncludingTheExitChord() {
        ControllerAction.entries.forEach { action ->
            assertFalse("$action belongs to the Moonlight worker", SdlController.shouldHandleLocalActionWhileStreaming(action, workerStreaming = true))
        }
    }
}
