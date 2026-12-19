package com.limelight.ps

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.Base64

/** An HTTP-style response the console sends: status, headers (lower-case names), and whatever bytes followed the header. */
class PsHttpResponse(val status: Int, val headers: Map<String, String>, val rest: ByteArray) {
    fun header(name: String): String? = headers[name.lowercase()]
    val reason: Long? get() = header("RP-Application-Reason")?.let { it.removePrefix("0x").toLongOrNull(16) }
}

internal object PsHttp {
    /** Reads up to the blank line; the bytes already read past it are kept in [PsHttpResponse.rest]. */
    fun readResponse(input: InputStream): PsHttpResponse {
        val buf = ByteArrayOutputStream()
        val one = ByteArray(1)
        while (true) {
            if (input.read(one) < 0) throw java.io.EOFException("closed before the response header")
            buf.write(one[0].toInt())
            val b = buf.toByteArray()
            if (b.size >= 4 && b[b.size - 4] == '\r'.code.toByte() && b[b.size - 3] == '\n'.code.toByte() && b[b.size - 2] == '\r'.code.toByte() && b[b.size - 1] == '\n'.code.toByte()) break
            if (b.size > 16384) throw java.io.IOException("response header too long")
        }
        val lines = String(buf.toByteArray(), Charsets.ISO_8859_1).split("\r\n")
        val status = Regex("""^HTTP/1\.[01] (\d{3})""").find(lines.first())?.groupValues?.get(1)?.toInt() ?: throw java.io.IOException("bad status line: ${lines.first()}")
        val headers = lines.drop(1).mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
        return PsHttpResponse(status, headers, ByteArray(0))
    }

    fun readBody(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var n = 0
        while (n < length) { val r = input.read(out, n, length - n); if (r < 0) break; n += r }
        return out.copyOf(n)
    }
}

open class PsException(message: String, val reason: Long? = null, val httpStatus: Int? = null) : Exception(message) {
    /** Preserve the console's unsigned 32-bit reason across NvConnectionListener's signed Int API. */
    val stageErrorCode: Int get() = reason?.toInt() ?: -1

    /** A refused session will not be fixed by repeatedly waking the console. */
    val sessionRefused: Boolean get() = httpStatus == 403
}

/** Registration (3.3–3.5). Blocking; run it off the main thread while the console shows its pairing screen. */
object PsRegistrationClient {
    /** [searchPort]: the console's UDP search port, 9295; tests pass their own. */
    fun register(host: InetAddress, port: Int, target: PsTarget, accountId: ByteArray, pin: Int, searchPort: Int = 9295): PsRegisteredConsole {
        searchRegistration(host, target, searchPort)
        Thread.sleep(100)
        val request = PsRegistrationRequest(target, accountId, pin)
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 3000)
            socket.soTimeout = 3000
            socket.getOutputStream().apply { write(request.bytes()); flush() }
            val input = socket.getInputStream()
            val response = PsHttp.readResponse(input)
            if (response.status != 200) throw PsException("registration refused: ${PsRegistError.of(response.reason ?: 0)}", response.reason)
            val length = response.header("Content-Length")?.toIntOrNull() ?: throw PsException("registration answer without a length")
            return request.parseBody(PsHttp.readBody(input, length)) ?: throw PsException("registration answer is missing a key")
        }
    }

    /** SRC2/SRC3 to UDP [port] (9295), waits for RES2/RES3; a silent console has no pairing screen open. */
    private fun searchRegistration(host: InetAddress, target: PsTarget, port: Int) {
        val message = (if (target.ps5) "SRC3" else "SRC2").toByteArray(Charsets.US_ASCII) + 0.toByte()
        val answer = if (target.ps5) "RES3" else "RES2"
        DatagramSocket().use { s ->
            s.soTimeout = 3000
            s.send(DatagramPacket(message, message.size, host, port))
            val buf = ByteArray(1024)
            val until = System.currentTimeMillis() + 3000
            while (System.currentTimeMillis() < until) {
                val p = DatagramPacket(buf, buf.size)
                try { s.receive(p) } catch (_: SocketTimeoutException) { break }
                if (String(buf, 0, minOf(4, p.length), Charsets.US_ASCII) == answer) return
            }
        }
        throw PsException("the console does not answer: open Settings › System › Remote Play › Pair Device on it")
    }
}

