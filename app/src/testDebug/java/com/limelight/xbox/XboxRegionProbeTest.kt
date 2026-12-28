package com.limelight.xbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class XboxRegionProbeTest {
    private val here = InetAddress.getByName("127.0.0.1")

    @Test fun theShortestEchoCounts() {
        assertEquals(31.2, XboxRegionProbe.pingTime("64 bytes from x: icmp_seq=1 ttl=50 time=40.1 ms\n64 bytes from x: icmp_seq=2 ttl=50 time=31.2 ms\n")!!, 0.0)
        assertNull(XboxRegionProbe.pingTime("3 packets transmitted, 0 received, 100% packet loss, time 2003ms"))
    }

    @Test fun aRefusedConnectionIsAnAnswerToo() {
        val open = ServerSocket(0, 5, here)
        assertTrue(XboxRegionProbe.connect(here, open.localPort).run { ms != null && how.isEmpty() })
        open.close()
        assertTrue(XboxRegionProbe.connect(here, open.localPort).run { ms != null && how == "refused" })
    }

    @Test fun aServerThatAnswersTheQuestionIsMeasured() {
        DatagramSocket(0, here).use { server ->
            thread(isDaemon = true) {
                val question = DatagramPacket(ByteArray(100), 100)
                runCatching { while (true) { server.receive(question); server.send(question) } }
            }
            assertTrue(XboxRegionProbe.stun(here, server.localPort).ms != null)
        }
    }
}
