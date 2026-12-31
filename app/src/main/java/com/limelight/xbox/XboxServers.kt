package com.limelight.xbox

import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The cloud's servers as the settings show them. [servers]: by name, in the order of the list; empty until the login told them, or when it did not ([failed]).
 * [automatic]: the one Microsoft gives. [chosen]: the player's own, also when the login no longer lists it. [ms]: the way there and back,
 * [SILENT] without an answer; one that is missing is on its way. [refused]: those that refused a start and rest for a while.
 */
internal data class CloudServers(val servers: List<String> = emptyList(), val automatic: String? = null, val chosen: String? = null, val ms: Map<String, Int> = emptyMap(),
                                 val refused: Set<String> = emptySet(), val failed: Boolean = false) {
    /** The chosen one is not there any more: Automatic plays. */
    val gone: Boolean get() = chosen != null && servers.isNotEmpty() && chosen !in servers
    /** The one that would play now, as far as it is known: until the login tells its servers, the chosen one is taken to be there. */
    val plays: String? get() = chosen?.takeIf { (servers.isEmpty() || it in servers) && it !in refused } ?: automatic

    companion object { const val SILENT = -1 }
}

/** The choice of the cloud's server. Nothing is measured but while [attend] runs, and nothing but the choice is kept beyond [leave]. The main thread's. */
internal interface XboxServers {
    val state: StateFlow<CloudServers>

    /** The XBOX settings open: the choice is known from now on, whatever the login says later. */
    fun enter()

    /**
     * The XBOX settings are on the screen: learns the servers and measures those without a number, the likely nearest first; once all are in the list is in
     * their order. Then does what [opened] asks for, until its caller leaves: a list that closes cuts nothing off.
     */
    suspend fun attend()

    /** The list is about to open: it stands in the order of the numbers. */
    fun arrange()

    /** The list is open: what is missing, and numbers older than a minute, are to be measured in their places. */
    fun opened()

    /** The player chose [name]; null: Automatic. */
    fun choose(name: String?)

    /** The settings are gone, and the numbers with them. */
    fun leave()

    /** The account is gone, and what servers refused it. */
    fun forget()
}

