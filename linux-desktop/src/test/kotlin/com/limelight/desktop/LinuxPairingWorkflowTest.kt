// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.nvstream.http.PairingManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxPairingWorkflowTest {
    @Test fun usesOriginalSecureAndroidPinGeneratorAndAlwaysProducesFourDigits() {
        repeat(200) {
            assertTrue(PairingManager.generatePinString().matches(Regex("[0-9]{4}")))
        }
    }

    @Test fun pairingWaitTimeoutIsBoundedAtTwoMinutesByDefault() {
        assertEquals(120_000, com.limelight.desktop.protocol.LinuxGameStreamTransport.DEFAULT_PAIRING_PIN_WAIT_TIMEOUT_MS)
    }
}