/**
 * How the ctrl channel reaches the console: TCP on the LAN ([PsTcpCtrlTransport]), RUDP over the internet (ps/remote). Session init is
 * one request and its answer; the ctrl request's answer opens a channel that carries the binary ctrl messages (header ‖ body).
 */
interface PsCtrlTransport : AutoCloseable {
    /** host:port for the `Host` headers. */
    val hostHeader: String
    /** Extra steps of the local crypt counter right after the ctrl request is built (internet play on a PS5, 9.10). */
    val ctrlCounterSkip: Int get() = 0
    /** Sends the session init request; returns the console's answer (its header). */
    fun sessionInit(request: ByteArray): PsHttpResponse
    /** Sends the ctrl request; returns the answer, after which the channel stays open. */
    fun openCtrl(request: ByteArray): PsHttpResponse
    /** Sends one ctrl message. */
    fun write(message: ByteArray)
    /** The next ctrl message, or null when the channel ended. Blocks. */
    fun read(): ByteArray?
}

/** The LAN ctrl transport: a TCP connection per request to [port] (9295); the ctrl one is held for the whole session. */
class PsTcpCtrlTransport(private val host: InetAddress, private val port: Int) : PsCtrlTransport {
    @Volatile private var socket: Socket? = null
    override val hostHeader: String get() = "${host.hostAddress}:$port"

    private fun connect(): Socket {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), 5000)
        s.soTimeout = 5000
        return s
    }

    override fun sessionInit(request: ByteArray): PsHttpResponse = connect().use { s ->
        s.getOutputStream().apply { write(request); flush() }
        PsHttp.readResponse(s.getInputStream())
    }

    override fun openCtrl(request: ByteArray): PsHttpResponse {
        val s = connect()
        s.tcpNoDelay = true
        try {
            s.getOutputStream().apply { write(request); flush() }
            val r = PsHttp.readResponse(s.getInputStream())
            // The held ctrl connection waits for messages without a time-out (heartbeats keep it alive); set once, not per read
            if (r.status == 200) { s.soTimeout = 0; socket = s } else s.close()
            return r
        } catch (e: Exception) { s.close(); throw e }
    }

    override fun write(message: ByteArray) { socket?.getOutputStream()?.apply { write(message); flush() } }

    override fun read(): ByteArray? {
        val s = socket ?: return null
        val input = s.getInputStream()
        val header = PsHttp.readBody(input, 8)
        if (header.size < 8) return null
        val length = ByteBuffer.wrap(header).int
        return header + PsHttp.readBody(input, length)
    }

    override fun close() { runCatching { socket?.close() }; socket = null }
}

/**
 * The ctrl channel (4.1–4.5): session init for the nonce, then the ctrl request and its binary messages. Holds the [transport] for
 * the whole session; [readLoop] answers heartbeats and reports the session id.
 */
class PsCtrl(private val transport: PsCtrlTransport, val console: PsRegisteredConsole, private val codec: PsCodec) : AutoCloseable {
    constructor(host: InetAddress, port: Int, console: PsRegisteredConsole, codec: PsCodec) : this(PsTcpCtrlTransport(host, port), console, codec)

    lateinit var crypt: RpCrypt
        private set
    private var opened = false
    private var localCounter = 0L
    private var remoteCounter = 0L
    var serverType: Int = -1
        private set

