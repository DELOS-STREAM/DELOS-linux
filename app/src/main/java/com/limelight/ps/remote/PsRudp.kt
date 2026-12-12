package com.limelight.ps.remote

import com.limelight.ps.PsException
import com.limelight.ps.PsLog
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** One RUDP frame or sub-message (9.10): its type and its data (after the 8-byte header). */
internal class PsRudpFrame(val type: Int, val data: ByteArray) {
    val subtype: Int get() = (type ushr 8) and 0xFF
    /** The 16-bit counter at the start of the data, or -1 when the data is shorter. */
    val counter: Int get() = if (data.size >= 2) u16(data, 0) else -1

    companion object {
        const val MAGIC = 0x244F244F
        const val INIT = 0x8030
        const val INIT_ACK = 0xD000
        const val COOKIE = 0x9030
        const val COOKIE_ACK = 0xA030
        const val SESSION = 0x2030
        const val DATA = 0x0230
        const val ACK = 0x2430
        const val FINISH = 0xC000

        /** Header ‖ data, then [sub] (a whole frame) right after; the length counts this frame only. */
        fun build(type: Int, data: ByteArray, sub: ByteArray? = null): ByteArray {
            val length = 8 + data.size
            val b = ByteBuffer.allocate(length + (sub?.size ?: 0))
            b.putShort((0xC000 or length).toShort()).putInt(MAGIC).putShort(type.toShort()).put(data)
            sub?.let { b.put(it) }
            return b.array()
        }

        /** Every frame of a datagram, the sub-messages after their parent; a malformed tail ends the list. */
        fun parse(datagram: ByteArray, size: Int = datagram.size): List<PsRudpFrame> {
            val out = ArrayList<PsRudpFrame>()
            var at = 0
            while (size - at >= 8) {
                val length = u16(datagram, at) and 0x0FFF
                if (length < 8 || at + length > size) break
                out += PsRudpFrame(u16(datagram, at + 6), datagram.copyOfRange(at + 8, at + length))
                at += length
            }
            return out
        }

        internal fun u16(b: ByteArray, at: Int) = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)
    }
}

/**
 * The reliable framing of internet play over the ctrl socket (9.10, clarifications 1-5). One instance per connection: the tag and
 * the counter are shared by registration, session init and ctrl, each of which runs its own INIT/COOKIE/SESSION exchange
 * ([exchange]). After the ctrl exchange, [startCtrl] turns the instance into the ctrl channel: [sendCtrl] keeps each DATA frame until
 * the console acknowledges it, [receiveCtrl] returns the console's ctrl messages. [socket] is already connected to the console.
 */
class PsRudp(private val socket: DatagramSocket, private val rng: SecureRandom = SecureRandom()) : AutoCloseable {
    private val lock = Object()
    /** The value the next INIT, COOKIE, SESSION or DATA carries (clarification 1). */
    private var counter = 0x01FF + rng.nextInt(0x5FFE - 0x01FF + 1)
    private val tag = rng.nextInt() + 0x8000
    /** The console's last counter + 1. */
    @Volatile private var ackCounter = 0
    /** The console's last ctrl frame counter, to drop its re-sends. */
    private var lastConsoleCounter = -1
    private val buf = ByteArray(0x10000)
    @Volatile private var closed = false
    @Volatile private var finished = false

    private class Kept(val counter: Int, val bytes: ByteArray, var sentAtNs: Long, var tries: Int)
    private val kept = LinkedHashMap<Int, Kept>()
    private var timer: ScheduledExecutorService? = null
    /** Set when a ctrl message was re-sent [MAX_TRIES] times without an acknowledgement: the channel is dead. */
    @Volatile var failure: String? = null
        private set

    private fun next(): Int = synchronized(lock) { counter.also { counter = (counter + 1) and 0xFFFF } }

    private fun initData(c: Int) = ByteBuffer.allocate(14).putShort(c.toShort()).put(byteArrayOf(0x0B, 0x01, 0x01, 0x00, 0x01, 0x00))
        .putInt(tag).put(byteArrayOf(0x05, 0x82.toByte())).array()

    private fun ackFrame(): ByteArray = PsRudpFrame.build(PsRudpFrame.ACK, ByteBuffer.allocate(6)
        .putShort(synchronized(lock) { counter }.toShort()).putShort(ackCounter.toShort()).put(0x00).put(0x92.toByte()).array())

    private fun send(bytes: ByteArray) { socket.send(DatagramPacket(bytes, bytes.size)) }

