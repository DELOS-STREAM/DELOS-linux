// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.discovery.parseManualGameStreamHost
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ManualGameStreamHostTest {
    @Test fun hostnameAndIpv4UseDefaultOrExplicitPort() {
        assertEquals("sunshine.local", parseManualGameStreamHost(" sunshine.local ").addresses.single())
        assertEquals(47989, parseManualGameStreamHost("192.168.1.24").port)
        assertEquals(48000, parseManualGameStreamHost("192.168.1.24:48000").port)
    }

    @Test fun bracketedIpv6SupportsOptionalPort() {
        assertEquals("::1", parseManualGameStreamHost("[::1]").addresses.single())
        assertEquals(47990, parseManualGameStreamHost("[2001:db8::2]:47990").port)
    }

    @Test fun malformedAddressesAndPortsAreRejected() {
        listOf("", "bad host", "host:zero", "host:0", "host:65536", "2001:db8::1", "[not-ipv6]")
            .forEach { assertFailsWith<IllegalArgumentException>(it) { parseManualGameStreamHost(it) } }
    }
}
