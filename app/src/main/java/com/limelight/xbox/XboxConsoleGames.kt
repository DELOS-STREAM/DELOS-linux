package com.limelight.xbox

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** Whether a game is on a console. [UNKNOWN]: no answer yet, or none to be had; it is never shown as "not installed". */
internal enum class XboxInstalled { YES, NO, UNKNOWN }

/** What is installed on the account's consoles, by product id, in memory only. The main thread's; nothing here waits. */
internal interface XboxConsoleGames {
    /** Per console id the product ids of its games. A console without an answer is missing. */
    val state: StateFlow<Map<String, Set<String>>>

    /** The start card or Game info opened: asks for each of [consoles] whose answer is missing or older than a minute. */
    fun look(consoles: Collection<String>)
}

internal fun Map<String, Set<String>>.installed(console: String, product: String): XboxInstalled =
    this[console]?.let { if (product.uppercase() in it) XboxInstalled.YES else XboxInstalled.NO } ?: XboxInstalled.UNKNOWN

/** The signed-in account's; [games] asks the service for one console, blocking. */
internal class XboxLiveConsoleGames(private val scope: CoroutineScope, private val clock: XboxClock, private val log: XboxLog, private val io: CoroutineDispatcher = Dispatchers.IO,
                                    private val games: (String) -> Set<String>) : XboxConsoleGames {
    private val flow = MutableStateFlow(emptyMap<String, Set<String>>())
    override val state: StateFlow<Map<String, Set<String>>> get() = flow
    private val askedAt = HashMap<String, Long>()
    private val asking = HashMap<String, Job>()

    override fun look(consoles: Collection<String>) {
        for (id in consoles) {
            if (asking[id]?.isActive == true || askedAt[id]?.let { clock.now() - it < FRESH_MS } == true) continue
            asking[id] = scope.launch {
                try {
                    val found = runInterruptible(io) { games(id) }
                    askedAt[id] = clock.now()
                    flow.update { it + (id to found) }
                } catch (e: XboxException) {
                    // An older answer may be wrong by now, and nothing says so: not known. The next look asks again
                    askedAt -= id
                    flow.update { it - id }
                    log.line("installed: not known, ${e.message}")
                }
            }
        }
    }

    /** The account signs out, or another one signs in. */
    fun forget() {
        asking.values.forEach { it.cancel() }
        asking.clear()
        askedAt.clear()
        flow.value = emptyMap()
    }

    companion object { const val FRESH_MS = 60_000L }
}