    /** Receives until [deadlineNs]; null on time-out. */
    private fun receive(deadlineNs: Long): List<PsRudpFrame>? {
        while (true) {
            val left = (deadlineNs - System.nanoTime()) / 1_000_000L
            if (left <= 0) return null
            socket.soTimeout = left.toInt().coerceAtLeast(1)
            val p = DatagramPacket(buf, buf.size)
            try { socket.receive(p) } catch (_: SocketTimeoutException) { return null }
            val frames = PsRudpFrame.parse(p.data, p.length)
            if (frames.isNotEmpty() && u32(p.data, 2) == PsRudpFrame.MAGIC) return frames
        }
    }

    /** Sends [frame] and waits [timeoutMs] for a frame [wanted] accepts; [tries] times. */
    private fun request(frame: ByteArray, timeoutMs: Long, tries: Int, what: String, wanted: (PsRudpFrame) -> Boolean): PsRudpFrame {
        repeat(tries) {
            send(frame)
            val deadline = System.nanoTime() + timeoutMs * 1_000_000L
            while (true) {
                val frames = receive(deadline) ?: break
                frames.firstOrNull(wanted)?.let { return it }
            }
        }
        throw PsException("RUDP: no $what from the console")
    }

    /**
     * One request/response exchange (9.10, steps 1-4): INIT, COOKIE, SESSION carrying [request], the response DATA's payload is
     * returned. [finish]: ACK and wait for the console's FINISH (registration, session init); otherwise ACK and keep the channel.
     */
    fun exchange(request: ByteArray, finish: Boolean): ByteArray {
        val initAck = request(PsRudpFrame.build(PsRudpFrame.INIT, initData(next())), STEP_MS, 3, "INIT_ACK") { it.subtype == 0xD0 && it.data.size >= 8 }
        val cookie = initAck.data.copyOfRange(8, initAck.data.size)
        val cookieAck = request(PsRudpFrame.build(PsRudpFrame.COOKIE, initData(next()) + cookie), STEP_MS, 3, "COOKIE_ACK") { it.subtype == 0xA0 && it.data.size >= 2 }
        ackCounter = (cookieAck.counter + 1) and 0xFFFF
        val c = next()
        val sub = PsRudpFrame.build(PsRudpFrame.DATA, ByteBuffer.allocate(2 + request.size).putShort(c.toShort()).put(request).array())
        val session = PsRudpFrame.build(PsRudpFrame.SESSION, ByteBuffer.allocate(4).putShort(c.toShort()).putShort(ackCounter.toShort()).array(), sub)
        val data = request(session, RESPONSE_MS, 3, "response") { (it.subtype and 0x0F) in RESPONSE_NIBBLES && it.data.size >= 2 }
        PsLog.i(TAG, "response frame 0x%02x, %d bytes, counter %d".format(data.subtype, data.data.size, data.counter))
        ackCounter = (data.counter + 1) and 0xFFFF
        synchronized(lock) { lastConsoleCounter = data.counter }
        send(ackFrame())
        if (finish) {
            val deadline = System.nanoTime() + STEP_MS * 1_000_000L
            while (true) {
                val frames = receive(deadline) ?: run { PsLog.i(TAG, "no FINISH after the exchange"); break }
                if (frames.any { it.subtype == 0xC0 }) break
            }
        }
        return data.data.copyOfRange(2, data.data.size)
    }

