package com.limelight.ps

import com.limelight.shell.platform.Context
import com.limelight.shell.ps.PsConsole
import kotlinx.coroutines.flow.StateFlow
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * How a session reaches the console: on the local network ([PsLanRoute]) or, on Android, over the internet through PSN
 * (ps/remote, docs/research/ps-remote-play-internet.md). PsConnection runs the same steps on both; a route only says how the
 * console is woken and reached, and the internet route reports its steps. [close] may come from another thread while a step runs
 * (Back during the start): it ends that step at once and closes what the route opened.
 */
interface PsRoute : AutoCloseable {
    /** The console's address for ctrl, Senkusha and the stream. */
    val address: InetAddress
    /** The target the session is made for (the registration's). */
    val target: PsTarget
    /** How many times ctrl is opened before giving up. */
    val ctrlTries: Int
    /** Whether the console may send its session id only after [openData] (spec 9.11). */
    val lateSessionId: Boolean

    /** Prepares the route (the internet route makes its PSN session, holes and registration here). Blocking. */
    fun open()
    /** Wakes or prepares the console, then gives the ctrl session for [codec] (not opened yet). */
    fun ctrl(codec: PsCodec): PsCtrl
    /** After a ctrl try failed, before the next one. */
    fun ctrlFailed()
    /** Every ctrl message the console sends. */
    fun onCtrlMessage(type: Int, payload: ByteArray)
    /** The socket Senkusha and the stream use, already connected to the console; null for their own sockets. */
    fun openData(): DatagramSocket?
    /** Right before the stream starts. */
    fun beforeStream()
    /** The failure detail for the result screen, or null for the usual stage. */
    fun failedStage(e: Exception): String?
}

/** The local network: wake by UDP, ctrl over TCP 9295, retried 2 s apart while a console in rest mode wakes. */
internal class PsLanRoute(override val address: InetAddress, private val console: PsRegisteredConsole, override val ctrlTries: Int) : PsRoute {
    override val target: PsTarget get() = console.target
    override val lateSessionId: Boolean get() = false

    override fun ctrl(codec: PsCodec): PsCtrl {
        try { PsDiscovery.wake(address, console.target.ps5, console.registKey) }
        catch (e: Exception) { PsLog.w(TAG, "wake ${address.hostAddress}", e) }
        return PsCtrl(address, PORT, console, codec)
    }

    override fun open() = Unit
    override fun ctrlFailed() = Thread.sleep(RETRY_MS)
    override fun onCtrlMessage(type: Int, payload: ByteArray) = Unit
    override fun openData(): DatagramSocket? = null
    override fun beforeStream() = Unit
    override fun failedStage(e: Exception): String? = null
    override fun close() = Unit

    companion object {
        private const val TAG = "PsConnection"
        private const val PORT = 9295
        private const val RETRY_MS = 2000L
    }
}

/**
 * Internet play as the platform offers it: Android registers it at start (ps/remote, registerInternetPlay), DELOS for Linux
 * when its PlayStation stream host installs (PsStreams.install). It is opt-in (PlayStation settings, Network): on while switched on with a
 * PSN sign-in kept on this device. The sign-in stays while it is off, so turning it on again needs no new sign-in (owner, 2026-12-12).
 */
interface PsInternetPlay {
    /** Whether internet play is on: switched on, with a PSN sign-in kept. */
    fun on(context: Context): StateFlow<Boolean>
    /** Whether a PSN sign-in for internet play is kept on this device, also while internet play is off. */
    fun signedIn(context: Context): StateFlow<Boolean>
    /** Whether internet play can be tried for [c] now: a PS5 (the PS4 keeps the LAN path), and internet play on. */
    fun available(context: Context, c: PsConsole): Boolean
    /** The route to [c], not opened yet; [stage] gets the loader line of each step. Only when [available]. */
    fun route(context: Context, c: PsConsole, stage: (String) -> Unit): PsRoute
    /**
     * Turns internet play on with the kept sign-in, refreshed first when near its end: true when it is on, false when a new sign-in is
     * needed (none kept, or PSN refused it). Blocking.
     */
    fun turnOn(context: Context): Boolean
    /** Turns internet play off; the PSN sign-in stays for turning it on again. */
    fun turnOff(context: Context)
    /** Signs this device out of PSN (internet play goes off): forgets the sign-in and every console's PSN device id. */
    fun signOut(context: Context)
    /** [consoleId] is no longer paired; [remaining] are the consoles that still are. */
    fun consoleRemoved(context: Context, consoleId: String, remaining: List<PsConsole>)
}

object PsRoutes {
    @Volatile var internet: PsInternetPlay? = null