internal class XboxLiveServers(private val tokens: () -> XboxTokens, private val store: XboxStore, private val clock: XboxClock, private val log: XboxLog,
                               private val streaming: () -> Boolean, private val io: CoroutineDispatcher = Dispatchers.IO, private val rest: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
                               private val ping: () -> XboxPing = ::XboxAzurePing) : XboxServers {
    private val flow = MutableStateFlow(CloudServers())
    override val state: StateFlow<CloudServers> get() = flow

    /** When the last whole round was in; null: there was none yet. */
    private var roundAt: Long? = null
    /** One round at a time; the next waits, since the one before may be cut off with its screen. */
    private val turn = Mutex()
    private val wanted = Channel<Unit>(Channel.CONFLATED)
    /** The settings open: while one screen follows another there may be two. */
    private var screens = 0

    override fun enter() {
        screens++
        show()
    }

    override suspend fun attend() {
        measure()
        for (list in wanted) refresh()
    }

    override fun opened() { wanted.trySend(Unit) }

    suspend fun measure() = turn.withLock { first() }

    /** The first round, or the rest of it. */
    private suspend fun first() {
        flow.update { it.copy(failed = false) }
        if (learn() && roundAt == null) {
            ask(flow.value.run { (listOfNotNull(plays, automatic) + servers).distinct().filter { it !in ms } })
            if (flow.value.run { servers.all(ms::containsKey) }) {
                roundAt = clock.now()
                // The last number is read before the rows go
                rest(SETTLED_MS)
                arrange()
            }
        }
    }

    /** The first round if there was none, else a new one once the numbers are old. */
    suspend fun refresh() = turn.withLock {
        val before = roundAt
        if (before == null) first()
        else if (clock.now() - before >= FRESH_MS) {
            ask(flow.value.run { (listOfNotNull(plays, automatic) + servers).distinct() })
            roundAt = clock.now()
        }
    }

    override fun arrange() = flow.update { now -> if (roundAt == null) return@update now
         now.copy(servers = now.servers.sortedBy { name -> now.ms[name]?.takeIf { it != CloudServers.SILENT } ?: Int.MAX_VALUE }) }

    override fun choose(name: String?) {
        store.server = name
        XboxRegions.rested()
        show()
    }

    override fun leave() {
        screens = maxOf(0, screens - 1)
        if (screens == 0) clear()
    }

    override fun forget() {
        XboxRegions.rested()
        clear()
    }

    private fun clear() {
        wanted.tryReceive()
        flow.value = withChoice(CloudServers())
        roundAt = null
    }

    private fun show() = flow.update(::withChoice)

    private fun withChoice(now: CloudServers): CloudServers {
        val chosen = store.server
        return now.copy(chosen = chosen, refused = (now.servers + listOfNotNull(chosen)).filterTo(HashSet()) { XboxRegions.rests(it, clock.now()) })
    }

    /** Both logins' servers, each once; false when there are none. */
    private suspend fun learn(): Boolean {
        val regions = try {
            runInterruptible(io) { if (!tokens().signedIn) null else regions() }
        } catch (e: XboxException) {
            // The settings were left: the interrupted call says nothing about the servers
            currentCoroutineContext().ensureActive()
            if (e.failure == XboxFailure.CANCELLED) throw CancellationException("stopped")
            log.line("servers: not known, ${e.message}")
            null
        }
        if (regions == null) {
            // The numbers go, and the round that brought them is none any more
            flow.value = withChoice(CloudServers(failed = true))
            roundAt = null
            return false
        }
        val automatic = (regions.firstOrNull { it.default } ?: regions.first()).name
        // While a login has a fault, nobody knows whether it still has the chosen one
        val names = (regions.map { it.name } + listOfNotNull(store.server.takeIf { faulty })).distinct()
        if (flow.value.servers.toSet() != names.toSet()) flow.update { it.copy(servers = XboxPlaces.near(automatic, names)) }
        flow.update { it.copy(automatic = automatic, failed = false) }
        show()
        return true
    }

    /** The last [regions] left a login out for a fault, not because the account may not use its offer. */
    @Volatile private var faulty = false

    /** What the logins that work list; each is asked only when it is not known, and a refusal or a fault of one says nothing about the other. */
    private fun regions(): List<XboxRegion>? {
        faulty = false
        return XboxOffering.entries.filter { it.cloud }.flatMap { offering ->
            try {
                tokens().streaming(offering).regions
            } catch (e: XboxException) {
                if (e.failure in XboxCloud.FOR_ALL) throw e
                log.line("servers: ${e.message}")
                if (!XboxCloud.definite(e)) faulty = true
                emptyList()
            }
        }.ifEmpty { null }
    }

    /** Leaves at once when its caller does: what still waits for an answer is cut off. */
    private suspend fun ask(names: List<String>) {
        val ping = ping()
        val calls = CoroutineScope(io)
        try {
            val turns = Semaphore(AT_ONCE)
            coroutineScope {
                names.map { name ->
                    async {
                        turns.withPermit {
                            if (streaming()) return@withPermit
                            val answer = calls.async { runCatching { ping.ms(name) }.getOrNull() }
                            val ms = withTimeoutOrNull(LIMIT_MS) { answer.await() }
                            flow.update { it.copy(ms = it.ms + (name to (ms ?: CloudServers.SILENT))) }
                        }
                    }
                }.awaitAll()
            }
        } finally {
            calls.cancel()
            withContext(kotlinx.coroutines.NonCancellable) { ping.close() }
        }
    }

    companion object {
        const val AT_ONCE = 8
        /** For one server, its name looked up and every try. */
        const val LIMIT_MS = 5_000L
        /** As long as a number takes to come in ([com.limelight.shell.ui.Orbit]). */
        const val SETTLED_MS = 520L
        /** So long the numbers are good for another opening of the list. */
        const val FRESH_MS = 60_000L
    }
}

