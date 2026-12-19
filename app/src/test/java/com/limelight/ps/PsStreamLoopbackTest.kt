package com.limelight.ps

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * The Takion stream against a scripted console on an ephemeral loopback port (a fixed one is shared with concurrent test runs, which
 * then receive each other's datagrams): handshake, reordered reliable data delivered once and in
 * order (rumble, light bar, trigger effects, STREAMINFO), the ack of BIG, then BANG accepted or refused.
 */
@RunWith(RobolectricTestRunner::class)
class PsStreamLoopbackTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private lateinit var peer: DatagramSocket
    private val consoleTag = 0x55667788
    private val events = CopyOnWriteArrayList<String>()

    @Before fun bind() {
        peer = DatagramSocket(0, loopback).apply { soTimeout = 5000 }
    }

    @After fun unbind() { peer.close() }

    private val listener = object : PsStreamListener {
        override fun onRumble(left: Int, right: Int) { events += "rumble $left $right" }
        override fun onPadInfo(red: Int, green: Int, blue: Int, motionReset: Boolean) { events += "pad $red $green $blue $motionReset" }
        override fun onTriggerEffects(leftMode: Int, rightMode: Int, left: ByteArray, right: ByteArray) { events += "triggers $leftMode $rightMode ${left.size}" }
        override fun onStreamInfo(width: Int, height: Int, videoHeader: ByteArray, audioHeader: ByteArray?) { events += "info ${width}x$height ${videoHeader.size} ${audioHeader?.size}" }
        override fun onRtt(rttMs: Int, varianceMs: Int) { events += "rtt" }
    }

    private fun receive(): Pair<PsTakionPackets.Control?, InetSocketAddress> {
        val buf = ByteArray(4096)
        val p = DatagramPacket(buf, buf.size)
        peer.receive(p)
        return PsTakionPackets.parseControl(buf, p.length) to (p.socketAddress as InetSocketAddress)
    }

    private fun data(ownTag: Int, tsn: Int, dataType: Int, body: ByteArray) =
        PsTakionPackets.control(ownTag, 0, PsTakionPackets.CHUNK_DATA, 1, PsTakionPackets.dataPayload(tsn, 1, dataType, body))

    /** Runs the console side; [bangOk] decides whether BIG is accepted. */
    private fun console(bangOk: Boolean) = thread(isDaemon = true) {
        val (init, client) = receive()
        check(init?.chunkType == PsTakionPackets.CHUNK_INIT)
        val ownTag = ByteBuffer.wrap(init!!.payload).int
        fun send(d: ByteArray) = peer.send(DatagramPacket(d, d.size, client))
        val ack = ByteBuffer.allocate(48).putInt(consoleTag).array().also { for (i in 16 until 48) it[i] = i.toByte() }
        send(PsTakionPackets.control(ownTag, 0, PsTakionPackets.CHUNK_INIT_ACK, 0, ack))
        val (cookie, _) = receive()
        check(cookie?.chunkType == PsTakionPackets.CHUNK_COOKIE)
        send(PsTakionPackets.control(ownTag, 0, PsTakionPackets.CHUNK_COOKIE_ACK, 0, ByteArray(0)))
        // Reliable data out of order: the second one arrives first and waits for the first
        send(data(ownTag, consoleTag + 1, 9, ByteArray(17).also { it[1] = 10; it[2] = 20; it[3] = 30; it[4] = 1 }))
        send(data(ownTag, consoleTag, 7, byteArrayOf(0, 100, 200.toByte())))
        send(data(ownTag, consoleTag, 7, byteArrayOf(0, 1, 1)))   // a duplicate is not delivered again
        send(data(ownTag, consoleTag + 2, 11, ByteArray(25).also { it[1] = 2; it[2] = 3 }))
        val resolution = PsProtoWriter().uint(1, 1280).uint(2, 720).bytes(3, byteArrayOf(0, 0, 1, 0x40))
        val info = PsProtoWriter().uint(1, PsMsg.STREAMINFO.toLong()).message(15, PsProtoWriter().message(1, resolution).bytes(2, ByteArray(10)))
        send(data(ownTag, consoleTag + 3, 0, info.toByteArray()))
        // BIG arrives in one or more parts: ack the last one
        var bigTsn = 0
        while (true) {
            val (c, _) = receive()
            if (c?.chunkType != PsTakionPackets.CHUNK_DATA) continue
            bigTsn = ByteBuffer.wrap(c.payload).int
            if (c.flags and 1 == 1) break
        }
        send(PsTakionPackets.dataAck(ownTag, 0, bigTsn))
        val bang = PsProtoWriter().bool(3, bangOk).bool(4, true).bytes(8, PsEcdh().publicKey)
        send(data(ownTag, consoleTag + 4, 0, PsProtoWriter().uint(1, PsMsg.BANG.toLong()).message(3, bang).toByteArray()))
    }

    private fun stream() = PsStream(loopback, PsTarget.PS5_1, "session-key", RpCrypt.session(PsTarget.PS5_1, ByteArray(16), ByteArray(16)),
        PsStreamRequest(), listener, connected = DatagramSocket().apply { connect(peer.localSocketAddress) })

    @Test fun handshakeDataInOrderAndAnAcceptedBang() {
        val console = console(bangOk = true)
        val stream = stream()
        try {
            stream.start()
            val deadline = System.currentTimeMillis() + 5000
            while (events.none { it.startsWith("info") } && System.currentTimeMillis() < deadline) Thread.sleep(10)
            // The light bar arrived first but waits for the rumble sent before it; the duplicate rumble is not delivered again
            val rumble = events.indexOf("rumble 100 200")
            val pad = events.indexOf("pad 10 20 30 true")
            assertTrue("rumble $rumble before light bar $pad in $events", rumble >= 0 && pad > rumble)
            assertTrue(events.contains("triggers 2 3 10"))
            assertEquals(1, events.count { it.startsWith("rumble") })
            assertTrue(events.contains("info 1280x720 4 10"))
            assertTrue("the ack of BIG gave a round trip", events.contains("rtt"))
            assertTrue(stream.alive)
        } finally {
            stream.close()
            console.join(5000)
        }
    }

    @Test fun aRefusedBigEndsTheStart() {
        val console = console(bangOk = false)
        val stream = stream()
        try {
            stream.start()
            fail("the console refused BIG")
        } catch (e: PsException) {
            assertTrue(e.message!!.contains("refused BIG"))
        } finally {
            stream.close()
            console.join(5000)
        }
    }
}
