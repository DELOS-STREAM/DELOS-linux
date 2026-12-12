// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class LinuxMeteredNetworkTest {
    @Test fun onlyExplicitAndGuessedMeteredStatesSelectTheMeteredBitrate() {
        val states = LinuxMeteredNetwork.State.entries
        for (value in 0..4) {
            val state = LinuxMeteredNetwork.parse("(<uint32 $value>,)\n")
            assertEquals(states[value], state)
            assertEquals(value == 1 || value == 3, state.metered)
        }
    }
    @Test fun unavailableOrMalformedRepliesNeverInventAMeteredConnection() {
        for (value in listOf(null, "", "permission denied", "(<uint32 9>,)", "(<uint32 -1>,)", "(true,)", "(<'ssid'>,)", "prefix (<uint32 1>,)")) {
            assertEquals(LinuxMeteredNetwork.State.UNKNOWN, LinuxMeteredNetwork.parse(value))
            assertFalse(LinuxMeteredNetwork.parse(value).metered)
        }
    }
}
