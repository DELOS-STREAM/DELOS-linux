// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.PadEvent
import com.limelight.desktop.input.SdlController
import org.junit.Assert.*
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
}