    /** After the ctrl exchange: starts re-sending unacknowledged ctrl messages. */
    fun startCtrl() {
        timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "ps-rudp-resend").apply { isDaemon = true } }.also {
            it.scheduleWithFixedDelay(::resendDue, RESEND_CHECK_MS, RESEND_CHECK_MS, TimeUnit.MILLISECONDS)
        }
    }

    /** Sends one ctrl message (header ‖ body) as a DATA frame, kept until acknowledged; waits while [MAX_IN_FLIGHT] are kept. */
    fun sendCtrl(message: ByteArray) {
        val bytes: ByteArray
        synchronized(lock) {
            val until = System.currentTimeMillis() + IN_FLIGHT_WAIT_MS
            while (kept.size >= MAX_IN_FLIGHT && !closed) {
                val left = until - System.currentTimeMillis()
                if (left <= 0) throw PsException("RUDP: the console acknowledges nothing")
                lock.wait(left)
            }
            if (closed) throw SocketException("RUDP closed")
            val c = next()
            bytes = PsRudpFrame.build(PsRudpFrame.DATA, ByteBuffer.allocate(2 + message.size).putShort(c.toShort()).put(message).array())
            kept[c] = Kept(c, bytes, System.nanoTime(), 1)
        }
        send(bytes)
    }

    private fun resendDue() {
        val now = System.nanoTime()
        val due = synchronized(lock) {
            kept.values.filter { now - it.sentAtNs >= RESEND_MS * 1_000_000L }.onEach { it.sentAtNs = now; it.tries++ }
        }
        if (due.any { it.tries > MAX_TRIES }) {
            failure = "a ctrl message was not acknowledged after $MAX_TRIES tries"
            PsLog.w(TAG, failure!!)
            close()
            return
        }
        for (k in due) runCatching { send(k.bytes) }
    }

    /** Releases every kept frame whose counter + 1 ≤ [value] (16-bit wraparound). */
    private fun acknowledged(value: Int) = synchronized(lock) {
        val it = kept.values.iterator()
        var released = false
        while (it.hasNext()) {
            val k = it.next()
            if (((value - ((k.counter + 1) and 0xFFFF)) and 0xFFFF) < 0x8000) { it.remove(); released = true }
        }
        if (released) lock.notifyAll()
    }

    /** Whether [c] is a new console counter (not a re-send); remembers it. */
    private fun fresh(c: Int): Boolean = synchronized(lock) {
        if (lastConsoleCounter >= 0 && ((c - lastConsoleCounter) and 0xFFFF).let { it == 0 || it >= 0x8000 }) return false
        lastConsoleCounter = c
        true
    }

    /**
     * The next ctrl message from the console (header ‖ body), or null when the channel ended (FINISH, closed, failure). Acknowledges
     * and releases as 9.10 "Receiving during ctrl" says; messages of re-sent frames are dropped.
     */
    fun receiveCtrl(): ByteArray? {
        while (!closed && !finished) {
            val frames = try { receive(System.nanoTime() + 1_000_000_000L) } catch (e: SocketException) { return null } ?: continue
            var ack = false
            var message: ByteArray? = null
            for (f in frames) {
                val start: Int? = when (f.subtype) {
                    0x12 -> 8
                    0x26 -> 6
                    0x36, 0x02 -> 2
                    0x24 -> { trace("ack frame, %d bytes, acks %d".format(f.data.size, if (f.data.size >= 4) PsRudpFrame.u16(f.data, 2) else -1)); null }
                    0xC0 -> { trace("FINISH"); finished = true; null }
                    else -> 4
                }
                if (f.subtype in RELEASING && f.data.size >= 4) acknowledged(PsRudpFrame.u16(f.data, 2))
                if (start == null) continue
                ack = true
                if (f.data.size < 2) continue
                ackCounter = (f.counter + 1) and 0xFFFF
                if (!fresh(f.counter)) { trace("re-sent frame 0x%02x, counter %d, dropped (head %s)".format(f.subtype, f.counter, hex(f.data, 16))); continue }
                val m = f.data.copyOfRange(minOf(start, f.data.size), f.data.size)
                val valid = m.size >= 8 && u32(m, 0).toLong() and 0xFFFFFFFFL == (m.size - 8).toLong()
                trace("ctrl frame 0x%02x, %d bytes, counter %d, message %s".format(f.subtype, f.data.size, f.counter,
                    if (valid) "type 0x%04x".format(PsRudpFrame.u16(m, 4)) else "none (head ${hex(f.data, 12)})"))
                if (message == null && valid) message = m
            }
            if (ack) runCatching { send(ackFrame()) }
            if (message != null) return message
        }
        return null
    }

    /** The first [TRACE_LINES] ctrl events go to the log, for diagnosing internet play on a console (bounded, rule K5). */
    private var traced = 0
    private fun trace(line: String) { if (traced++ < TRACE_LINES) PsLog.i(TAG, line) }

    override fun close() {
        synchronized(lock) { closed = true; lock.notifyAll() }
        timer?.shutdownNow()
        runCatching { socket.close() }
    }

    companion object {
        private const val TAG = "PsRudp"
        private const val STEP_MS = 1000L
        private const val RESPONSE_MS = 2000L
        private const val RESEND_MS = 400L
        private const val RESEND_CHECK_MS = 100L
        private const val MAX_TRIES = 25
        private const val MAX_IN_FLIGHT = 16
        private const val TRACE_LINES = 40
        private const val IN_FLIGHT_WAIT_MS = 10_000L
        private val RESPONSE_NIBBLES = setOf(2, 6)
        private val RELEASING = setOf(0x12, 0x26, 0x36, 0x24)

        private fun u32(b: ByteArray, at: Int) = ByteBuffer.wrap(b, at, 4).int
        /** The first [n] bytes in hex: RUDP framing and encrypted ctrl bytes only, never keys or tokens. */
        private fun hex(b: ByteArray, n: Int) = b.copyOf(minOf(n, b.size)).joinToString("") { "%02x".format(it) }
    }
}
