// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.ps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** The shared PsSessionPark on DELOS for Linux (Android: PsParserBehaviorTest's park tests, which run under Robolectric there). */
class PsSessionParkTest {
    private val loopback = InetAddress.getLoopbackAddress()

    private fun stream() = PsStream(loopback, PsTarget.PS5_1, "test", RpCrypt.session(PsTarget.PS5_1, ByteArray(16), ByteArray(16)), PsStreamRequest(), object : PsStreamListener {})

    @Test fun parkedSessionIsTakenOnceAndDifferentConsoleClosesIt() {
        val request = PsStreamRequest()
        val info = PsStreamInfo(1280, 720, byteArrayOf(1), null)
        val first = stream()
        val second = stream()
        try {
            PsSessionPark.closeAny()
            PsSessionPark.park("one", first, null, request, info, internet = true, network = HOTSPOT)
            assertEquals("one", PsSessionPark.waiting(Long.MAX_VALUE))
            val taken = PsSessionPark.take("one", HOTSPOT)!!
            assertSame(first, taken.stream)
            assertSame(request, taken.request)
            assertSame(info, taken.info)
            assertTrue(taken.internet)
            assertNull(PsSessionPark.take("one", HOTSPOT))
            PsSessionPark.park("one", first, null, request, info, internet = false, network = HOME)
            PsSessionPark.park("two", second, null, request, info, internet = false, network = HOME)
            assertFalse(first.alive)
            assertNull(PsSessionPark.take("different", HOME))
            assertFalse(second.alive)
            assertNull(PsSessionPark.waiting(Long.MAX_VALUE))
        } finally { PsSessionPark.closeAny(); first.close(); second.close() }
    }

    @Test fun aSessionParkedOnAnotherNetworkIsClosedNotTakenBack() {
        // Streaming over a hotspot, DELOS in the background, the computer moves to home Wi-Fi: the old path is gone
        val parked = stream()
        try {
            PsSessionPark.closeAny()
            PsSessionPark.park("one", parked, null, PsStreamRequest(), PsStreamInfo(1280, 720, byteArrayOf(1), null), internet = true, network = HOTSPOT)
            assertNull(PsSessionPark.take("one", HOME))
            assertFalse(parked.alive)
            // Without any network the session has no path either
            assertFalse(PsSessionPark.sameNetwork(HOME, null))
            assertFalse(PsSessionPark.sameNetwork(null, null))
            assertTrue(PsSessionPark.sameNetwork(HOME, HOME))
        } finally { PsSessionPark.closeAny(); parked.close() }
    }

    private companion object {
        const val HOTSPOT = "172.20.10.2"
        const val HOME = "192.168.0.50"
    }
}
