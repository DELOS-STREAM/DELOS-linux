package com.limelight.ps

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException
import java.nio.ByteBuffer

/**
 * The network test before a PlayStation stream against a scripted console on an ephemeral loopback port (a fixed one is shared with
 * concurrent test runs, which then receive each other's datagrams): the measured inbound MTU is the
 * largest size the console sends, and a console that never answers gives the spec's fallback so the stream still starts.
 */
@RunWith(RobolectricTestRunner::class)
class PsSenkushaLoopbackTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private lateinit var peer: DatagramSocket
    private val consoleTag = 0x11223344

    @Before fun bind() {
        peer = DatagramSocket(0, loopback).apply { soTimeout = 10000 }
        socket = DatagramSocket().apply { connect(peer.localSocketAddress) }
    }

    @After fun unbind() { peer.close(); socket.close() }

    /** The client's socket, connected to [peer] and passed in (an external socket stays open after the run). */
    private lateinit var socket: DatagramSocket

    /** A console whose path takes at most [consoleMtu] bytes towards the client. */
    private fun console(consoleMtu: Int) = Thread {
        try {
            val buf = ByteArray(0x19000)
            var client: InetSocketAddress? = null
            var ownTag = 0
            var tsn = consoleTag
            fun send(d: ByteArray) = peer.send(DatagramPacket(d, d.size, client))
            fun message(body: ByteArray) = send(PsTakionPackets.control(ownTag, 0, PsTakionPackets.CHUNK_DATA, 1,
                PsTakionPackets.dataPayload(tsn++, 1, 0, body)))
            while (true) {
                val p = DatagramPacket(buf, buf.size)
                peer.receive(p)
                client = p.socketAddress as InetSocketAddress
                val d = buf.copyOf(p.length)
                if ((d[0].toInt() and 0x0F) == 3) { send(d); continue }   // echo a ping as its pong
                val c = PsTakionPackets.parseControl(d) ?: continue
                when (c.chunkType) {
                    PsTakionPackets.CHUNK_INIT -> {
                        ownTag = ByteBuffer.wrap(c.payload).int
                        val ack = ByteBuffer.allocate(48).putInt(consoleTag).array().also { for (i in 16 until 48) it[i] = i.toByte() }
                        send(PsTakionPackets.control(ownTag, 0, PsTakionPackets.CHUNK_INIT_ACK, 0, ack))
                    }
                    PsTakionPackets.CHUNK_COOKIE -> send(PsTakionPackets.control(ownTag, 0, PsTakionPackets.CHUNK_COOKIE_ACK, 0, ByteArray(0)))
                    PsTakionPackets.CHUNK_DATA -> {
                        send(PsTakionPackets.dataAck(ownTag, 0, ByteBuffer.wrap(c.payload).int))
                        val m = PsProtoMessage(c.payload.copyOfRange(9, c.payload.size))
                        when (m.uint(1)?.toInt()) {
                            PsMsg.TAKIONPROTOCOLREQUEST -> message(PsProtoWriter().uint(1, PsMsg.TAKIONPROTOCOLREQUESTACK.toLong()).toByteArray())
                            PsMsg.BIG -> message(PsProtoWriter().uint(1, PsMsg.BANG.toLong()).toByteArray())
                            PsMsg.SENKUSHA -> {
                                val s = m.message(14)!!
                                when (s.uint(1)?.toInt()) {
                                    1 -> {   // MTU in: a video packet of the asked size, if the path takes it
                                        val probe = s.message(3)!!
                                        val size = probe.uint(2)!!.toInt()
                                        if (size <= consoleMtu) {
                                            val v = ByteArray(size)
                                            v[0] = 2
                                            val id = probe.uint(1)!!.toInt()
                                            v[3] = (id shr 8).toByte(); v[4] = id.toByte()
                                            send(v)
                                        }
                                    }
                                    4 -> if (s.message(5)?.uint(1) == 1L) message(PsMsg.senkusha(4, 5, PsProtoWriter().uint(1, 1)))
                                }
                            }
                            PsMsg.DISCONNECT -> return@Thread
                        }
                    }
                }
            }
        } catch (_: SocketException) {
        }
    }.apply { isDaemon = true; start() }

    @Test fun theInboundMtuIsTheLargestSizeTheConsoleDelivers() {
        console(1200)
        val network = PsSenkusha(loopback, socket).run()
        assertTrue(network.measured)
        assertEquals(1200, network.mtuIn)
        assertTrue(network.mtuOut in 576..1454)
        assertTrue(network.rttMs >= 1)
    }

    @Test fun aSilentConsoleGivesTheFallback() {
        assertEquals(PsNetwork.FALLBACK, PsSenkusha(loopback, socket).run())
    }
}
