package com.limelight.ps

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The console's end of a stream on this computer alone: it answers the handshake with its own keys, describes the stream and keeps what it hears. */
internal class FakePs5(private val crypt: RpCrypt, private val describes: Boolean = true) : AutoCloseable {
    private val loopback = InetAddress.getLoopbackAddress()
    private val peer = DatagramSocket(0, loopback)
    private val tag = 0x12345678
    private var tsn = tag
    private var position = 0L
    private lateinit var client: InetSocketAddress
    private var clientTag = 0
    @Volatile private var signs: PsGkCrypt? = null
    @Volatile private var reads: PsGkCrypt? = null
    private val parts = java.io.ByteArrayOutputStream()
    private var dataType = 0
    private val known = HashSet<Int>()

    /** Messages by their id, with the message. */
    val messages = LinkedBlockingQueue<Pair<Int, PsProtoMessage>>()
    /** Button events, newest first, each packet's as they came: the first byte pair says which. */
    val buttons = LinkedBlockingQueue<ByteArray>()
    val sticks = LinkedBlockingQueue<ByteArray>()
    val microphone = LinkedBlockingQueue<ByteArray>()

    /** The app's socket to this console, as internet play hands it over. */
    fun socket() = DatagramSocket().apply { connect(peer.localSocketAddress) }

    private val worker = thread(isDaemon = true, name = "fake-ps5") {
        val buffer = ByteArray(8192)
        while (!peer.isClosed) {
            val p = DatagramPacket(buffer, buffer.size)
            try { peer.receive(p) } catch (_: Exception) { break }
            client = p.socketAddress as InetSocketAddress
            val d = buffer.copyOf(p.length)
            if (d.isEmpty()) continue
            when (d[0].toInt() and 0xf) {
                0 -> PsTakionPackets.parseControl(d)?.let(::control)
                1 -> buttons += opened(d, 12, 4)
                6 -> sticks += opened(d, 12, 4)
                3 -> microphone += opened(d, 0x14, 0x0E)
            }
        }
    }

    private fun opened(d: ByteArray, header: Int, at: Int): ByteArray =
        d.copyOfRange(header, d.size).also { reads!!.apply(it, 0, it.size, (ByteBuffer.wrap(d).getInt(at).toLong() and 0xffffffffL) + 16) }

    private fun send(d: ByteArray) = peer.send(DatagramPacket(d, d.size, client))

    private fun control(c: PsTakionPackets.Control) {
        when (c.chunkType) {
            PsTakionPackets.CHUNK_INIT -> {
                clientTag = ByteBuffer.wrap(c.payload).int
                send(PsTakionPackets.control(clientTag, 0, PsTakionPackets.CHUNK_INIT_ACK, 0, ByteBuffer.allocate(48).putInt(tag).array()))
            }
            PsTakionPackets.CHUNK_COOKIE -> send(PsTakionPackets.control(clientTag, 0, PsTakionPackets.CHUNK_COOKIE_ACK, 0, ByteArray(0)))
            PsTakionPackets.CHUNK_DATA -> {
                val seq = ByteBuffer.wrap(c.payload).int
                reliable(PsTakionPackets.dataAck(clientTag, 0, seq))
                if (!known.add(seq)) return
                val first = parts.size() == 0
                parts.write(c.payload, if (first) 9 else 8, c.payload.size - if (first) 9 else 8)
                if (first) dataType = c.payload[8].toInt()
                if (c.flags and 1 == 0) return
                val message = PsProtoMessage(parts.toByteArray()); parts.reset()
                if (dataType == 0) said(message)
            }
        }
    }

    private fun said(m: PsProtoMessage) {
        val type = m.uint(1)?.toInt() ?: 0
        if (type == PsMsg.BIG && signs == null) {
            val big = checkNotNull(m.message(2))
            val ecdh = PsEcdh()
            val handshakeKey = handshakeKey(big)
            val secret = ecdh.sharedSecret(checkNotNull(big.bytes(5)))
            message(PsProtoWriter().uint(1, PsMsg.BANG.toLong()).message(3, PsProtoWriter().bool(3, true).bool(4, true).bytes(8, ecdh.publicKey)))
            signs = PsGkCrypt(3, handshakeKey, secret)
            reads = PsGkCrypt(2, handshakeKey, secret)
        }
        messages += type to m
        // The app has its keys once it talks again
        if (type == PsMsg.HEARTBEAT && describes && !described) { described = true; describe() }
    }

    private var described = false

    /** The key both sides take the stream's keys from, out of the encrypted launch specification. */
    private fun handshakeKey(big: PsProtoMessage): ByteArray {
        val spec = Base64.getDecoder().decode(big.string(3))
        val keystream = crypt.encrypt(0, ByteArray(spec.size))
        val json = String(ByteArray(spec.size) { (spec[it].toInt() xor keystream[it].toInt()).toByte() }, Charsets.UTF_8).also { launch = it }
        return Base64.getDecoder().decode(json.substringAfter("\"handshakeKey\":\"").substringBefore('"'))
    }

