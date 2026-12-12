package com.limelight.ps.remote

import com.limelight.ps.PsException
import com.limelight.ps.PsLog
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.SecureRandom
import kotlin.concurrent.thread

/** What one connection keeps for both holes (9.8, clarification 7): our sid, our hashed id, and the OFFER/ACCEPT request ids. */
class PsPunchIds(rng: SecureRandom = SecureRandom()) {
    val sid: Int = rng.nextInt(0x10000)
    val hashedId: ByteArray = ByteArray(20).also { rng.nextBytes(it) }
    private var reqId = 0
    /** 1, 2, 3, … for each OFFER or ACCEPT we send (9.6). */
    @Synchronized fun nextReqId(): Int = ++reqId
}

/** The signalling channel a hole punch talks through (PSN session messages, 9.6). */
interface PsnSignal {
    fun send(message: PsnSessionMessage)
    /** The first unconsumed console message [wanted] accepts, consumed; throws [PsException] after [timeoutMs]. */
    fun await(timeoutMs: Long, what: String, wanted: (PsnSessionMessage) -> Boolean): PsnSessionMessage
}

/** Our candidates for one hole (9.7) and the two addresses ACCEPT may name. */
class PsOurCandidates(val offer: List<PsCandidate>) {
    val local: PsCandidate get() = offer.first { it.type == PsCandidate.Type.LOCAL }
    val static: PsCandidate get() = offer.firstOrNull { it.type == PsCandidate.Type.STATIC } ?: local

    companion object {
        /**
         * The OFFER list for a socket bound to [port] on [lanAddress] (9.7 table): with UPnP's external address, or with STUN's
         * [mapped] address and the NAT's [increment] (0: endpoint-independent; null: unknown, treated as 0).
         */
        fun build(port: Int, lanAddress: String, upnpExternal: String? = null, mapped: InetSocketAddress? = null, increment: Int? = 0): PsOurCandidates {
            val local = PsCandidate(PsCandidate.Type.LOCAL, lanAddress, port)
            if (upnpExternal != null) return PsOurCandidates(listOf(PsCandidate(PsCandidate.Type.STATIC, upnpExternal, port), local))
            if (mapped == null) return PsOurCandidates(listOf(local))
            val ip = mapped.address.hostAddress!!
            val static = PsCandidate(PsCandidate.Type.STATIC, ip, port)
            val inc = increment ?: 0
            return PsOurCandidates(when {
                mapped.port == port && inc == 0 -> listOf(static, local)
                inc == 0 -> listOf(PsCandidate(PsCandidate.Type.STUN, ip, mapped.port), static, local)
                else -> (1..PREDICTED).map { k -> PsCandidate(PsCandidate.Type.STUN, ip, wrap(mapped.port + k * inc)) } + listOf(static, local)
            })
        }

        /** A predicted port past 65535 wraps to just above 1024 (9.7). */
        internal fun wrap(port: Int): Int = when {
            port > 65535 -> 1024 + (port - 65536)
            port <= 1024 -> 65536 - (1024 - port) - 1
            else -> port
        }

        private const val PREDICTED = 8
    }
}

/** The 88-byte connectivity check packets (9.8 table). */
object PsCheckPacket {
    const val SIZE = 88
    const val REQUEST = 0x06000000
    const val RESPONSE = 0x07000000

    fun request(senderHashedId: ByteArray, peerHashedId: ByteArray, senderSid: Int, peerSid: Int, requestId: ByteArray): ByteArray =
        base(REQUEST, senderHashedId, peerHashedId, senderSid, peerSid, requestId).array()

    /** The answer to a REQUEST from [from]: its request id, and the XOR-mapped address the request came from. */
    fun response(senderHashedId: ByteArray, peerHashedId: ByteArray, senderSid: Int, peerSid: Int, requestId: ByteArray, from: InetSocketAddress): ByteArray {
        val b = base(RESPONSE, senderHashedId, peerHashedId, senderSid, peerSid, requestId)
        val ip = (from.address as? Inet4Address)?.address ?: ByteArray(4)
        val sids = byteArrayOf((senderSid ushr 8).toByte(), senderSid.toByte(), (peerSid ushr 8).toByte(), peerSid.toByte())
        for (i in 0 until 4) b.put(0x50 + i, (sids[i].toInt() xor ip[i].toInt()).toByte())
        b.putShort(0x54, ((senderSid xor from.port) and 0xFFFF).toShort())
        return b.array()
    }

