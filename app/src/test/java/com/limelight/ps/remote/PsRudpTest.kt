package com.limelight.ps.remote

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** RUDP (spec 9.10 and its clarifications) against a scripted console on loopback. */
@RunWith(RobolectricTestRunner::class)
class PsRudpTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val console = DatagramSocket(0, loopback).apply { soTimeout = 3000 }
    private val client = DatagramSocket(0, loopback).apply { connect(InetSocketAddress(loopback, console.localPort)) }
    private val rudp = PsRudp(client)

    @After fun close() { rudp.close(); console.close() }

    private var clientAddress: InetSocketAddress? = null

    private fun receive(): List<PsRudpFrame> {
        val buf = ByteArray(4096)
        val p = DatagramPacket(buf, buf.size)
        console.receive(p)
        clientAddress = InetSocketAddress(p.address, p.port)
        return PsRudpFrame.parse(buf, p.length)
    }

    private fun reply(bytes: ByteArray) { console.send(DatagramPacket(bytes, bytes.size, clientAddress)) }

    private fun u16(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())

    @Test fun framesNestAndParse() {
        val sub = PsRudpFrame.build(PsRudpFrame.DATA, byteArrayOf(0, 5, 9, 9))
        val frame = PsRudpFrame.build(PsRudpFrame.SESSION, byteArrayOf(0, 5, 0, 7), sub)
        assertEquals(0xC0, frame[0].toInt() and 0xF0)
        assertEquals(12, ((frame[0].toInt() and 0x0F) shl 8) or (frame[1].toInt() and 0xFF))
        assertEquals(0x244F244F, ByteBuffer.wrap(frame, 2, 4).int)
        val parsed = PsRudpFrame.parse(frame)
        assertEquals(2, parsed.size)
        assertEquals(0x20, parsed[0].subtype)
        assertEquals(0x02, parsed[1].subtype)
        assertEquals(5, parsed[1].counter)
        assertArrayEquals(byteArrayOf(0, 5, 9, 9), parsed[1].data)
    }

    /** Plays the console's side of one exchange; returns the request it carried and the counters it saw. */
    private fun consoleExchange(response: ByteArray, consoleCounter: Int, finish: Boolean): Triple<ByteArray, List<Int>, Int> {
        val counters = ArrayList<Int>()
        val init = receive().single()
        assertEquals(PsRudpFrame.INIT, init.type)
        assertEquals(14, init.data.size)
        assertArrayEquals(byteArrayOf(0x0B, 0x01, 0x01, 0x00, 0x01, 0x00), init.data.copyOfRange(2, 8))
        assertArrayEquals(byteArrayOf(0x05, 0x82.toByte()), init.data.copyOfRange(12, 14))
        counters += init.counter
        reply(PsRudpFrame.build(PsRudpFrame.INIT_ACK, ByteArray(8) + "COOKIE".toByteArray()))
        val cookie = receive().single()
        assertEquals(PsRudpFrame.COOKIE, cookie.type)
        assertArrayEquals(init.data.copyOfRange(2, 14), cookie.data.copyOfRange(2, 14))
        assertArrayEquals("COOKIE".toByteArray(), cookie.data.copyOfRange(14, cookie.data.size))
        counters += cookie.counter
        reply(PsRudpFrame.build(PsRudpFrame.COOKIE_ACK, u16(consoleCounter - 1) + byteArrayOf(0, 0)))
        val session = receive()
        assertEquals(PsRudpFrame.SESSION, session[0].type)
        assertEquals(PsRudpFrame.DATA, session[1].type)
        assertEquals(session[0].counter, session[1].counter)
        assertEquals(consoleCounter, PsRudpFrame.u16(session[0].data, 2)) // ack counter = COOKIE_ACK's + 1
        counters += session[0].counter
        reply(PsRudpFrame.build(PsRudpFrame.DATA, u16(consoleCounter) + response))
        val ack = receive().single()
        assertEquals(PsRudpFrame.ACK, ack.type)
        assertEquals(consoleCounter + 1, PsRudpFrame.u16(ack.data, 2))
        assertArrayEquals(byteArrayOf(0x00, 0x92.toByte()), ack.data.copyOfRange(4, 6))
        if (finish) reply(PsRudpFrame.build(PsRudpFrame.FINISH, ByteArray(0)))
        return Triple(session[1].data.copyOfRange(2, session[1].data.size), counters, ack.counter)
    }

    @Test fun exchangesShareOneCounterAndReturnTheResponse() {
        val results = LinkedBlockingQueue<Any>()
        val peer = thread(isDaemon = true) {
            results.put(runCatching { consoleExchange("HTTP/1.1 200 OK\r\n\r\nfirst".toByteArray(), 0x100, finish = true) }.getOrElse { it })
            results.put(runCatching { consoleExchange("HTTP/1.1 200 OK\r\n\r\nsecond".toByteArray(), 0x200, finish = false) }.getOrElse { it })
        }
        assertEquals("HTTP/1.1 200 OK\r\n\r\nfirst", String(rudp.exchange("one".toByteArray(), finish = true)))
        assertEquals("HTTP/1.1 200 OK\r\n\r\nsecond", String(rudp.exchange("two".toByteArray(), finish = false)))
        peer.join(5000)
        @Suppress("UNCHECKED_CAST")
        val first = results.poll(1, TimeUnit.SECONDS) as Triple<ByteArray, List<Int>, Int>
        @Suppress("UNCHECKED_CAST")
        val second = results.poll(1, TimeUnit.SECONDS) as Triple<ByteArray, List<Int>, Int>
        assertEquals("one", String(first.first))
        assertEquals("two", String(second.first))
        val c = first.second[0]
        assertTrue(c in 0x01FF..0x5FFE)
        // INIT carries the initial value, then each frame the next one; ACK carries the next unused value (clarifications 1-3)
        assertEquals(listOf(c, c + 1, c + 2), first.second)
        assertEquals(c + 3, first.third)
        assertEquals(listOf(c + 3, c + 4, c + 5), second.second)
        assertEquals(c + 6, second.third)
    }

    @Test fun ctrlMessagesAreKeptUntilAcknowledgedAndReceivedOnce() {
        val peer = thread(isDaemon = true) { consoleExchange("HTTP/1.1 200 OK\r\n\r\n".toByteArray(), 0x10, finish = false) }
        rudp.exchange("ctrl".toByteArray(), finish = false)
        peer.join(5000)
        rudp.startCtrl()
        val message = ByteBuffer.allocate(12).putInt(4).putShort(0x30).putShort(0).putInt(0x01020304).array()
        rudp.sendCtrl(message)
        val first = receive().single()
        assertEquals(PsRudpFrame.DATA, first.type)
        assertArrayEquals(message, first.data.copyOfRange(2, first.data.size))
        // Not acknowledged: sent again after 400 ms
        val again = receive().single()
        assertEquals(first.counter, again.counter)
        // A console frame of subtype 0x12 acknowledges it and carries a ctrl message at offset 8
        val ctrl = ByteBuffer.allocate(8).putInt(0).putShort(0x0033).putShort(0).array()
        val frame = PsRudpFrame.build(0x1230, u16(0x11) + u16(first.counter + 1) + ByteArray(4) + ctrl)
        reply(frame)
        assertArrayEquals(ctrl, rudp.receiveCtrl())
        val ack = receive().single()
        assertEquals(PsRudpFrame.ACK, ack.type)
        assertEquals(0x12, PsRudpFrame.u16(ack.data, 2))
        // The same frame again (a re-send) is acknowledged but not delivered twice; a 0x02 frame is delivered at offset 2
        reply(frame)
        val next = ByteBuffer.allocate(9).putInt(1).putShort(0x0034).putShort(0).put(7).array()
        reply(PsRudpFrame.build(PsRudpFrame.DATA, u16(0x12) + next))
        assertArrayEquals(next, rudp.receiveCtrl())
        // Released: no more re-sends of the first message
        console.soTimeout = 700
        val seen = ArrayList<PsRudpFrame>()
        try { while (true) seen += receive() } catch (_: java.net.SocketTimeoutException) {}
        assertTrue(seen.none { it.type == PsRudpFrame.DATA })
        // FINISH ends the channel
        reply(PsRudpFrame.build(PsRudpFrame.FINISH, ByteArray(0)))
        assertNull(rudp.receiveCtrl())
    }

    @Test fun ctrlMessagesWithAWrongLengthAreDropped() {
        val peer = thread(isDaemon = true) { consoleExchange("HTTP/1.1 200 OK\r\n\r\n".toByteArray(), 0x10, finish = false) }
        rudp.exchange("ctrl".toByteArray(), finish = false)
        peer.join(5000)
        rudp.startCtrl()
        reply(PsRudpFrame.build(PsRudpFrame.DATA, u16(0x11) + ByteBuffer.allocate(9).putInt(5).putShort(1).putShort(0).put(1).array()))
        val good = ByteBuffer.allocate(8).putInt(0).putShort(0x00FE).putShort(0).array()
        reply(PsRudpFrame.build(PsRudpFrame.DATA, u16(0x12) + good))
        assertArrayEquals(good, rudp.receiveCtrl())
    }
}