    /** What the app asked for, in the clear. */
    @Volatile var launch = ""
        private set

    fun describe(vararg sizes: Pair<Int, Int> = arrayOf(1280 to 720, 960 to 540)) {
        val info = PsProtoWriter()
        for ((w, h) in sizes) info.message(1, PsProtoWriter().uint(1, w.toLong()).uint(2, h.toLong()).bytes(3, header(w)))
        message(PsProtoWriter().uint(1, PsMsg.STREAMINFO.toLong()).message(15, info))
    }

    /** H.264 parameter sets that tell which size they are for. */
    fun header(width: Int) = START + byteArrayOf(0x67, (width / 10).toByte()) + START + byteArrayOf(0x68, (width / 10).toByte())

    private fun reliable(d: ByteArray) {
        signs?.let { it.gmac(d.copyOf().also { c -> for (i in 5 until 13) c[i] = 0 }, 0).copyInto(d, 5) }
        send(d)
    }

    fun data(type: Int, body: ByteArray) = reliable(PsTakionPackets.control(clientTag, 0, PsTakionPackets.CHUNK_DATA, 1, PsTakionPackets.dataPayload(tsn++, 1, type, body)))
    fun message(m: PsProtoWriter) = data(0, m.toByteArray())

    /** An AV datagram: [word] is its unit word, [last] the byte before the payload. */
    private fun av(type: Int, frame: Int, word: Int, start: Int, last: Int, payload: ByteArray) {
        val gk = signs!!
        val at = position
        position += (payload.size + 31) / 16 * 16
        val body = payload.copyOf().also { gk.apply(it, 0, it.size, at + 16) }
        val d = ByteBuffer.allocate(start + body.size).apply {
            put(type.toByte()); putShort(frame.toShort()); putShort(frame.toShort()); putInt(word); put(0); putInt(0); putInt(at.toInt())
            position(start - 1); put(last.toByte()); put(body)
        }.array()
        gk.gmac(d, at).copyInto(d, 0x0A)
        send(d)
    }

    /** A picture of adaptive profile [profile] in as many packets as [pieces], of which [missing] never come. */
    fun picture(index: Int, picture: ByteArray, profile: Int = 0, pieces: Int = 1, missing: Set<Int> = emptySet()) {
        val size = (picture.size + pieces - 1) / pieces
        for (i in 0 until pieces) {
            if (i in missing) continue
            val piece = picture.copyOfRange(minOf(i * size, picture.size), minOf((i + 1) * size, picture.size))
            val short = size - piece.size
            av(2, index, (i shl 21) or ((pieces - 1) shl 10), 0x15, profile shl 5, byteArrayOf((short shr 8).toByte(), short.toByte()) + piece)
        }
    }

    fun sound(index: Int, opus: ByteArray) = av(3, index, (opus.size shl 8) or 1, 0x14, 0, opus)
    fun haptics(index: Int, pcm: ByteArray) = av(3, index, 0, 0x14, 2, pcm)

    /** The next message of [type], whatever else came before it. */
    fun heard(type: Int, seconds: Long = 10): PsProtoMessage {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (true) {
            val (id, m) = messages.poll(until - System.nanoTime(), TimeUnit.NANOSECONDS) ?: throw AssertionError("the console never heard message $type")
            if (id == type) return m
        }
    }

    override fun close() { peer.close(); worker.join(2000) }

    companion object { val START = byteArrayOf(0, 0, 0, 1) }
}

/** The console's ctrl channel: takes the session, gives its id and keeps every message in the clear. */
internal class FakeCtrl(private val console: PsRegisteredConsole, private val refuses: Int? = null) : PsCtrlTransport {
    private val nonce = ByteArray(16) { (it * 3).toByte() }
    val crypt = RpCrypt.session(console.target, nonce, console.morning)
    private val incoming = LinkedBlockingQueue<ByteArray>()
    val told = LinkedBlockingQueue<Int>()
    @Volatile var closed = false
    override val hostHeader = "console"
    override fun sessionInit(request: ByteArray) = if (refuses == null) PsHttpResponse(200, mapOf("rp-nonce" to Base64.getEncoder().encodeToString(nonce)), ByteArray(0))
        else PsHttpResponse(403, mapOf("rp-application-reason" to refuses.toString(16)), ByteArray(0))
    override fun openCtrl(request: ByteArray): PsHttpResponse {
        val body = crypt.encrypt(0, byteArrayOf(0) + "session-1".toByteArray())
        incoming += ByteBuffer.allocate(8 + body.size).putInt(body.size).putShort(PsCtrl.SESSION_ID.toShort()).putShort(0).put(body).array()
        return PsHttpResponse(200, emptyMap(), ByteArray(0))
    }
    override fun write(message: ByteArray) { told += ByteBuffer.wrap(message, 4, 2).short.toInt() }
    override fun read(): ByteArray? = incoming.take().takeIf { it.isNotEmpty() }
    override fun close() { closed = true; incoming += ByteArray(0) }
}
