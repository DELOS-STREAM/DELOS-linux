package com.limelight.ps.remote

import com.limelight.R
import com.limelight.ps.PsAccountId
import com.limelight.ps.PsCodec
import com.limelight.ps.PsCtrl
import com.limelight.ps.PsCtrlTransport
import com.limelight.ps.PsException
import com.limelight.ps.PsHttp
import com.limelight.ps.PsHttpResponse
import com.limelight.ps.PsLog
import com.limelight.ps.PsRegistError
import com.limelight.ps.PsRegisteredConsole
import com.limelight.ps.PsTarget
import java.io.ByteArrayInputStream
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * The steps of an internet connection: [text] names the step on the failure screen, [stage] is the stage name the loader tells a
 * funny line for (StreamLoader.STAGE_LINES; "ps internet hole" covers both holes, so their lines take turns).
 */
enum class PsRemoteStep(val text: Int, val stage: String) {
    SIGN_IN(R.string.ps_remote_step_sign_in, "ps internet sign-in"),
    FIND(R.string.ps_remote_step_find, "ps internet find"),
    SESSION(R.string.ps_remote_step_session, "ps internet session"),
    NAT(R.string.ps_remote_step_nat, "ps internet nat"),
    WAKE(R.string.ps_remote_step_wake, "ps internet wake"),
    CTRL_HOLE(R.string.ps_remote_step_ctrl_hole, "ps internet hole (control)"),
    REGISTER(R.string.ps_remote_step_register, "ps internet registration"),
    CTRL(R.string.ps_remote_step_ctrl, "ps internet ctrl"),
    DATA_HOLE(R.string.ps_remote_step_data_hole, "ps internet hole (stream)"),
    SWITCH(R.string.ps_remote_step_switch, "ps internet switch"),
}

/**
 * A PS5 reached over the internet (docs/research/ps-remote-play-internet.md): PSN session and start, the ctrl hole, and the
 * registration over RUDP happen in [open]. Then [ctrl] gives the ctrl channel, [openData] punches the data hole once the session id
 * is there, and [switchToStream] tells the console to stream on it (9.11). Everything after that is the LAN code, unchanged.
 * Closing the ctrl transport closes the whole session: RUDP, PSN membership, push socket. [close] may come from another thread while
 * [open] runs (Back): the step running ends at once. The PSN session id is kept in [record] until its leave is confirmed, so a
 * session a crash left behind is left at the next start.
 */
