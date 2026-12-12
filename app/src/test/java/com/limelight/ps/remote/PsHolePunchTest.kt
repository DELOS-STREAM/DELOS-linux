package com.limelight.ps.remote

import com.limelight.ps.PsException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Candidates, check packets and a whole hole (spec 9.7, 9.8) against a scripted console on loopback. */
@RunWith(RobolectricTestRunner::class)
class PsHolePunchTest {
    private val loopback = InetAddress.getLoopbackAddress()

    @Test fun candidatesFollowTheTable() {
        val upnp = PsOurCandidates.build(5000, "192.168.1.2", upnpExternal = "203.0.113.9").offer
        assertEquals(listOf(PsCandidate.Type.STATIC, PsCandidate.Type.LOCAL), upnp.map { it.type })
        assertEquals("203.0.113.9", upnp[0].addr)
        assertEquals(5000, upnp[0].port)
        val same = PsOurCandidates.build(5000, "192.168.1.2", mapped = InetSocketAddress("203.0.113.9", 5000)).offer
        assertEquals(listOf(PsCandidate.Type.STATIC, PsCandidate.Type.LOCAL), same.map { it.type })
        val other = PsOurCandidates.build(5000, "192.168.1.2", mapped = InetSocketAddress("203.0.113.9", 6000)).offer
        assertEquals(listOf(PsCandidate.Type.STUN, PsCandidate.Type.STATIC, PsCandidate.Type.LOCAL), other.map { it.type })
        assertEquals(6000, other[0].port)
        assertEquals(5000, other[1].port)
        val sequential = PsOurCandidates.build(5000, "192.168.1.2", mapped = InetSocketAddress("203.0.113.9", 65530), increment = 2).offer
        assertEquals(10, sequential.size)
        assertEquals(listOf(65532, 65534, 1024, 1026), sequential.take(4).map { it.port })
        assertTrue(sequential.all { it.mappedAddr == "0.0.0.0" && it.mappedPort == 0 })
        val none = PsOurCandidates.build(5000, "192.168.1.2")
        assertEquals(listOf(PsCandidate.Type.LOCAL), none.offer.map { it.type })
        assertEquals(none.local, none.static)
    }

    @Test fun checkPacketsHaveTheLayout() {
        val ours = ByteArray(20) { 1 }
        val theirs = ByteArray(20) { 2 }
        val id = byteArrayOf(9, 8, 7, 6, 5)
        val req = PsCheckPacket.request(ours, theirs, 0x1234, 0xABCD, id)
        assertEquals(88, req.size)
        assertEquals(PsCheckPacket.REQUEST, ByteBuffer.wrap(req).getInt(0))
        assertArrayEquals(ours, req.copyOfRange(0x04, 0x18))
        assertArrayEquals(theirs, req.copyOfRange(0x24, 0x38))
        assertEquals(0x1234, ByteBuffer.wrap(req).getShort(0x44).toInt() and 0xFFFF)
        assertEquals(0xABCD, ByteBuffer.wrap(req).getShort(0x46).toInt() and 0xFFFF)
        assertArrayEquals(id, PsCheckPacket.requestId(req))
        assertTrue(req.copyOfRange(0x50, 0x58).all { it.toInt() == 0 })
        val resp = PsCheckPacket.response(ours, theirs, 0x1234, 0xABCD, id, InetSocketAddress(InetAddress.getByName("10.1.2.3"), 0x5000))
        assertEquals(PsCheckPacket.RESPONSE, ByteBuffer.wrap(resp).getInt(0))
        assertArrayEquals(byteArrayOf((0x12 xor 10).toByte(), (0x34 xor 1).toByte(), (0xAB xor 2).toByte(), (0xCD xor 3).toByte()), resp.copyOfRange(0x50, 0x54))
        assertEquals(0x1234 xor 0x5000, ByteBuffer.wrap(resp).getShort(0x54).toInt() and 0xFFFF)
    }

