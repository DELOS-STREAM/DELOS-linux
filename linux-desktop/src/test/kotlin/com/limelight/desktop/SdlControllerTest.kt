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
}
