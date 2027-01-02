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

/**
 * Scripted Takion console. All receives and worker results have bounded deadlines, generous for a loaded machine. The console listens
 * on an ephemeral port and the stream gets a socket connected to it: a fixed port is shared with concurrent test runs, which then
 * receive each other's datagrams.
 */
@RunWith(RobolectricTestRunner::class)
class PsStreamReliabilityLoopbackTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val peer = DatagramSocket(0, loopback).apply { soTimeout = WAIT_MS.toInt() }
    private val executor = Executors.newSingleThreadExecutor()
    private val rumbles = LinkedBlockingQueue<Pair<Int, Int>>()
    private val ended = LinkedBlockingQueue<String>()
    private val stream = PsStream(loopback, PsTarget.PS5_1, "test-session", RpCrypt.session(PsTarget.PS5_1, ByteArray(16), ByteArray(16)), PsStreamRequest(), object : PsStreamListener {
        override fun onRumble(left: Int, right: Int) { rumbles.add(left to right) }
        override fun onEnded(reason: String) { ended.add(reason) }
    }, connected = DatagramSocket().apply { connect(peer.localSocketAddress) })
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
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MS)
        while (System.nanoTime() < until) {
            val c = control()
            if (c.chunkType == PsTakionPackets.CHUNK_DATA && predicate(c)) return c
        }
        throw AssertionError("expected reliable data")
    }

    /** The start up to BANG; what it ends with (null: well) comes once the console has described the stream. */
    private fun begin(): java.util.concurrent.Future<Throwable?> {
        val started = executor.submit<Throwable?> { try { stream.start(); null } catch (e: Throwable) { e } }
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
        return started
    }

    private fun start() {
        val started = begin()
        val resolution = PsProtoWriter().uint(1, 1280).uint(2, 720).bytes(3, byteArrayOf(0, 0, 1, 0x40))
        send(data(0, PsProtoWriter().uint(1, PsMsg.STREAMINFO.toLong()).message(15, PsProtoWriter().message(1, resolution)).toByteArray()))
        assertNull(started.get(WAIT_MS, TimeUnit.MILLISECONDS))
        assertTrue(stream.alive)
    }

    private fun isHeartbeat(c: PsTakionPackets.Control) = runCatching { PsProtoMessage(body(c)).uint(1) == PsMsg.HEARTBEAT.toLong() }.getOrDefault(false)
    private fun tsnOf(c: PsTakionPackets.Control) = ByteBuffer.wrap(c.payload).int

    /** Waits until the stream has processed the ack of [sequence]; returns the TSN its next message gets. */
    private fun awaitAcked(sequence: Int): Int {
        val unacked = PsStream::class.java.getDeclaredField("unacked").apply { isAccessible = true }.get(stream) as Map<*, *>
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MS)
        while (unacked.containsKey(sequence)) {
            if (System.nanoTime() > until) throw AssertionError("ack of $sequence not processed")
            Thread.sleep(5)
        }
        val next = PsStream::class.java.getDeclaredField("sendTsn").apply { isAccessible = true }
        return synchronized(stream) { next.getInt(stream) }
    }

    @Test(timeout = 60_000) fun badMacDoesNotConsumeReliableSequenceAndDisconnectEndsStream() {
        start()
        val sequence = tsn++
        val valid = data(7, byteArrayOf(0, 10, 20), sequence)
        val bad = valid.copyOf().also { it[5] = (it[5].toInt() xor 1).toByte(); it[it.lastIndex] = 99 }
        send(bad)
        send(valid)
        // The valid packet is the synchronization barrier: if the bad one consumed its TSN this never arrives.
        assertEquals(10 to 20, rumbles.poll(WAIT_MS, TimeUnit.MILLISECONDS))
        assertTrue(rumbles.isEmpty())
        val disconnect = PsProtoWriter().uint(1, PsMsg.DISCONNECT.toLong()).message(10, PsProtoWriter().string(1, "Console ended session")).toByteArray()
        send(data(0, disconnect))
        assertEquals("Console ended session", ended.poll(WAIT_MS, TimeUnit.MILLISECONDS))
        // Closing emits its final reliable DISCONNECT before the socket is closed.
        nextData { runCatching { PsProtoMessage(body(it)).uint(1) == PsMsg.DISCONNECT.toLong() }.getOrDefault(false) }
    }

    @Test(timeout = 60_000) fun aConsoleThatEndsTheSessionBeforeItDescribesTheStreamFailsTheStart() {
        val started = begin()
        // The session is up: only the description is missing
        nextData(::isHeartbeat)
        send(data(0, PsProtoWriter().uint(1, PsMsg.DISCONNECT.toLong()).message(10, PsProtoWriter().string(1, "Server shutting down")).toByteArray()))
        assertEquals("Server shutting down", ended.poll(WAIT_MS, TimeUnit.MILLISECONDS))
        val end = started.get(WAIT_MS, TimeUnit.MILLISECONDS)
        assertTrue("the start ends with $end", end is PsException)
    }

    @Test(timeout = 60_000) fun unackedDataIsResentAndAnAckStopsResendsWhileHeartbeatContinues() {
        start()
        val payload = PsProtoWriter().uint(1, 123).string(99, "reliable-marker").toByteArray()
        stream.sendMessage(1, 0, payload)
        val first = nextData { body(it).contentEquals(payload) }
        val resend = nextData { body(it).contentEquals(payload) }
        assertArrayEquals(first.payload, resend.payload)
        val sequence = tsnOf(first)
        send(signed(PsTakionPackets.dataAck(ownTag, 0, sequence)))
        send(data(0, PsMsg.simple(PsMsg.HEARTBEAT)))
        val marker = awaitAcked(sequence)
        // Resends sent before the ack took effect may still be queued; they all precede the first heartbeat created after it
        val fresh = nextData { isHeartbeat(it) && tsnOf(it) - marker >= 0 }
        // Up to the next timed heartbeat, about five resend rounds later, nothing resends the acked message
        nextData {
            assertFalse("acked message resent", body(it).contentEquals(payload))
            isHeartbeat(it) && tsnOf(it) - tsnOf(fresh) > 0
        }
    }

    /** The console delivers in order: a message given up before the silence of 10 s opens a new session would hold back every later one. */
    @Test(timeout = 60_000) fun anOutageShorterThanTheReconnectLeavesNoHoleInTheMessages() {
        start()
        val payload = PsProtoWriter().uint(1, 123).string(99, "sent-into-the-outage").toByteArray()
        stream.sendMessage(1, 0, payload)
        val sequence = tsnOf(nextData { body(it).contentEquals(payload) })
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(OUTAGE_MS)
        while (System.nanoTime() < until) control()
        // Nothing was acknowledged so far; the ack of the one before it asks for exactly this one
        send(signed(PsTakionPackets.dataAck(ownTag, 0, sequence - 1)))
        awaitAcked(sequence - 1)
        peer.soTimeout = 100
        try { while (true) receive() } catch (_: SocketTimeoutException) {}
        peer.soTimeout = WAIT_MS.toInt()
        assertEquals(sequence, tsnOf(nextData { tsnOf(it) == sequence }))
    }

    @Test(timeout = 60_000) fun silentConsoleReceivesThreeInitAttemptsThenStartFails() {
        val started = executor.submit<Throwable?> { try { stream.start(); null } catch (e: Throwable) { e } }
        // The stream waits 5 s for each answer
        peer.soTimeout = 5000 + WAIT_MS.toInt()
        repeat(3) { assertEquals(PsTakionPackets.CHUNK_INIT, control().chunkType) }
        val failure = started.get(5000 + WAIT_MS, TimeUnit.MILLISECONDS)
        assertTrue(failure is PsException)
        assertEquals("no Takion INIT_ACK", failure!!.message)
    }

    private companion object {
        /** The bound on every wait for an event: met at once normally, long enough for a machine running other builds. */
        const val WAIT_MS = 15_000L
        /** Longer than 25 resends, shorter than the silence that opens a new session. */
        const val OUTAGE_MS = 7_000L
    }
}