    private fun base(kind: Int, senderHashedId: ByteArray, peerHashedId: ByteArray, senderSid: Int, peerSid: Int, requestId: ByteArray): ByteBuffer {
        require(senderHashedId.size == 20 && peerHashedId.size == 20 && requestId.size == 5)
        val bytes = ByteArray(SIZE)
        senderHashedId.copyInto(bytes, 0x04)
        peerHashedId.copyInto(bytes, 0x24)
        requestId.copyInto(bytes, 0x4B)
        val b = ByteBuffer.wrap(bytes)
        b.putInt(0, kind)
        b.putShort(0x44, senderSid.toShort())
        b.putShort(0x46, peerSid.toShort())
        return b
    }

    fun kind(packet: ByteArray, length: Int): Int? = if (length == SIZE) ByteBuffer.wrap(packet).getInt(0) else null
    fun requestId(packet: ByteArray): ByteArray = packet.copyOfRange(0x4B, 0x50)
}

/**
 * One hole (9.8, run for ctrl and for data): the OFFER/RESULT exchange, the connectivity checks on [socket] (bound, not
 * connected), the choice, ACCEPT, and the answers to the console's checks around it. On return [socket] is connected to the console.
 */
class PsHolePunch(
    private val socket: DatagramSocket,
    private val ids: PsPunchIds,
    private val ours: PsOurCandidates,
    private val signal: PsnSignal,
    private val accountId: String,
    private val rng: SecureRandom = SecureRandom(),
) {
    private var consoleSid = 0
    private var consoleHashedId = ByteArray(20)

    /** Runs the whole hole; returns the console's address the socket is connected to. */
    fun run(signalTimeoutMs: Long = SIGNAL_MS): InetSocketAddress {
        // 2-3: the console's OFFER (acknowledged by the signal), then ours and its RESULT
        val offer = signal.await(signalTimeoutMs, "console OFFER") { it.action == PsnSessionMessage.OFFER }
        consoleSid = offer.sid
        consoleHashedId = offer.hashedId ?: ByteArray(20)
        val ourOffer = PsnSessionMessage(PsnSessionMessage.OFFER, ids.nextReqId(), sid = ids.sid, peerSid = consoleSid, natType = 2,
            candidates = ours.offer, localHashedId = java.util.Base64.getEncoder().encodeToString(ids.hashedId), accountId = accountId)
        signal.send(ourOffer)
        signal.await(signalTimeoutMs, "RESULT for our OFFER") { it.action == PsnSessionMessage.RESULT && it.reqId == ourOffer.reqId }
        // 4-5: checks
        val (chosen, address) = check(offer.candidates)
        PsLog.i(TAG, "hole: ${chosen.type} candidate answered")
        socket.connect(address)
        val responder = Responder().also { it.start() }
        try {
            responder.awaitQuiet(QUIET_MS, QUIET_MAX_MS) // 6
            // 7-8: ACCEPT with our mapped address
            val mine = if (chosen.type == PsCandidate.Type.LOCAL || (chosen.type == PsCandidate.Type.DERIVED && private(chosen.addr))) ours.local else ours.static
            val accept = PsnSessionMessage(PsnSessionMessage.ACCEPT, ids.nextReqId(), sid = ids.sid, peerSid = consoleSid, natType = 0,
                candidates = listOf(chosen.copy(mappedAddr = mine.addr, mappedPort = mine.port)), accountId = accountId)
            signal.send(accept)
            signal.await(signalTimeoutMs, "console ACCEPT") { it.action == PsnSessionMessage.ACCEPT }
            responder.awaitQuiet(QUIET_MS, QUIET_MAX_MS) // 9
        } finally {
            responder.stop()
        }
        return address
    }

    private fun check(consoleCandidates: List<PsCandidate>): Pair<PsCandidate, InetSocketAddress> {
        val targets = consoleCandidates.mapNotNull { c -> resolve(c)?.let { c to it } }.toMutableList()
        if (targets.isEmpty()) throw PsRemoteException(PsRemoteFailure.NAT, "the console offered no usable address")
        val sent = HashMap<String, Int>() // request id (hex) → index in targets
        var derived = 0
        val buf = ByteArray(1500)
        fun sendRequest(index: Int) {
            val id = ByteArray(5).also { rng.nextBytes(it) }
            sent[id.hex()] = index
            val p = PsCheckPacket.request(ids.hashedId, consoleHashedId, ids.sid, consoleSid, id)
            runCatching { socket.send(DatagramPacket(p, p.size, targets[index].second)) }
        }
        for (round in 0 until ROUNDS) {
            targets.indices.forEach(::sendRequest)
            val roundEnd = System.nanoTime() + ROUND_MS * 1_000_000L
            while (true) {
                val left = (roundEnd - System.nanoTime()) / 1_000_000L
                if (left <= 0) break
                socket.soTimeout = left.toInt().coerceAtLeast(1)
                val p = DatagramPacket(buf, buf.size)
                try { socket.receive(p) } catch (_: SocketTimeoutException) { break }
                val from = InetSocketAddress(p.address, p.port)
                val known = targets.indexOfFirst { it.second == from }
                when (PsCheckPacket.kind(p.data, p.length)) {
                    PsCheckPacket.REQUEST -> {
                        answer(p.data, from)
                        if (known < 0 && derived < MAX_DERIVED) {
                            derived++
                            targets += PsCandidate(PsCandidate.Type.DERIVED, from.address.hostAddress!!, from.port) to from
                            sendRequest(targets.size - 1)
                        }
                    }
                    PsCheckPacket.RESPONSE -> sent[PsCheckPacket.requestId(p.data).hex()]?.let { return targets[it] }
                    else -> {}
                }
            }
        }
        throw PsRemoteException(PsRemoteFailure.NAT, "no address of the console answered (NAT)")
    }

    private fun answer(request: ByteArray, from: InetSocketAddress) {
        val r = PsCheckPacket.response(ids.hashedId, consoleHashedId, ids.sid, consoleSid, PsCheckPacket.requestId(request), from)
        runCatching { socket.send(DatagramPacket(r, r.size, from)) }
    }

    /** Answers the console's checks on the connected socket in the background (9.8 steps 6 and 9). */
    private inner class Responder {
        @Volatile private var running = true
        @Volatile private var lastRequestNs = System.nanoTime()
        private var worker: Thread? = null

        fun start() {
            worker = thread(name = "ps-punch-answer", isDaemon = true) {
                val buf = ByteArray(1500)
                while (running) {
                    val p = DatagramPacket(buf, buf.size)
                    try { socket.soTimeout = 100; socket.receive(p) } catch (_: SocketTimeoutException) { continue } catch (_: SocketException) { break }
                    if (PsCheckPacket.kind(p.data, p.length) == PsCheckPacket.REQUEST) {
                        lastRequestNs = System.nanoTime()
                        answer(p.data.copyOf(p.length), InetSocketAddress(p.address, p.port))
                    }
                }
            }
        }

        /** Until no check request came for [quietMs], or [maxMs] passed: a peer that never stops checking cannot hold the hole. */
        fun awaitQuiet(quietMs: Long, maxMs: Long) = PsQuiet.await(quietMs, maxMs) { lastRequestNs }

        fun stop() { running = false; worker?.join(500) }
    }

    companion object {
        private const val TAG = "PsHolePunch"
        private const val SIGNAL_MS = 30_000L
        private const val ROUNDS = 20
        private const val ROUND_MS = 500L
        private const val QUIET_MS = 1000L
        /** The most a quiet wait lasts: the console, or anyone on that address, may keep checking. */
        const val QUIET_MAX_MS = 3000L
        private const val MAX_DERIVED = 3

        private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 0xFF) }

        private fun resolve(c: PsCandidate): InetSocketAddress? = runCatching {
            InetAddress.getByName(c.addr).takeIf { it is Inet4Address && !it.isAnyLocalAddress && c.port in 1..65535 }?.let { InetSocketAddress(it, c.port) }
        }.getOrNull()

        /** 10/8, 172.16/12, 192.168/16 (fc00::/7 is IPv6, not used). */
        internal fun private(addr: String): Boolean = runCatching { InetAddress.getByName(addr).isSiteLocalAddress }.getOrDefault(false)
    }
}

/** The wait for a quiet line (9.8 steps 6 and 9), apart from the socket for its test. */
internal object PsQuiet {
    /**
     * Sleeps until [lastNs] (System.nanoTime of the last request) is at least [quietMs] old, or [maxMs] passed in total; true when
     * it went quiet. Throws InterruptedException when the thread is interrupted (a stop).
     */
    fun await(quietMs: Long, maxMs: Long, stepMs: Long = 50, lastNs: () -> Long): Boolean {
        val until = System.nanoTime() + maxMs * 1_000_000L
        while ((System.nanoTime() - lastNs()) / 1_000_000L < quietMs) {
            if (System.nanoTime() >= until) return false
            Thread.sleep(stepMs)
        }
        return true
    }
}
