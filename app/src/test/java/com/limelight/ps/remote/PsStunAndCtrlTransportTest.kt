package com.limelight.ps.remote

import com.limelight.ps.PsCodec
import com.limelight.ps.PsCtrl
import com.limelight.ps.PsCtrlTransport
import com.limelight.ps.PsHttp
import com.limelight.ps.PsHttpResponse
import com.limelight.ps.PsRegisteredConsole
import com.limelight.ps.PsSession
import com.limelight.ps.PsTarget
import com.limelight.ps.RpCrypt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/** STUN (spec 9.7) on loopback, and the ctrl channel over a transport other than TCP (9.10's counter quirk). */
@RunWith(RobolectricTestRunner::class)
class PsStunAndCtrlTransportTest {
    private val loopback = InetAddress.getLoopbackAddress()

    private fun stunAnswer(request: ByteArray, mapped: InetSocketAddress, xor: Boolean): ByteArray {
        val ip = mapped.address.address
        val value = ByteBuffer.allocate(8).put(0).put(1)
        if (xor) {
            value.putShort((mapped.port xor 0x2112).toShort())
            val cookie = byteArrayOf(0x21, 0x12, 0xA4.toByte(), 0x42)
            value.put(ByteArray(4) { (ip[it].toInt() xor cookie[it].toInt()).toByte() })
        } else value.putShort(mapped.port.toShort()).put(ip)
        val attr = ByteBuffer.allocate(4 + 8 + 4 + 8)
            .putShort(0x8022.toShort()).putShort(4).putInt(0) // SOFTWARE-like attribute, skipped
            .putShort((if (xor) 0x0020 else 0x0001).toShort()).putShort(8).put(value.array()).array()
        return ByteBuffer.allocate(20 + attr.size).putShort(0x0101).putShort(attr.size.toShort()).putInt(0x2112A442)
            .put(request, 8, 12).put(attr).array()
    }

    @Test fun stunParsesBothAttributesAndFindsTheIncrement() {
        val transaction = ByteArray(12) { it.toByte() }
        val request = PsStun.request(transaction)
        assertEquals(20, request.size)
        val mapped = InetSocketAddress(InetAddress.getByName("203.0.113.7"), 40000)
        for (xor in listOf(true, false)) {
            val answer = stunAnswer(request, mapped, xor)
            assertEquals(mapped, PsStun.parse(answer, answer.size, transaction))
            assertNull(PsStun.parse(answer, answer.size, ByteArray(12)))
        }
        assertEquals(0, PsStun.increment(listOf(5000, 5000, 5000)))
        assertEquals(2, PsStun.increment(listOf(5000, 5002, 5004, 5006)))
        assertNull(PsStun.increment(listOf(5000, 5007, 5002)))
        // A server that did not answer leaves a gap in the order the servers were asked: the step is per server asked
        assertEquals(2, PsStun.increment(listOf(5000, 5004, 5006), listOf(0, 2, 3)))
        assertNull(PsStun.increment(listOf(5000, 5003), listOf(0, 2)))
    }

    @Test fun aStunAnswerThatIsNoAnswerIsIgnored() {
        val id = ByteArray(12) { it.toByte() }
        val right = stunAnswer(PsStun.request(id), InetSocketAddress("203.0.113.9", 4000), xor = true)
        assertEquals(4000, PsStun.parse(right, right.size, id)?.port)
        fun changed(at: Int, value: Int) = right.copyOf().also { it[at] = value.toByte() }
        assertNull("cut short", PsStun.parse(right, 19, id))
        assertNull("an error answer", PsStun.parse(changed(1, 0x11), right.size, id))
        assertNull("no STUN at all", PsStun.parse(changed(4, 0), right.size, id))
        assertNull("another question's", PsStun.parse(right, right.size, ByteArray(12)))
        assertNull("it claims more than it has", PsStun.parse(changed(3, right.size), right.size, id))
        assertNull("IPv6, which the console does not have", PsStun.parse(changed(right.size - 11, 2), right.size, id))
        assertNull("its attribute ends outside", PsStun.parse(changed(right.size - 13, 200), right.size, id))
    }

    @Test fun serversOnOneAddressCountOnce() {
        // A NAT maps one destination alike even when it is symmetric: the port step needs distinct addresses
        val servers = PsStun.resolve(listOf("192.0.2.1" to 3478, "192.0.2.1" to 19302, "198.51.100.7" to 3478))
        assertEquals(listOf("192.0.2.1", "198.51.100.7"), servers.map { it.address.hostAddress })
        // The public list asks no other project's server
        assertTrue(PsStun.SERVERS.none { it.first.contains("moonlight") })
    }

