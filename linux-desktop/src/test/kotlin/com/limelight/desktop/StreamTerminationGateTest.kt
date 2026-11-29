// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.StreamTerminationGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamTerminationGateTest {
    @Test fun acceptsOnlyTheFirstNativeTerminationCallbackForASession() {
        val gate = StreamTerminationGate()
        assertTrue(gate.claim())
        assertFalse(gate.claim())
        assertFalse(gate.claim())
    }
}