    /**
     * Whether the network the device uses now is metered (mobile data, a hotspot that says so), read at every session for the metered
     * bitrate (PsPrefs.METERED_BITRATE) on every route: Android registers ConnectivityManager's answer (registerInternetPlay),
     * DELOS for Linux NetworkManager's. Null: never metered.
     */
    @Volatile var metered: ((Context) -> Boolean)? = null

    /** A route a session may take: the console found by the search, its stored address, or internet play. */
    enum class Kind { FOUND, STORED, INTERNET }

    /**
     * The routes a session tries, in order, the next one only when the one before failed. A console [found] on this network takes
     * the LAN. Else, when internet play is [allowed] (a start, or a reconnect that may go over the internet) and [available]:
     * the stored address first while it is on a subnet of this device ([storedOnLink]: at home a missed search must not make the
     * start depend on PSN), then the internet; off that subnet, the internet alone. Otherwise the stored address, as before
     * internet play.
     */
    fun plan(found: Boolean, storedOnLink: Boolean, allowed: Boolean, available: Boolean): List<Kind> = when {
        found -> listOf(Kind.FOUND)
        !allowed || !available -> listOf(Kind.STORED)
        storedOnLink -> listOf(Kind.STORED, Kind.INTERNET)
        else -> listOf(Kind.INTERNET)
    }

    /** Whether [target] is in the subnet of [own] with [prefix] bits (same address family only). */
    fun sameSubnet(own: ByteArray, prefix: Int, target: ByteArray): Boolean =
        own.size == target.size && prefix in 1..own.size * 8 && (0 until prefix).all { i ->
            ((own[i / 8].toInt() shr (7 - i % 8)) and 1) == ((target[i / 8].toInt() shr (7 - i % 8)) and 1)
        }

    /** Whether an interface of this device that is up has [address]'s subnet; true when the interfaces cannot be read. */
    fun onLink(address: InetAddress): Boolean = runCatching {
        val target = address.address
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.any { nif ->
            nif.interfaceAddresses.any { sameSubnet(it.address.address, it.networkPrefixLength.toInt(), target) }
        }
    }.getOrDefault(true)

    /**
     * This device's IPv4 address on the network it reaches the internet through, or null without one; no packet is sent. A different
     * answer means another network (a hotspot instead of home Wi-Fi). Blocking (a socket call): never on the main thread.
     */
    fun localAddress(): String? = runCatching {
        DatagramSocket().use { s ->
            s.connect(InetAddress.getByName("8.8.8.8"), 53)
            (s.localAddress as? java.net.Inet4Address)?.takeIf { !it.isAnyLocalAddress }?.hostAddress
        }
    }.getOrNull()
}

/**
 * The console's session id as ctrl delivers it. Over the internet ([internet]) the console answers ctrl with LOGIN and may send
 * SESSION_ID only once the data hole exists (the contributor's field test, 2026-12-11, not verified here; spec 9.11): a successful LOGIN can shorten the first wait.
 */
internal class PsSessionIdWait(private val internet: Boolean, private val afterLoginMs: Long = AFTER_LOGIN_MS) {
    private val lock = Object()
    @Volatile var sessionId: String? = null
        private set
    private var loggedInAtNs = 0L

    /** Every ctrl message. */
    fun onMessage(type: Int, payload: ByteArray) {
        if (type == PsCtrl.SESSION_ID) synchronized(lock) { sessionId = PsCtrl.sessionId(payload); lock.notifyAll() }
        if (internet && type == PsCtrl.LOGIN && payload.firstOrNull()?.toInt() == 0) synchronized(lock) { loggedInAtNs = System.nanoTime(); lock.notifyAll() }
    }

    /** Waits up to [ms] for the id; with [shortenOnLogin], at most [afterLoginMs] after a successful LOGIN. */
    fun await(ms: Long, shortenOnLogin: Boolean): String? {
        val until = System.nanoTime() + ms * 1_000_000L
        synchronized(lock) {
            while (sessionId == null) {
                val deadline = if (shortenOnLogin && loggedInAtNs != 0L) minOf(until, loggedInAtNs + afterLoginMs * 1_000_000L) else until
                val left = (deadline - System.nanoTime()) / 1_000_000L
                if (left <= 0) break
                lock.wait(left)
            }
            return sessionId
        }
    }

    companion object {
        const val AFTER_LOGIN_MS = 2_000L

        /** A client-made session id (protocol 4.5 fallback): decimal monotonic seconds, then base64 of 48 random bytes. */
        fun ownSessionId(rng: java.security.SecureRandom = java.security.SecureRandom()): String =
            (System.nanoTime() / 1_000_000_000L).toString() + java.util.Base64.getEncoder().encodeToString(ByteArray(48).also(rng::nextBytes))
    }
}
