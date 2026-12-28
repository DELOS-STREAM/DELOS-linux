// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.xbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** The native transport in this JVM: it loads, makes an offer, reports from its own threads and ends. Its protocol is tested in C (loop_test). */
class NativeXboxTransportTest {
    @Test fun theTransportLoadsMakesAnOfferAndTellsItsAddresses() {
        assumeTrue(System.getProperty("os.name") == "Linux")
        val settings = XboxStreamSettings()
        val request = XboxTransportRequest(XboxOffer.audioSection(), XboxOffer.videoSection(settings.offer, settings.bitsPerSecond), settings)
        val events = CopyOnWriteArrayList<XboxEvent>()
        val gathered = CountDownLatch(1)
        val transport = checkNotNull(NativeXboxTransport.FACTORY.open(request, null) { events += it; if (it is XboxEvent.LocalCandidatesComplete) gathered.countDown() })
        val offer = transport.use {
            it.offer().orEmpty().also { assertTrue("every address was told", gathered.await(20, TimeUnit.SECONDS)) }
        }
        assertTrue(offer, "a=fingerprint:sha-256 " in offer && "a=ice-ufrag:" in offer && "m=application" in offer)
        assertTrue("from threads of the library: $events", events.any { it is XboxEvent.LocalCandidate })
        val told = events.size
        Thread.sleep(300)
        assertEquals("nothing after its end", told, events.size)
        assertFalse(transport.setAnswer("v=0"))
    }
}
