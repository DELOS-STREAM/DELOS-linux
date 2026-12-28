package com.limelight.xbox

import java.util.Collections

/**
 * The sessions the service was not yet told to end (5.6), kept on the device so that a crash, a lost network or a killed app leaves none
 * open: the hours of the cloud are the player's. One that is asked for is written down before the request: an answer that never came may
 * hide a session, which is then found in the service's own list ([UNKNOWN]).
 */
internal class XboxLeftSessions(private val store: XboxStore, private val log: XboxLog, private val api: (XboxOffering) -> XboxApi) {
    /** [address]: region host and session path, or [UNKNOWN]. */
    data class Left(val offering: XboxOffering, val address: String) {
        val text: String get() = if (offering == XboxOffering.HOME) address else "${offering.id} $address"
    }

    fun all(): List<Left> = store.pendingSession.orEmpty().lines().filter { it.isNotBlank() }.map { line ->
        XboxTarget.read(line).let { Left(it.offering, it.id) }
    }

    /** Writes [left] down in place of [before]. It belongs to a session of this run until [release]. */
    fun keep(left: Left, before: Left? = null) = synchronized(LOCK) {
        before?.let(running::remove)
        running += left
        write(all() - setOfNotNull(before) - left + left)
    }

    /** [left] is over on the service, or was never there. */
    fun drop(left: Left) = synchronized(LOCK) {
        running -= left
        write(all() - left)
    }

    /** The session that kept [left] is gone from this run; what is still written down is ended by the next [endAll]. */
    fun release(left: Left) { running -= left }

    private fun write(entries: List<Left>) { store.pendingSession = entries.takeIf { it.isNotEmpty() }?.joinToString("\n") { it.text } }

    /** Ends every session that is left and that no session of this run plays. */
    fun endAll() {
        for (left in all()) if (left !in running) {
            log.line("a session from before was not ended: ending it")
            end(left)
        }
    }

    /** Ends [left] and forgets it once the service confirmed; else it stays written down. */
    fun end(left: Left): Boolean {
        // A stop interrupts this thread; the session must be ended all the same
        val interrupted = Thread.interrupted()
        try {
            val ended = when {
                left.address == UNKNOWN -> active(left.offering).all { delete(left.offering, it) }
                !XboxTokens.isServiceHost(left.address) -> true
                else -> delete(left.offering, left.address)
            }
            if (ended) drop(left)
            return ended
        } catch (e: XboxException) {
            log.line("$DELETE: not confirmed (${e.failure}), kept for the next start")
            return false
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun delete(offering: XboxOffering, address: String): Boolean {
        val answer = api(offering).send(DELETE, "DELETE", address, limitMs = LIMIT_MS)
        log.line("$DELETE: HTTP ${answer.code}")
        val over = answer.ok || answer.code == 404 || answer.code == 410
        if (over) ended += address
        return over
    }

    /**
     * The addresses of the cloud sessions the service has for this account, also those of the player's other devices, without the ones that
     * were ended already: the list may lag behind.
     */
    fun active(offering: XboxOffering): List<String> = activeSessions(offering).map { it.address }

    /** A session of the service's list; [title]: what it plays, when the list says so. Personal: never logged. */
    class Active(val address: String, val title: String?)

    fun activeSessions(offering: XboxOffering): List<Active> {
        val api = api(offering)
        val base = api.cloudBase()
        val answer = api.send(ACTIVE, "GET", "$base/v5/sessions/${offering.sessions}/active")
        if (!answer.ok) {
            log.line("$ACTIVE: HTTP ${answer.code} ${errorCode(answer.body).orEmpty()}")
            // Without a list there is nothing to end
            if (answer.code == 404) return emptyList()
            throw XboxException(XboxFailure.REFUSED, ACTIVE, answer.code, errorCode(answer.body))
        }
        val paths = LinkedHashMap<String, String?>()
        fun look(element: com.google.gson.JsonElement) {
            when {
                element.isJsonArray -> element.asJsonArray.forEach(::look)
                element.isJsonObject -> element.asJsonObject.entrySet().forEach { (key, value) ->
                    val path = value.takeIf { it.isJsonPrimitive }?.asString?.trim('/')
                    if (key in PATHS && path != null && SESSION_PATH.matches(path)) paths["$base/$path"] = element.asJsonObject.text("titleId") else look(value)
                }
            }
        }
        runCatching { com.google.gson.JsonParser.parseString(answer.body) }.getOrNull()?.let(::look)
        val open = paths.filterKeys { it !in synchronized(ended) { ended.toSet() } }
        log.line("$ACTIVE: HTTP ${answer.code}, ${paths.size} listed, ${open.size} open")
        return open.map { (address, title) -> Active(address, title) }
    }

    companion object {
        /** At the start of the app: a crash may have left a session open. Asks nobody anything when none is written down. */
        fun endAtStart(service: XboxService) {
            if (service.store.pendingSession == null) return
            kotlin.concurrent.thread(name = "xbox-left", isDaemon = true) {
                XboxLeftSessions(service.store, service.log) { XboxApi(service.http, service.tokens, XboxIdentity.WINDOWS, service.log, it) }.endAll()
            }
        }

        /** A session that was asked for and never answered. */
        const val UNKNOWN = "?"
        private const val DELETE = "session end"
        /** How long the service may take to end a session. */
        const val LIMIT_MS = 5_000L
        private const val ACTIVE = "active sessions"
        private val PATHS = setOf("sessionPath", "path")
        private val SESSION_PATH = Regex("""v\d+/sessions/[A-Za-z0-9_\-./]+""")
        private val LOCK = Any()
        /** What this run of the app plays now. */
        private val running: MutableSet<Left> = Collections.synchronizedSet(HashSet())
        /** What this run of the app ended. */
        private val ended: MutableSet<String> = Collections.synchronizedSet(HashSet())
    }
}
