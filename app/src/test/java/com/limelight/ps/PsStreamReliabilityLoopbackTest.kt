package com.limelight.ps

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Scripted Takion console. All receives and worker results have bounded deadlines. */
@RunWith(RobolectricTestRunner::class)
class PsStreamReliabilityLoopbackTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val peer = DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(loopback, 9296)); soTimeout = 2500 }
    private val executor = Executors.newSingleThreadExecutor()
    private val rumbles = LinkedBlockingQueue<Pair<Int, Int>>()
    private val ended = LinkedBlockingQueue<String>()
    private val stream = PsStream(loopback, PsTarget.PS5_1, "test-session", RpCrypt.session(PsTarget.PS5_1, ByteArray(16), ByteArray(16)), PsStreamRequest(), object : PsStreamListener {
        override fun onRumble(left: Int, right: Int) { rumbles.add(left to right) }
        override fun onEnded(reason: String) { ended.add(reason) }
    })
    private lateinit var client: InetSocketAddress
    private var ownTag = 0
    private val consoleTag = 0x12345678
    private var tsn = consoleTag
    private lateinit var auth: PsGkCrypt

    @After fun close() { stream.close(); peer.close(); executor.shutdownNow() }

    private fun receive(): ByteArray {
        val bytes = ByteArray(8192)
        val p = DatagramPacket(bytes, bytes.size)
        peer.receive(p)
        client = p.socketAddress as InetSocketAddress
        return bytes.copyOf(p.length)
    }
    private fun control(): PsTakionPackets.Control {
        while (true) PsTakionPackets.parseControl(receive())?.let { return it }
    }
    private fun send(bytes: ByteArray) { peer.send(DatagramPacket(bytes, bytes.size, client)) }
    private fun signed(bytes: ByteArray): ByteArray {
        val copy = bytes.copyOf()
        for (i in 5 until 13) copy[i] = 0
        auth.gmac(copy, 0).copyInto(bytes, 5)
        return bytes
    }
    private fun data(type: Int, body: ByteArray, sequence: Int = tsn++) = signed(PsTakionPackets.control(ownTag, 0, PsTakionPackets.CHUNK_DATA, 1, PsTakionPackets.dataPayload(sequence, 1, type, body)))
    private fun body(c: PsTakionPackets.Control) = c.payload.copyOfRange(9, c.payload.size)
    private fun nextData(predicate: (PsTakionPackets.Control) -> Boolean): PsTakionPackets.Control {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (System.nanoTime() < until) {
            val c = control()
            if (c.chunkType == PsTakionPackets.CHUNK_DATA && predicate(c)) return c
        }
        throw AssertionError("expected reliable data")
    }

    private fun start() {
        val started = executor.submit { stream.start() }
        val init = control()
        assertEquals(PsTakionPackets.CHUNK_INIT, init.chunkType)
        ownTag = ByteBuffer.wrap(init.payload).int
        send(PsTakionPackets.control(ownTag, 0, PsTakionPackets.CHUNK_INIT_ACK, 0, ByteBuffer.allocate(48).putInt(consoleTag).array()))
        assertEquals(PsTakionPackets.CHUNK_COOKIE, control().chunkType)
        send(PsTakionPackets.control(ownTag, 0, PsTakionPackets.CHUNK_COOKIE_ACK, 0, ByteArray(0)))
        val big = nextData { it.flags and 1 != 0 }
        send(PsTakionPackets.dataAck(ownTag, 0, ByteBuffer.wrap(big.payload).int))
        val ecdh = PsEcdh()
        val publicKey = PsStream::class.java.getDeclaredField("ecdh").apply { isAccessible = true }.get(stream) as PsEcdh
        val key = PsStream::class.java.getDeclaredField("handshakeKey").apply { isAccessible = true }.get(stream) as ByteArray
        auth = PsGkCrypt(3, key, ecdh.sharedSecret(publicKey.publicKey))
        val bang = PsProtoWriter().uint(1, PsMsg.BANG.toLong()).message(3, PsProtoWriter().bool(3, true).bool(4, true).bytes(8, ecdh.publicKey)).toByteArray()
        // BANG itself precedes installation of the authentication keys.
        send(PsTakionPackets.control(ownTag, 0, PsTakionPackets.CHUNK_DATA, 1, PsTakionPackets.dataPayload(tsn++, 1, 0, bang)))
        started.get(3, TimeUnit.SECONDS)
        assertTrue(stream.alive)
    }

    @Test fun badMacDoesNotConsumeReliableSequenceAndDisconnectEndsStream() {
        start()
        val sequence = tsn++
        val valid = data(7, byteArrayOf(0, 10, 20), sequence)
        val bad = valid.copyOf().also { it[5] = (it[5].toInt() xor 1).toByte(); it[it.lastIndex] = 99 }
        send(bad)
        send(valid)
        // The valid packet is the synchronization barrier: if the bad one consumed its TSN this never arrives.
        assertEquals(10 to 20, rumbles.poll(3, TimeUnit.SECONDS))
        assertTrue(rumbles.isEmpty())
        val disconnect = PsProtoWriter().uint(1, PsMsg.DISCONNECT.toLong()).message(10, PsProtoWriter().string(1, "Console ended session")).toByteArray()
        send(data(0, disconnect))
        assertEquals("Console ended session", ended.poll(3, TimeUnit.SECONDS))
        // Closing emits its final reliable DISCONNECT before the socket is closed.
        nextData { runCatching { PsProtoMessage(body(it)).uint(1) == PsMsg.DISCONNECT.toLong() }.getOrDefault(false) }
    }

    @Test fun unackedDataIsResentAndAnAckStopsResendsWhileHeartbeatContinues() {
        start()
        val payload = PsProtoWriter().uint(1, 123).string(99, "reliable-marker").toByteArray()
        stream.sendMessage(1, 0, payload)
        val first = nextData { body(it).contentEquals(payload) }
        val resend = nextData { body(it).contentEquals(payload) }
        assertArrayEquals(first.payload, resend.payload)
        val sequence = ByteBuffer.wrap(first.payload).int
        send(signed(PsTakionPackets.dataAck(ownTag, 0, sequence)))
        send(data(0, PsMsg.simple(PsMsg.HEARTBEAT)))
        // Wait for a later timed heartbeat, checking every intervening datagram for unwanted retransmission.
        nextData {
            assertFalse("acked message resent", body(it).contentEquals(payload))
            runCatching { PsProtoMessage(body(it)).uint(1) == PsMsg.HEARTBEAT.toLong() }.getOrDefault(false)
        }
    }

    @Test fun silentConsoleReceivesThreeInitAttemptsThenStartFails() {
        val started = executor.submit<Throwable?> { try { stream.start(); null } catch (e: Throwable) { e } }
        peer.soTimeout = 6000
        repeat(3) { assertEquals(PsTakionPackets.CHUNK_INIT, control().chunkType) }
        val failure = started.get(6, TimeUnit.SECONDS)
        assertTrue(failure is PsException)
        assertEquals("no Takion INIT_ACK", failure!!.message)
    }
}