class PsRemoteSession(
    private val api: PsnApi,
    consoleDuid: String,
    private val record: PsnSessionRecord? = null,
    private val target: PsTarget = PsTarget.PS5_1,
) : AutoCloseable {
    private val consoleDuid = consoleDuid.lowercase()
    private val rng = SecureRandom()
    private val ids = PsPunchIds(rng)
    private val data1 = ByteArray(16).also { rng.nextBytes(it) }
    private val data2 = ByteArray(16).also { rng.nextBytes(it) }
    // Written by the opening thread, read by the push socket's and the RESULT replies' threads
    @Volatile private var sessionId: String? = null
    @Volatile private var accountId = ""
    private val notifications = PsnNotifications({ m ->
        val id = sessionId ?: throw PsException("PSN: no session yet")
        api.sendMessage(id, accountId, this.consoleDuid, m)
    })
    private val push = PsnPush(notifications)
    private val stun = lazy { PsStun.resolve() }
    private var increment: Int? = 0
    private var lanAddress = NO_ADDRESS
    @Volatile private var ctrlSocket: DatagramSocket? = null
    @Volatile private var rudp: PsRudp? = null
    @Volatile private var dataSocket: DatagramSocket? = null
    /** The console's address and port the ctrl hole chose: they replace host and 9295 in the `Host` headers (9.8 step 9). */
    lateinit var consoleAddress: InetSocketAddress
        private set
    /** The registration made over RUDP for this connection (9.9): its key and morning open the session. */
    lateinit var registered: PsRegisteredConsole
        private set
    private val switched = Object()
    @Volatile private var switchSeen = false
    private val closed = AtomicBoolean(false)

    /** A step must not start once [close] ran. */
    private fun live() { if (closed.get()) throw PsException("internet play: closed") }

    /** PSN session, start, ctrl hole and registration (9.4-9.9). Blocking for up to about a minute and a half. */
    fun open(progress: (PsRemoteStep) -> Unit) {
        progress(PsRemoteStep.SESSION)
        // Without IPv4 (an IPv6-only network without translation) the console cannot be reached: say so before PSN's time-outs
        lanAddress = lanAddress()
        if (lanAddress == NO_ADDRESS) throw PsRemoteException(PsRemoteFailure.NO_IPV4, "no IPv4 route")
        // 9.4 push, 9.5 create
        connectPush()
        live()
        val pushContext = UUID.randomUUID().toString().lowercase()
        val (id, account) = api.createSession(pushContext)
        accountId = account
        sessionId = id
        record?.pendingSession = id
        if (closed.get()) { leaveInBackground(id); live() }
        notifications.await(PsnNotification.SESSION_CREATED, PSN_MS, "session created")
        notifications.await(PsnNotification.MEMBER_CREATED, PSN_MS, "member created")
        // 9.7 the ctrl OFFER's candidates (STUN: how this network looks from outside), then 9.5 start
        progress(PsRemoteStep.NAT)
        val socket = holeSocket().also { ctrlSocket = it }
        live()
        val ctrlCandidates = candidates(socket, allocation = true)
        live()
        progress(PsRemoteStep.WAKE)
        api.startPs5(consoleDuid, accountId, id, data1, data2)
        val custom = try {
            notifications.await(PsnNotification.MEMBER_CREATED, PSN_MS, "console in the session (is it on, with Remote Play enabled?)") {
                it.text("/body/data/members/0/deviceUniqueId").equals(consoleDuid, ignoreCase = true)
                    .also { match -> PsLog.i(TAG, "member joined, the console: $match") }
            }
            notifications.await(PsnNotification.CUSTOM_DATA1, PSN_MS, "customData1").text("/body/data/customData1")
                ?.let(PsnApi::customData1) ?: throw PsException("PSN: unreadable customData1")
        } catch (e: PsnTimeout) { throw PsRemoteException(PsRemoteFailure.CONSOLE_SILENT, e.message.orEmpty()) }
        // 9.8 ctrl hole
        progress(PsRemoteStep.CTRL_HOLE)
        consoleAddress = PsHolePunch(socket, ids, ctrlCandidates, notifications, accountId, rng).run()
        live()
        val r = PsRudp(socket, rng)
        rudp = r
        // 9.9 registration
        progress(PsRemoteStep.REGISTER)
        registered = register(r, custom)
        PsLog.i(TAG, "registered over the internet")
    }

    /** The push socket, tried [PUSH_TRIES] times: a mobile link can lose the first handshake. */
    private fun connectPush() {
        var last: Exception? = null
        repeat(PUSH_TRIES) { attempt ->
            live()
            try {
                val started = System.currentTimeMillis()
                push.connect(api.pushServer(), api.token())
                PsLog.i(TAG, "push connected in ${System.currentTimeMillis() - started} ms (try ${attempt + 1})")
                return
            } catch (e: PsException) {
                last = e
                PsLog.i(TAG, "push try ${attempt + 1}/$PUSH_TRIES: ${e.message}")
            }
        }
        live()
        throw PsRemoteException(PsRemoteFailure.PSN_UNREACHABLE, last?.message ?: "PSN push: no connection")
    }

    private fun register(r: PsRudp, customData1: ByteArray): PsRegisteredConsole {
        val request = PsInternetRegistrationRequest(target, PsAccountId.fromUserId(accountId), customData1, data1, data2, lanAddress)
        val (response, body) = parseResponse(r.exchange(request.bytes(), finish = true))
        if (response.status != 200) {
            throw PsRemoteException(PsRemoteFailure.REGISTRATION, "registration refused: ${PsRegistError.of(response.reason ?: 0)}")
        }
        val length = response.header("Content-Length")?.toIntOrNull() ?: throw PsException("registration answer without a length")
        if (body.size < length) throw PsException("registration answer cut short")
        return request.parseBody(body.copyOf(length)) ?: throw PsException("registration answer is missing a key")
    }

    /** The ctrl channel over RUDP with this connection's registration. */
    fun ctrl(codec: PsCodec): PsCtrl = PsCtrl(Transport(), registered, codec)

    /** 9.11 step 1: the data hole; the returned socket is connected to the console, for Senkusha and the stream. */
    fun openData(): DatagramSocket {
        live()
        val socket = holeSocket()
        dataSocket = socket
        try {
            live()
            val candidates = candidates(socket, allocation = false)
            PsHolePunch(socket, ids, candidates, notifications, accountId, rng).run()
            return socket
        } catch (e: Exception) { socket.close(); throw e }
    }

    /** A ctrl message reached the ctrl read loop: the switch waits for type 0x0034. */
    fun onCtrlMessage(type: Int) {
        if (type == SWITCH_TO_STREAM) synchronized(switched) { switchSeen = true; switched.notifyAll() }
    }

    /** 9.11 step 3: the unencrypted 0x000D message, then the console's 0x0034. */
    fun switchToStream() {
        val random = ByteArray(16).also { rng.nextBytes(it) }
        val message = ByteBuffer.allocate(8 + 16).putInt(16).putShort(SWITCH_REQUEST.toShort()).putShort(0).put(random).array()
        (rudp ?: throw PsException("no ctrl channel")).sendCtrl(message)
        synchronized(switched) {
            val until = System.currentTimeMillis() + SWITCH_MS
            while (!switchSeen) {
                live()
                val left = until - System.currentTimeMillis()
                if (left <= 0) throw PsRemoteException(PsRemoteFailure.CONSOLE_SILENT, "the console did not switch to the stream connection")
                switched.wait(left)
            }
        }
    }

    private fun holeSocket() = DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(0)) }

    /** Our candidates for a hole on [socket]; no STUN answer within PsStun.TOTAL_MS means the network blocks UDP. */
    private fun candidates(socket: DatagramSocket, allocation: Boolean): PsOurCandidates {
        val found = PsStun.discover(socket, stun.value, allocation)
        live()
        if (found == null) throw PsRemoteException(PsRemoteFailure.UDP_BLOCKED, "no STUN answer")
        if (allocation) increment = found.second
        if (allocation && found.second == null) PsLog.i(TAG, "the NAT allocates ports at random: not handled, the mapped port is offered")
        return PsOurCandidates.build(socket.localPort, lanAddress, mapped = found.first, increment = increment)
    }

    /**
     * Ends everything at once (sockets, every wait of [open]) and leaves the PSN session in the background (the caller may be the
     * main thread). Only the first call does anything.
     */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        notifications.cancel("internet play: closed")
        rudp?.close()
        runCatching { ctrlSocket?.close() }
        runCatching { dataSocket?.close() }
        synchronized(switched) { switched.notifyAll() }
        val id = sessionId
        if (id != null) leaveInBackground(id) else push.close()
    }

    /**
     * 9.12: leaves the session with a fresh token, then closes the push socket. The recorded id goes once PSN answered
     * ([PsRemotePlay.leave]: a session the console's end of the stream closed already answers HTTP 404); without an answer the
     * next start leaves it.
     */
    private fun leaveInBackground(id: String) {
        closing = thread(name = "ps-remote-close", isDaemon = true) {
            try {
                // PSN confirms with "member deleted" or "session deleted"
                if (PsRemotePlay.leave(record, id, "the session", api::leave)) {
                    runCatching { notifications.await(LEFT, LEAVE_MS, "member or session deleted", afterCancel = true) }
                }
            } catch (e: Exception) {
                PsLog.w(TAG, "leave (the next start leaves it): ${e.javaClass.simpleName}")
            } finally {
                push.close()
            }
        }
    }

    /** RUDP as the ctrl transport (9.10): the PS5 skips one local crypt counter step after the ctrl request. */
    private inner class Transport : PsCtrlTransport {
        override val hostHeader: String get() = "${consoleAddress.address.hostAddress}:${consoleAddress.port}"
        override val ctrlCounterSkip: Int get() = if (target.ps5) 1 else 0
        private val r get() = rudp ?: throw PsException("no RUDP")

        override fun sessionInit(request: ByteArray): PsHttpResponse = parseResponse(r.exchange(request, finish = true)).first.also {
            PsLog.i(TAG, "session init answer ${it.status}, headers ${it.headers.keys.sorted()}")
        }

        override fun openCtrl(request: ByteArray): PsHttpResponse {
            val response = parseResponse(r.exchange(request, finish = false)).first
            PsLog.i(TAG, "ctrl answer ${response.status}, headers ${response.headers.keys.sorted()}")
            if (response.status == 200) r.startCtrl()
            return response
        }

        override fun write(message: ByteArray) = r.sendCtrl(message)
        override fun read(): ByteArray? = r.receiveCtrl()
        override fun close() = this@PsRemoteSession.close()
    }

    companion object {
        private const val TAG = "PsRemote"
        private const val PSN_MS = 30_000L
        private const val PUSH_TRIES = 3
        private const val CLOSE_WAIT_MS = 6_000L
        private const val LEAVE_MS = 3_000L
        private const val SWITCH_MS = 10_000L
        private const val NO_ADDRESS = "0.0.0.0"
        private val LEFT = setOf(PsnNotification.MEMBER_DELETED, PsnNotification.SESSION_DELETED)
        const val SWITCH_REQUEST = 0x000D
        const val SWITCH_TO_STREAM = 0x0034
        @Volatile private var closing: Thread? = null

        /** A session closed just before (a retry) leaves PSN and closes its push socket first: PSN may refuse a second one. */
        fun awaitClosing() { closing?.join(CLOSE_WAIT_MS) }

        /** An HTTP answer read from one RUDP payload: the header, and the bytes after it. */
        internal fun parseResponse(bytes: ByteArray): Pair<PsHttpResponse, ByteArray> {
            val input = ByteArrayInputStream(bytes)
            val r = PsHttp.readResponse(input)
            return r to input.readBytes()
        }

        /** This device's IPv4 address on its network (the route to the internet); no packet is sent. */
        fun lanAddress(): String = com.limelight.ps.PsRoutes.localAddress() ?: NO_ADDRESS

        /**
         * Which PSN console a paired one is (9.3): the one of the same name with Remote Play on, else the only one with Remote Play
         * on; null when that is not clear.
         */
        fun match(consoles: List<PsnConsole>, names: List<String>): PsnConsole? {
            val playable = consoles.filter { it.remotePlay }
            return playable.firstOrNull { c -> names.any { it.isNotBlank() && it.trim().equals(c.name.trim(), ignoreCase = true) } }
                ?: playable.singleOrNull()
        }
    }
}
