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
    @Test fun coalescesDuplicateResolutionAndDiscardsSupersededProbeResults() {
        val gate = ServiceValidationGate()
        val first = assertNotNull(gate.begin("vibepollo", "47989|192.0.2.42", 1_000))
        assertNull(gate.begin("vibepollo", "47989|192.0.2.42", 1_001))
        val changed = assertNotNull(gate.begin("vibepollo", "47989|192.0.2.43", 1_002))
        assertFalse(gate.complete("vibepollo", "47989|192.0.2.42", first, true, 1_003))
        assertTrue(gate.complete("vibepollo", "47989|192.0.2.43", changed, true, 1_004))
        assertNull(gate.begin("vibepollo", "47989|192.0.2.43", 1_005))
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
}