    @Test fun aNetworkThatBlocksUdpFailsAfterOneShortWait() {
        // Servers that never answer (UDP blocked): null after the total wait, not one wait per server
        val silent = (0 until 4).map { DatagramSocket(0, loopback) }
        val socket = DatagramSocket(0, loopback)
        val started = System.nanoTime()
        assertNull(PsStun.discover(socket, silent.map { InetSocketAddress(loopback, it.localPort) }, allocation = true, timeoutMs = 300))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_500)
        socket.close(); silent.forEach { it.close() }
    }

    @Test fun stunDiscoversFromTheHolesOwnSocket() {
        // Two fake servers that map with a step of 4
        val servers = (0 until 2).map { DatagramSocket(0, loopback) }
        servers.forEachIndexed { i, s ->
            thread(isDaemon = true) {
                val buf = ByteArray(100)
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                val a = stunAnswer(buf.copyOf(p.length), InetSocketAddress(InetAddress.getByName("198.51.100.2"), 7000 + 4 * i), true)
                s.send(DatagramPacket(a, a.size, p.socketAddress))
            }
        }
        val socket = DatagramSocket(0, loopback)
        val (address, increment) = PsStun.discover(socket, servers.map { InetSocketAddress(loopback, it.localPort) }, allocation = true, timeoutMs = 2000)!!
        assertEquals(7004, address.port)
        assertEquals(4, increment)
        socket.close(); servers.forEach { it.close() }
    }

    /** A console behind any transport: answers session init and ctrl, records what the client writes. */
    private class FakeTransport(private val nonce: ByteArray, override val ctrlCounterSkip: Int) : PsCtrlTransport {
        override val hostHeader = "198.51.100.9:41000"
        val requests = ArrayList<String>()
        val written = LinkedBlockingQueue<ByteArray>()
        val incoming = LinkedBlockingQueue<ByteArray>()
        private fun response(text: String): PsHttpResponse = PsHttp.readResponse(ByteArrayInputStream(text.toByteArray()))
        override fun sessionInit(request: ByteArray): PsHttpResponse {
            requests += String(request)
            return response("HTTP/1.1 200 OK\r\nRP-Nonce: ${Base64.getEncoder().encodeToString(nonce)}\r\n\r\n")
        }
        override fun openCtrl(request: ByteArray): PsHttpResponse { requests += String(request); return response("HTTP/1.1 200 OK\r\n\r\n") }
        override fun write(message: ByteArray) { written.put(message) }
        override fun read(): ByteArray? = incoming.take().takeIf { it.isNotEmpty() }
        override fun close() {}
    }

    @Test fun ctrlOverAnotherTransportUsesItsHostAndSkipsACounterStep() {
        val nonce = ByteArray(16) { (it * 3).toByte() }
        val console = PsRegisteredConsole(PsTarget.PS5_1, "0a0b".toByteArray(), ByteArray(16) { it.toByte() }, ByteArray(6), null, null)
        val crypt = RpCrypt.session(PsTarget.PS5_1, nonce, console.morning)
        val did = ByteArray(32) { 1 }
        val (_, next) = PsSession.ctrlHeaders(crypt, console.registKey, did, PsCodec.HEVC)
        for (skip in listOf(0, 1)) {
            val t = FakeTransport(nonce, skip)
            val ctrl = PsCtrl(t, console, PsCodec.HEVC)
            ctrl.open(did)
            assertTrue(t.requests.all { it.contains("Host: 198.51.100.9:41000\r\n") })
            ctrl.send(0x0036, byteArrayOf(1, 2, 3, 4))
            val m = t.written.take()
            assertArrayEquals(crypt.encrypt(next + skip, byteArrayOf(1, 2, 3, 4)), m.copyOfRange(8, 12))
            // Messages read from the transport are decrypted from the remote counter
            val got = LinkedBlockingQueue<Pair<Int, ByteArray>>()
            val reader = thread(isDaemon = true) { ctrl.readLoop { type, payload -> got.put(type to payload) } }
            val body = crypt.encrypt(0, byteArrayOf(0, 'X'.code.toByte()))
            t.incoming.put(ByteBuffer.allocate(8 + body.size).putInt(body.size).putShort(0x33).putShort(0).put(body).array())
            val (type, payload) = got.take()
            assertEquals(PsCtrl.SESSION_ID, type)
            assertEquals("X", PsCtrl.sessionId(payload))
            t.incoming.put(ByteArray(0))
            reader.join(2000)
        }
    }
}