    /** Session init then ctrl; returns after the console accepted the ctrl request. */
    fun open(did: ByteArray = PsSession.newDid()) {
        val target = console.target
        val host = transport.hostHeader
        val initPath = if (target.pre10) "/sce/rp/session" else "${target.sessionPrefix}init"
        val init = "GET $initPath HTTP/1.1\r\nHost: $host\r\nUser-Agent: remoteplay Windows\r\nConnection: close\r\nContent-Length: 0\r\n" +
            "RP-Registkey: ${PsSession.registKeyHeader(console.registKey)}\r\nRp-Version: ${target.rpVersion}\r\n\r\n"
        val nonce = transport.sessionInit(init.toByteArray(Charsets.US_ASCII)).let { r ->
            if (r.status != 200) throw PsException("session refused (${r.status}, reason ${r.reason?.toString(16)}, version ${r.header("RP-Version")})", r.reason, r.status)
            Base64.getDecoder().decode(r.header("RP-Nonce") ?: throw PsException("no nonce")).also { if (it.size != 16) throw PsException("nonce size ${it.size}") }
        }
        crypt = RpCrypt.session(target, nonce, console.morning)
        Thread.sleep(10)
        val (headers, next) = PsSession.ctrlHeaders(crypt, console.registKey, did, codec)
        localCounter = next + transport.ctrlCounterSkip
        val values = headers.toMap()
        val path = if (target.pre10) "/sce/rp/session/ctrl" else "${target.sessionPrefix}ctrl"
        val head = buildString {
            append("GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: remoteplay Windows\r\nConnection: keep-alive\r\nContent-Length: 0\r\n")
            append("RP-Auth: ${values["RP-Auth"]}\r\nRP-Version: ${target.rpVersion}\r\nRP-Did: ${values["RP-Did"]}\r\nRP-ControllerType: 3\r\nRP-ClientType: 11\r\n")
            append("RP-OSType: ${values["RP-OSType"]}\r\nRP-ConPath: 1\r\n")
            if (target.ps5) append("RP-PadProcNo: 3\r\n")
            values["RP-StartBitrate"]?.let { append("RP-StartBitrate: $it\r\n") }
            values["RP-StreamingType"]?.let { append("RP-StreamingType: $it\r\n") }
            append("\r\n")
        }
        val r = transport.openCtrl(head.toByteArray(Charsets.US_ASCII))
        if (r.status != 200) { transport.close(); throw PsException("ctrl refused (${r.status}, reason ${r.reason?.toString(16)})", r.reason, r.status) }
        r.header("RP-Server-Type")?.let { serverType = u(crypt.decrypt(0, Base64.getDecoder().decode(it))[0]); remoteCounter = 1 }
        if (r.header("RP-Prohibit") == "1") { transport.close(); throw PsException("this content cannot be streamed") }
        opened = true
    }

    fun send(type: Int, payload: ByteArray = ByteArray(0)) {
        synchronized(this) {
            if (!opened) return
            val body = if (payload.isEmpty()) payload else crypt.encrypt(localCounter++, payload)
            transport.write(ByteBuffer.allocate(8 + body.size).putInt(body.size).putShort(type.toShort()).putShort(0).put(body).array())
        }
    }

    /** Reads ctrl messages until the channel closes. Heartbeats are answered here; everything else goes to [onMessage]. */
    fun readLoop(onMessage: (type: Int, payload: ByteArray) -> Unit) {
        if (!opened) return
        while (true) {
            val message = transport.read() ?: return
            if (message.size < 8) return
            val b = ByteBuffer.wrap(message)
            b.int
            val type = b.short.toInt() and 0xFFFF
            val raw = message.copyOfRange(8, message.size)
            val payload = if (raw.isEmpty()) raw else crypt.decrypt(remoteCounter++, raw)
            if (type == HEARTBEAT_REQ) send(HEARTBEAT_REP) else onMessage(type, payload)
        }
    }

    override fun close() { opened = false; runCatching { transport.close() } }

    companion object {
        const val SESSION_ID = 0x0033
        const val HEARTBEAT_REQ = 0x00FE
        const val HEARTBEAT_REP = 0x01FE
        const val LOGIN_PIN_REQ = 0x0004
        const val LOGIN = 0x0005
        const val GOTO_BED = 0x0050
        const val MIC_TOGGLE = 0x0036
        const val MIC_CONNECT = 0x0030
        const val DISPLAY_DEVICES = 0x0910
        const val ENABLE_DUALSENSE = 0x0013
        const val DUALSENSE_CONNECT = 0x0011

        /** The session id payload: byte 0 is a marker, then the ASCII id (4.5). */
        fun sessionId(payload: ByteArray): String = String(payload, 1, payload.size - 1, Charsets.US_ASCII).trimEnd('\u0000')
    }
}
