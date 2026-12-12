package com.limelight.ps.remote

import com.limelight.ps.PsLog
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.SecureRandom

/** STUN Binding (RFC 5389) from a hole's own socket, and the NAT's port allocation (9.7 steps 2 and 3). */
object PsStun {
    private const val MAGIC = 0x2112A442
    private const val BINDING_REQUEST = 0x0001
    private const val BINDING_RESPONSE = 0x0101
    private const val MAPPED_ADDRESS = 0x0001
    private const val XOR_MAPPED_ADDRESS = 0x0020
    private const val TAG = "PsStun"
    private val rng = SecureRandom()

    /**
     * Public servers only: Google's and Cloudflare's (DELOS does not send its players' addresses to another project's server). The
     * reference starts with its own project's server (9.7); the order does not matter, every server is asked at once.
     */
    val SERVERS = listOf(
        "stun.l.google.com" to 19302, "stun.cloudflare.com" to 3478, "stun1.l.google.com" to 19302, "stun2.l.google.com" to 19302,
        "stun3.l.google.com" to 19302, "stun4.l.google.com" to 19302,
    )

    /** How long the answers are awaited in total: a network that blocks UDP fails after this, not after one wait per server. */
    const val TOTAL_MS = 2000
    /** Servers asked for the port step: enough distinct ones to see a constant step. */
    private const val ALLOCATION_SERVERS = 4
    /** Servers asked when only the mapped address is needed (the first answer counts). */
    private const val ADDRESS_SERVERS = 3

    fun request(transaction: ByteArray): ByteArray =
        ByteBuffer.allocate(20).putShort(BINDING_REQUEST.toShort()).putShort(0).putInt(MAGIC).put(transaction).array()

    /** The mapped IPv4 address of a Binding success response for [transaction], or null. */
    fun parse(packet: ByteArray, length: Int, transaction: ByteArray): InetSocketAddress? {
        if (length < 20) return null
        val b = ByteBuffer.wrap(packet, 0, length)
        if (b.short.toInt() and 0xFFFF != BINDING_RESPONSE) return null
        val size = b.short.toInt() and 0xFFFF
        if (b.int != MAGIC) return null
        val id = ByteArray(12).also { b.get(it) }
        if (!id.contentEquals(transaction) || 20 + size > length) return null
        var mapped: InetSocketAddress? = null
        while (b.remaining() >= 4) {
            val type = b.short.toInt() and 0xFFFF
            val len = b.short.toInt() and 0xFFFF
            if (len > b.remaining()) break
            val value = ByteArray(len).also { b.get(it) }
            b.position(b.position() + ((4 - len % 4) % 4).coerceAtMost(b.remaining()))
            if (len < 8 || value[1].toInt() != 0x01) continue // IPv4 only
            val port = ((value[2].toInt() and 0xFF) shl 8) or (value[3].toInt() and 0xFF)
            val ip = value.copyOfRange(4, 8)
            when (type) {
                XOR_MAPPED_ADDRESS -> {
                    val cookie = ByteBuffer.allocate(4).putInt(MAGIC).array()
                    val x = ByteArray(4) { (ip[it].toInt() xor cookie[it].toInt()).toByte() }
                    return InetSocketAddress(InetAddress.getByAddress(x), port xor (MAGIC ushr 16))
                }
                MAPPED_ADDRESS -> if (mapped == null) mapped = InetSocketAddress(InetAddress.getByAddress(ip), port)
            }
        }
        return mapped
    }

    /**
     * Resolves the servers (IPv4 only), skipping those that do not resolve, and keeps one per address: names of one operator may
     * resolve to the same host, and a NAT maps one destination the same way even when it is symmetric.
     */
    fun resolve(servers: List<Pair<String, Int>> = SERVERS): List<InetSocketAddress> = servers.mapNotNull { (host, port) ->
        runCatching { InetAddress.getAllByName(host).firstOrNull { it is Inet4Address }?.let { InetSocketAddress(it, port) } }.getOrNull()
    }.distinctBy { it.address }

    /**
     * The port step of the NAT from the mapped [ports] of distinct servers seen from one socket, asked in the order of [order] (9.7
     * step 3; a server that did not answer leaves a gap): 0 when they are equal (endpoint-independent), the step when it is constant,
     * null when the steps differ (random allocation, not handled).
     */
    fun increment(ports: List<Int>, order: List<Int> = ports.indices.toList()): Int? {
        if (ports.size < 2 || ports.all { it == ports[0] }) return 0
        val span = order[1] - order[0]
        val step = (ports[1] - ports[0]) / span
        return if (ports.indices.all { i -> ports[i] - ports[0] == step * (order[i] - order[0]) }) step else null
    }

    /**
     * Asks [servers] at once from [socket] (unconnected) and waits up to [timeoutMs] in total: the mapped address of the last server
     * asked that answered, and with [allocation] the NAT's port step across up to [ALLOCATION_SERVERS] of them (0 without
     * [allocation]). Null when none answered: the network blocks UDP, or the device has no IPv4 route.
     */
    fun discover(socket: DatagramSocket, servers: List<InetSocketAddress>, allocation: Boolean, timeoutMs: Int = TOTAL_MS): Pair<InetSocketAddress, Int?>? {
        val asked = servers.take(if (allocation) ALLOCATION_SERVERS else ADDRESS_SERVERS)
        val transactions = asked.map { ByteArray(12).also(rng::nextBytes) }
        asked.forEachIndexed { i, server ->
            val out = request(transactions[i])
            runCatching { socket.send(DatagramPacket(out, out.size, server)) }.onFailure { PsLog.i(TAG, "STUN: ${it.message}") }
        }
        val answers = sortedMapOf<Int, InetSocketAddress>()
        val wanted = if (allocation) asked.size else 1
        val buf = ByteArray(1500)
        val until = System.currentTimeMillis() + timeoutMs
        try {
            while (answers.size < wanted) {
                val left = until - System.currentTimeMillis()
                if (left <= 0) break
                socket.soTimeout = left.toInt()
                val p = DatagramPacket(buf, buf.size)
                try { socket.receive(p) } catch (_: SocketTimeoutException) { break }
                for (i in asked.indices) if (i !in answers) parse(p.data, p.length, transactions[i])?.let { answers[i] = it }
            }
        } catch (e: java.io.IOException) { PsLog.i(TAG, "STUN: ${e.message}") }
        if (answers.isEmpty()) { PsLog.i(TAG, "no STUN answer from ${asked.size} servers in $timeoutMs ms"); return null }
        val inc = if (allocation) increment(answers.values.map { it.port }, answers.keys.toList()) else 0
        PsLog.i(TAG, "mapped ports ${answers.values.map { it.port }}, increment $inc")
        return answers.getValue(answers.lastKey()) to inc
    }
}