    /** Signalling in memory: what we send is recorded; the console's messages are queued by the test. */
    private class FakeSignal : PsnSignal {
        val sent = LinkedBlockingQueue<PsnSessionMessage>()
        val incoming = LinkedBlockingQueue<PsnSessionMessage>()
        override fun send(message: PsnSessionMessage) { sent.put(message) }
        override fun await(timeoutMs: Long, what: String, wanted: (PsnSessionMessage) -> Boolean): PsnSessionMessage {
            val until = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < until) {
                val m = incoming.poll(50, TimeUnit.MILLISECONDS) ?: continue
                if (wanted(m)) return m
            }
            throw PsException("no $what")
        }
    }

    @Test fun aHoleIsPunchedToTheAnsweringCandidate() {
        val console = DatagramSocket(0, loopback).apply { soTimeout = 5000 }
        val ours = DatagramSocket(0, loopback)
        val ids = PsPunchIds()
        val consoleHashed = ByteArray(20) { 7 }
        val signal = FakeSignal()
        val dead = DatagramSocket(0, loopback) // a candidate nobody answers on
        signal.incoming.put(PsnSessionMessage(PsnSessionMessage.OFFER, 1, sid = 0x4242, candidates = listOf(
            PsCandidate(PsCandidate.Type.STATIC, "127.0.0.1", dead.localPort),
            PsCandidate(PsCandidate.Type.LOCAL, "127.0.0.1", console.localPort)),
            localHashedId = Base64.getEncoder().encodeToString(consoleHashed)))
        val candidates = PsOurCandidates.build(ours.localPort, "127.0.0.1", mapped = InetSocketAddress("198.51.100.1", 7000))
        val seen = LinkedBlockingQueue<PsnSessionMessage>()
        val peer = thread(isDaemon = true) {
            val offer = signal.sent.poll(5, TimeUnit.SECONDS)!!
            seen.put(offer)
            signal.incoming.put(PsnSessionMessage(PsnSessionMessage.RESULT, offer.reqId))
            // The console checks us too, and answers our check
            val buf = ByteArray(200)
            val p = DatagramPacket(buf, buf.size)
            console.receive(p)
            val from = InetSocketAddress(p.address, p.port)
            assertEquals(PsCheckPacket.REQUEST, PsCheckPacket.kind(buf, p.length))
            assertArrayEquals(ids.hashedId, buf.copyOfRange(0x04, 0x18))
            assertArrayEquals(consoleHashed, buf.copyOfRange(0x24, 0x38))
            val mine = PsCheckPacket.request(consoleHashed, ids.hashedId, 0x4242, ids.sid, byteArrayOf(1, 1, 1, 1, 1))
            console.send(DatagramPacket(mine, mine.size, from))
            val answer = PsCheckPacket.response(consoleHashed, ids.hashedId, 0x4242, ids.sid, PsCheckPacket.requestId(buf), from)
            console.send(DatagramPacket(answer, answer.size, from))
            // Our answer to its check
            var gotResponse = false
            while (!gotResponse) {
                console.receive(p)
                if (PsCheckPacket.kind(buf, p.length) == PsCheckPacket.RESPONSE) {
                    assertArrayEquals(byteArrayOf(1, 1, 1, 1, 1), PsCheckPacket.requestId(buf))
                    gotResponse = true
                }
            }
            val accept = signal.sent.poll(10, TimeUnit.SECONDS)!!
            seen.put(accept)
            signal.incoming.put(PsnSessionMessage(PsnSessionMessage.ACCEPT, 2, sid = 0x4242))
        }
        val address = PsHolePunch(ours, ids, candidates, signal, "123").run(signalTimeoutMs = 10_000)
        peer.join(5000)
        assertEquals(console.localPort, address.port)
        assertTrue(ours.isConnected)
        assertEquals(console.localPort, ours.port)
        val offer = seen.poll(1, TimeUnit.SECONDS)!!
        assertEquals(PsnSessionMessage.OFFER, offer.action)
        assertEquals(1, offer.reqId)
        assertEquals(0x4242, offer.peerSid)
        assertEquals(2, offer.natType)
        assertEquals(candidates.offer, offer.candidates)
        // ACCEPT names the chosen LOCAL candidate with our LOCAL address as mapped
        val accept = seen.poll(1, TimeUnit.SECONDS)!!
        assertEquals(PsnSessionMessage.ACCEPT, accept.action)
        assertEquals(2, accept.reqId)
        assertEquals(0, accept.natType)
        val chosen = accept.candidates.single()
        assertEquals(PsCandidate.Type.LOCAL, chosen.type)
        assertEquals(console.localPort, chosen.port)
        assertEquals("127.0.0.1", chosen.mappedAddr)
        assertEquals(ours.localPort, chosen.mappedPort)
        ours.close(); console.close(); dead.close()
    }

    @Test fun nobodyAnsweringFailsAfterTheRounds() {
        val ours = DatagramSocket(0, loopback)
        val dead = DatagramSocket(0, loopback)
        val signal = FakeSignal()
        signal.incoming.put(PsnSessionMessage(PsnSessionMessage.OFFER, 1, sid = 1,
            candidates = listOf(PsCandidate(PsCandidate.Type.STATIC, "127.0.0.1", dead.localPort))))
        thread(isDaemon = true) { signal.sent.poll(5, TimeUnit.SECONDS)?.let { signal.incoming.put(PsnSessionMessage(PsnSessionMessage.RESULT, it.reqId)) } }
        val started = System.currentTimeMillis()
        try {
            PsHolePunch(ours, PsPunchIds(), PsOurCandidates.build(ours.localPort, "127.0.0.1"), signal, "1").run(5000)
            fail("no candidate answers")
        } catch (e: PsException) {
            assertTrue(e.message, e.message!!.contains("answered"))
        }
        assertTrue(System.currentTimeMillis() - started >= 9_000)
        ours.close(); dead.close()
    }

    @Test fun aQuietWaitEndsWhenTheLineIsQuietOrAtItsLimit() {
        // Quiet already: no wait
        var started = System.nanoTime()
        assertTrue(PsQuiet.await(quietMs = 100, maxMs = 5_000, stepMs = 10) { System.nanoTime() - 1_000_000_000L })
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_000)
        // A peer that never stops checking cannot hold the hole: the wait ends at its limit
        started = System.nanoTime()
        assertFalse(PsQuiet.await(quietMs = 100, maxMs = 200, stepMs = 10) { System.nanoTime() })
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue(ms in 150..2_000)
    }
}
