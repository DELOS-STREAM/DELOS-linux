// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.discovery.ServiceValidationGate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServiceValidationGateTest {
    @Test fun coalescesDifferentInterfaceAddressSubsetsWhileAProbeIsActive() {
        val gate = ServiceValidationGate()
        val first = assertNotNull(gate.begin("vibepollo", "47989|192.0.2.42", 1_000))
        assertNull(gate.begin("vibepollo", "47989|192.0.2.42", 1_001))
        assertNull(gate.begin("vibepollo", "47989|192.0.2.43", 1_002))
        assertTrue(gate.complete("vibepollo", "47989|192.0.2.42", first, false, 1_003))
        val changed = assertNotNull(gate.begin("vibepollo", "47989|192.0.2.43", 1_004))
        assertTrue(gate.complete("vibepollo", "47989|192.0.2.43", changed, true, 1_005))
        assertNull(gate.begin("vibepollo", "47989|192.0.2.43", 1_005))
        assertNull(gate.begin("vibepollo", "47989|192.0.2.44", 1_006), "A successful host must suppress interface aliases")
        assertNotNull(gate.begin("vibepollo", "47989|192.0.2.44", 61_006), "Revalidation is allowed after success cooldown")
    }

    @Test fun appliesRetryCooldownToFailedCandidateAndAllowsLaterRetry() {
        val gate = ServiceValidationGate(retryCooldownMs = 5_000)
        val token = assertNotNull(gate.begin("sunshine", "47989|192.0.2.10", 10_000))
        assertTrue(gate.complete("sunshine", "47989|192.0.2.10", token, false, 10_001))
        assertNull(gate.begin("sunshine", "47989|192.0.2.10", 14_999))
        assertNotNull(gate.begin("sunshine", "47989|192.0.2.10", 15_001))
        gate.remove("sunshine")
        assertNotNull(gate.begin("sunshine", "47989|192.0.2.10", 15_002))
    }

    @Test fun serviceRemovalClearsActiveFailureAndSuccessSuppression() {
        val gate = ServiceValidationGate()
        val token = assertNotNull(gate.begin("host", "47989|192.0.2.9", 100))
        assertTrue(gate.complete("host", "47989|192.0.2.9", token, true, 101))
        assertNull(gate.begin("host", "47989|192.0.2.10", 102))
        gate.remove("host")
        assertNotNull(gate.begin("host", "47989|192.0.2.10", 103))
    }
}
