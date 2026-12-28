package com.limelight.xbox

import java.util.Collections

/**
 * The sessions the service was not yet told to end (5.6), kept on the device so that a crash, a lost network or a killed app leaves none
 * open: the hours of the cloud are the player's. Each belongs to the account that started it: another one's token cannot end it. A start whose answer
 * never came may have made a session as well ([unanswered]).
 */
internal class XboxLeftSessions(private val store: XboxStore, private val log: XboxLog, private val clock: XboxClock = SystemXboxClock,
                                private val wall: () -> Long = System::currentTimeMillis, private val api: (XboxOffering) -> XboxApi) {
    /** [address]: region host and session path; [account]: [XboxStore.account] of its start at [at], null when it was not known. */
    data class Left(val offering: XboxOffering, val address: String, val account: String?, val at: Long) {
        val text: String get() = "${offering.id} $address ${account ?: NOBODY} $at"

        companion object {
            private const val NOBODY = "-"

            fun read(line: String, now: Long): Left? = line.split(' ').let { parts ->
                Left(XboxOffering.of(parts[0]) ?: return null, parts.getOrNull(1) ?: return null, parts.getOrNull(2)?.takeIf { it != NOBODY }, parts.getOrNull(3)?.toLongOrNull() ?: now)
            }
        }
    }

    fun left(offering: XboxOffering, address: String) = Left(offering, address, store.account, wall())

    fun all(): List<Left> = store.pendingSession.orEmpty().lines().mapNotNull { Left.read(it, wall()) }

    /** Writes [left] down in place of [before]. It belongs to a session of this run until [release]. */
    fun keep(left: Left, before: Left? = null) = synchronized(LOCK) {
        before?.let(running::remove)
        running += left
        write(all() - setOfNotNull(before) - left + left)
    }

    /** [left] is over on the service, or was never there. */
    fun drop(left: Left) = synchronized(LOCK) {
        running -= left
        write(all().filter { it.address != left.address })
    }

    /** The session that kept [left] is gone from this run; what is still written down is ended by the next [endAll]. */
    fun release(left: Left) { running -= left }

    private fun write(entries: List<Left>) { store.pendingSession = entries.takeIf { it.isNotEmpty() }?.joinToString("\n") { it.text } }

    /** Ends every session of the account that is left and that no session of this run plays. */
    fun endAll() {
        endUnanswered()
        for (left in all()) if (left !in running) {
            val account = store.account
            when {
                // The service ends one without a player by itself, long before that
                wall() - left.at !in 0 until OLD_MS -> { log.line("a session from before is too old to be there"); drop(left) }
                left.account == null || left.account == account -> { log.line("a session from before was not ended: ending it"); end(left) }
                account != null -> { log.line("a session of another account is left to the service"); drop(left) }
                // Whose sign-in this is will be known soon
                else -> {}
            }
        }
    }

    /**
     * The start of [title] got no answer: the service may have a session for it. It is looked for in the service's list, only in this run and only for
     * some minutes, since by its title alone it could later be the player's game on another device.
     */
    fun unanswered(offering: XboxOffering, title: String) {
        unanswered += Unanswered(offering, title, store.account, clock.now())
    }

    /** A new start takes the place of an unanswered one, and its own session must not be taken for that one's. */
    fun starting() = synchronized(ASKING) { unanswered.clear() }

    fun endUnanswered() = synchronized(ASKING) {
        for (start in synchronized(unanswered) { unanswered.toList() }) {
            if (clock.now() - start.at !in 0 until UNANSWERED_MS || start.account != null && store.account.let { it != null && it != start.account }) { unanswered -= start; continue }
            // A stop interrupts this thread
            val interrupted = Thread.interrupted()
            try {
                // No session was there before the start, or it would not have been made; the list may lag behind, so an empty one is asked for again
                val made = activeSessions(start.offering).filter { it.title == null || it.title == start.title }
                if (made.isNotEmpty() && made.map { delete(start.offering, it.address) }.all { it }) unanswered -= start
            } catch (e: XboxException) {
                log.line("$ACTIVE: not known whether the start made a session (${e.failure})")
            } finally {
                if (interrupted) Thread.currentThread().interrupt()
            }
        }
    }

    /** Whether a session is left that no session of this run plays. */
    private val any: Boolean get() = unanswered.isNotEmpty() || all().any { it !in running }

    /** Ends what is left as soon as the service can be reached, trying for some minutes. Blocking. */
    fun endInTime() {
        for (wait in AGAIN_MS) {
            clock.sleep(wait)
            endAll()
            if (!any) return
        }
    }

    /** Ends [left] and forgets it once the service confirmed; else it stays written down. */
    fun end(left: Left): Boolean {
        // A stop interrupts this thread; the session must be ended all the same
        val interrupted = Thread.interrupted()
        try {
            val ended = !XboxTokens.isServiceHost(left.address) || delete(left.offering, left.address)
            if (ended) drop(left)
            return ended
        } catch (e: XboxException) {
            log.line("$DELETE: not confirmed (${e.failure}), kept for later")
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
                of(service).endAll()
            }
        }

        private fun of(service: XboxService) = XboxLeftSessions(service.store, service.log) { XboxApi(service.http, service.tokens, XboxIdentity.WINDOWS, service.log, it) }

        /** The end of a session was not confirmed, mostly because the network is gone, which ended the stream as well: tried again until it is back. */
        fun endLater(service: XboxService) {
            if (!later.compareAndSet(false, true)) return
            kotlin.concurrent.thread(name = "xbox-left", isDaemon = true) {
                try { of(service).endInTime() } finally { later.set(false) }
            }
        }
        private val later = java.util.concurrent.atomic.AtomicBoolean()
        private val AGAIN_MS = longArrayOf(3_000, 5_000, 10_000, 20_000, 40_000, 80_000, 160_000)

        private const val OLD_MS = 24 * 60 * 60_000L
        private const val UNANSWERED_MS = 5 * 60_000L
        private val ASKING = Any()
        private class Unanswered(val offering: XboxOffering, val title: String, val account: String?, val at: Long)
        private val unanswered: MutableList<Unanswered> = Collections.synchronizedList(ArrayList())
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