/** Measures the way to a server. [close] cuts off what still waits. */
internal interface XboxPing : AutoCloseable {
    /** There and back, in ms: the shortest of some tries; null without an answer. Blocking. */
    fun ms(server: String): Int?
}

/**
 * The way to Azure in the server's own region, by opening a connection and closing it: nothing is sent. The service's test servers, which its login names,
 * answered nothing at all (2026-12-28), and the names of its servers are Azure's.
 */
internal class XboxAzurePing : XboxPing {
    private val open = ConcurrentHashMap.newKeySet<Socket>()
    @Volatile private var closed = false

    override fun ms(server: String): Int? {
        val name = server.lowercase().takeIf { it.isNotEmpty() && it.all { c -> c in 'a'..'z' || c in '0'..'9' } } ?: return null
        return ms(InetAddress.getByName("$name.$HOST"), 443)
    }

    fun ms(address: InetAddress, port: Int): Int? {
        var best: Double? = null
        repeat(TRIES) {
            // One that did not answer once is not asked again: its row would only wait longer
            val ms = connect(address, port) ?: return best?.let(::whole)
            best = minOf(best ?: ms, ms)
        }
        return best?.let(::whole)
    }

    private fun whole(ms: Double) = Math.round(ms).toInt().coerceAtLeast(1)

    private fun connect(address: InetAddress, port: Int): Double? {
        val socket = Socket()
        open += socket
        val from = System.nanoTime()
        fun since() = (System.nanoTime() - from) / 1e6
        return try {
            if (closed) null else { socket.connect(InetSocketAddress(address, port), WAIT_MS); since() }
        } catch (e: ConnectException) {
            // "Connection refused" comes from the server itself, as fast as any answer; other failures of this kind (unreachable, timed out) do not
            if ("REFUSED" in e.toString().uppercase()) since() else null
        } catch (_: java.io.IOException) {
            null
        } finally {
            open -= socket
            runCatching { socket.close() }
        }
    }

    override fun close() {
        closed = true
        open.forEach { runCatching { it.close() } }
    }

    private companion object {
        /** Microsoft's own endpoint with one address in every region. */
        const val HOST = "handler.control.monitor.azure.com"
        const val TRIES = 3
        const val WAIT_MS = 2_000
    }
}

/** Where Azure's regions are, roughly: enough to ask the likely nearest first. */
internal object XboxPlaces {
    private val at = mapOf("WESTEUROPE" to (52 to 5), "SWEDENCENTRAL" to (61 to 17), "UKSOUTH" to (51 to 0), "EASTUS" to (37 to -79), "EASTUS2" to (37 to -78), "NORTHCENTRALUS" to (42 to -88),
        "SOUTHCENTRALUS" to (29 to -98), "WESTUS" to (37 to -122), "WESTUS2" to (47 to -120), "WESTUS3" to (33 to -112), "MEXICOCENTRAL" to (21 to -100), "BRAZILSOUTH" to (-23 to -47),
        "CHILECENTRAL" to (-33 to -71), "JAPANEAST" to (36 to 140), "KOREACENTRAL" to (37 to 127), "CENTRALINDIA" to (19 to 74), "SOUTHINDIA" to (13 to 80), "AUSTRALIAEAST" to (-34 to 151),
        "AUSTRALIASOUTHEAST" to (-38 to 145))

    /** [names] by their distance from [server], itself first; those of unknown place at the end, by name. */
    fun near(server: String, names: List<String>): List<String> {
        val here = at[server.uppercase()]
        return names.sortedWith(compareBy({ it != server }, { distance(here, at[it.uppercase()]) }, { it }))
    }

    private fun distance(a: Pair<Int, Int>?, b: Pair<Int, Int>?): Double {
        if (a == null || b == null) return Double.MAX_VALUE
        val east = Math.floorMod(b.second - a.second + 180, 360) - 180
        val north = (b.first - a.first).toDouble()
        val narrow = east * cos((a.first + b.first) / 2.0 * PI / 180)
        return sqrt(north * north + narrow * narrow)
    }
}
