package com.limelight.xbox

import com.google.gson.JsonObject
import com.limelight.online.HttpsAnswer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import kotlin.concurrent.thread

/** The state of a session as the service reports it (5.2). */
internal class XboxStateAnswer(val state: String, val code: String?, val message: String?, val transfer: String?) {
    companion object {
        fun read(o: JsonObject): XboxStateAnswer {
            val details = o.child("errorDetails")
            // An object whose fields are all null is no error
            return XboxStateAnswer(o.text("state").orEmpty(), details?.text("code"), details?.text("message"), o.text("transferUri"))
        }
    }
}

/** What to do after a state was read. */
internal sealed interface XboxStep {
    data object Wait : XboxStep
    /** Send the transfer token, once. */
    data object Connect : XboxStep
    /** The session is ready for the offer. */
    data object Negotiate : XboxStep
    class Fail(val failure: XboxFailure, val code: String?) : XboxStep
}

/** The decisions of one session's start (5.2): pure, fed with every state answer and the time. */
internal class XboxStateMachine(private val startedAt: Long, private val limitMs: Long = START_LIMIT_MS) {
    private val seen = ArrayList<String>()
    private var connected = false
    private var queued = 0L
    private var queuedSince: Long? = null

    /** How long it waited in the queue, up to [now]. */
    fun queuedMs(now: Long): Long = queued + (queuedSince?.let { now - it } ?: 0)

    /** The states in the order they came, each once per visit. */
    val sequence: List<String> get() = seen

    fun next(answer: XboxStateAnswer, now: Long): XboxStep {
        val state = XboxLog.code(answer.state) ?: "unreadable"
        if (seen.lastOrNull() != state) seen += state
        if (state == "WaitingForResources") {
            val since = queuedSince ?: now.also { queuedSince = it }
            return if (now - since >= QUEUE_LIMIT_MS) XboxStep.Fail(XboxFailure.TIMED_OUT, state) else XboxStep.Wait
        }
        queuedSince?.let { queued += now - it; queuedSince = null }
        return when {
            state == "Provisioned" -> XboxStep.Negotiate
            state == "Failed" || state == "Error" || answer.code != null -> XboxStep.Fail(failureOf(answer.code, answer.message), XboxLog.code(answer.code))
            now - startedAt - queued >= limitMs -> XboxStep.Fail(XboxFailure.TIMED_OUT, state)
            state == "ReadyToConnect" && !connected -> XboxStep.Connect.also { connected = true }
            else -> XboxStep.Wait
        }
    }

    /** The transfer token did not get there. */
    fun connectAgain() { connected = false }

    companion object {
        const val START_LIMIT_MS = 60_000L
        /** A console that sleeps wakes first. */
        const val WAKE_LIMIT_MS = 120_000L
        /** A machine of the cloud has to be made ready first [INFERENCE: one native client waits 300 s]. */
        const val CLOUD_LIMIT_MS = 300_000L
        const val QUEUE_LIMIT_MS = 30 * 60_000L

        /** The table of session errors (5.5). */
        fun failureOf(code: String?, message: String?): XboxFailure {
            val text = "${code.orEmpty()} ${message.orEmpty()}"
            return when {
                "xboxstreaminghelper.cpp" in text -> XboxFailure.CONSOLE_SERVICE_FAILED
                "disabled streaming" in text -> XboxFailure.REMOTE_FEATURES_OFF
                "WNSError" in text -> XboxFailure.CONSOLE_OFFLINE
                "AgentCommandError" in text -> XboxFailure.CONSOLE_BUSY
                else -> XboxFailure.REFUSED
            }
        }
    }
}

/** Where the start of a cloud session is: its [state], and in a queue the whole wait the service expects, in seconds, when it says one. */
internal class XboxQueue(val state: String, val waitSeconds: Long?)

/**
 * One session on a console or in the cloud (5): play, state, connect, the offer and candidate exchange, keepalive and delete. [close] must run on every
 * way out. Blocking, from one thread; only the keepalive and the microphone's offer have their own.
 */
internal class XboxSession(private val api: XboxApi, private val tokens: XboxTokens, private val store: XboxStore, private val clock: XboxClock,
                           private val log: XboxLog, /** The service did not confirm the end: somebody has to try again. */
                           private val notEnded: () -> Unit = {}, /** The chosen server refused; the service's own plays. */ private val serverRefused: (String) -> Unit = {},
                           private val waiting: (XboxQueue) -> Unit = {}) : AutoCloseable {
    private val left = XboxLeftSessions(store, log, clock, api = api::at)
    private var kept: XboxLeftSessions.Left? = null
    private var title = ""
    /** A start of this session got no answer. */
    private var lost = false
    val cloud: Boolean get() = api.offering.cloud

    /** Region host and session path; the keepalive reads it from its own thread. */
    @Volatile private var address: String? = null
    private var keepalive: AutoCloseable? = null

    /** Every state seen, over all tries; a new try starts with "play". */
    val states = ArrayList<String>()

    /** How long the start took until the service wanted the offer, and how much of it the queue; null before that. */
    var startMs: Long? = null
        private set
    var queueMs = 0L
        private set

    /** Set by the keepalive when the service no longer has the session, or says why it ended it. */
    @Volatile var ended: String? = null
        private set

    /**
     * Starts a session with the console or the cloud title [target] and returns when the service wants the offer. A console that is still
     * waking is asked again (4.2, 5.5): one that slept ([asleep]) also when the service did not find it yet, for [XboxStateMachine.WAKE_LIMIT_MS] together.
     */
    fun start(target: XboxTarget, locale: String, timezoneOffsetMinutes: Int, asleep: Boolean = false) {
        left.endAll()
        if (cloud) {
            title = target.id
            log.hide(title)
        }
        val startedAt = clock.now()
        val limit = if (cloud) XboxStateMachine.CLOUD_LIMIT_MS else if (asleep) XboxStateMachine.WAKE_LIMIT_MS else XboxStateMachine.START_LIMIT_MS
        var attempt = 0
        var looked = !cloud
        var refused: XboxRegion? = null
        while (true) {
            attempt++
            try {
                if (!looked) {
                    // A second one would end what plays on another device of the account: the player decides that before (XboxCloud)
                    if (left.active(api.offering).isNotEmpty()) throw XboxException(XboxFailure.REFUSED, ACTIVE, 200, OTHER_SESSION)
                    looked = true
                }
                play(target, locale, timezoneOffsetMinutes)
                provision(limit)
                break
            } catch (e: XboxException) {
                val refusing = if (cloud && e.failure in REGION_REFUSALS && e.code != OTHER_SESSION) api.leaveRegion() else null
                if (refusing != null) {
                    log.line("start: the chosen region refused (${e.message}), now the service's default")
                    refused = refusing
                    delete()
                    continue
                }
                val again = if (asleep) (e.failure == XboxFailure.CONSOLE_BUSY || e.failure == XboxFailure.CONSOLE_OFFLINE) && clock.now() - startedAt < limit
                    else e.failure == XboxFailure.CONSOLE_BUSY && attempt < START_TRIES
                if (cloud || !again) throw e
                log.line("start: try $attempt refused by the console, again in ${RETRY_MS / 1000} s")
                delete()
                clock.sleep(RETRY_MS)
            }
        }
        // Only now it is known that it was the region, not the account or the game: it rests, and the player is told
        refused?.let {
            tokens.refuse(it)
            serverRefused(it.name)
        }
        startMs = clock.now() - startedAt
        startKeepalive(KEEPALIVE_MS)
    }

    private fun play(target: XboxTarget, locale: String, timezoneOffsetMinutes: Int) {
        states += "play"
        val base = api.base ?: throw XboxException(XboxFailure.UNREADABLE, PLAY)
        if (cloud) left.starting()
        val answer = try {
            val url = "$base/v5/sessions/${api.offering.sessions}/play"
            val body = playBody(target, api.identity, locale, timezoneOffsetMinutes)
            if (cloud) api.send(PLAY, "POST", url, body) else finished(base) { api.send(PLAY, "POST", url, body) }
        } catch (e: XboxException) {
            if (cloud) { left.unanswered(api.offering, title); lost = true }
            throw e
        }
        if (!answer.ok) {
            // A plain refusal: there is no session
            val code = errorCode(answer.body)
            log.line("$PLAY: HTTP ${answer.code} ${code.orEmpty()}")
            val failure = if (code == "AgentCommandError") XboxFailure.CONSOLE_BUSY else if (answer.code == 400) XboxFailure.CANNOT_START else XboxFailure.REFUSED
            throw XboxException(failure, PLAY, answer.code, code)
        }
        val o = answer.objectOrFail(PLAY, log)
        log.hide(o.text("sessionId"))
        val path = o.text("sessionPath")?.trim('/')?.ifEmpty { null } ?: throw XboxException(XboxFailure.UNREADABLE, PLAY, answer.code, "no_session_path")
        address = "$base/$path".also(::keep)
        // It is this account's until its end, whoever signs out or in meanwhile
        api.keepAccount()
    }

    /**
     * The answer of [start], a console's. The service has no list to look its session up in, so a player who leaves meanwhile does not cut the request
     * off: it goes on without him, and the session it made is ended.
     */
    private fun finished(base: String, start: () -> HttpsAnswer): HttpsAnswer {
        val answer = CompletableFuture<HttpsAnswer>()
        thread(name = "xbox-play", isDaemon = true) { try { answer.complete(start()) } catch (e: Throwable) { answer.completeExceptionally(e) } }
        try {
            return answer.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (_: InterruptedException) {
            answer.thenAccept { late ->
                val path = parseObject(late.body)?.takeIf { late.ok }?.text("sessionPath")?.trim('/')?.ifEmpty { null } ?: return@thenAccept
                log.line("$PLAY: answered after the player left, ending it")
                val made = left.left(api.offering, "$base/$path").also { left.keep(it) }
                val ended = left.end(made)
                left.release(made)
                if (!ended) notEnded()
            }
            throw XboxException(XboxFailure.CANCELLED, PLAY)
        }
    }

    private fun keep(address: String) {
        val now = left.left(api.offering, address)
        left.keep(now, before = kept)
        kept = now
    }

    private fun provision(limitMs: Long) {
        val machine = XboxStateMachine(clock.now(), limitMs)
        var logged = 0
        var askedAt: Long? = null
        while (true) {
            val o = patiently { own(STATE, "GET", "state") }?.objectOrGone(STATE)
            if (o == null) {
                clock.sleep(STATE_EVERY_MS)
                continue
            }
            val answer = XboxStateAnswer.read(o)
            val step = machine.next(answer, clock.now())
            val news = machine.sequence.drop(logged)
            news.forEach { states += it; log.line("state: $it${if (cloud) " ${XboxLog.fields(o, codes = false)}" else ""}") }
            logged = machine.sequence.size
            queueMs = machine.queuedMs(clock.now())
            if (cloud && step == XboxStep.Wait) {
                val queued = answer.state == QUEUE
                if (queued && askedAt.let { it == null || clock.now() - it >= WAIT_EVERY_MS } || news.isNotEmpty()) {
                    askedAt = clock.now()
                    waiting(XboxQueue(XboxLog.code(answer.state).orEmpty(), if (queued) waitSeconds() else null))
                }
            }
            // The rest of the start happens on another host when the service says so; the token goes nowhere but to the service
            answer.transfer?.let(::moveTo)
            when (step) {
                XboxStep.Wait -> {}
                XboxStep.Connect -> if (patiently { connect() } == null) machine.connectAgain()
                XboxStep.Negotiate -> return
                is XboxStep.Fail -> {
                    log.line("state: failed with ${step.code ?: "no code"}${answer.message?.takeUnless { cloud }?.let { ": ${log.clean(it).take(200)}" }.orEmpty()}")
                    throw XboxException(step.failure, STATE, 200, step.code)
                }
            }
            clock.sleep(STATE_EVERY_MS)
        }
    }

    private var silentSince: Long? = null

    /**
     * Runs a question that is asked again and again: null when no answer came, or the service had a fault, and that has not lasted for [PATIENCE_MS]
     * yet. A place in the queue is not given away for one lost answer.
     */
    private fun <T : Any> patiently(ask: () -> T): T? {
        val from = clock.now()
        try {
            return ask().also { silentSince = null }
        } catch (e: XboxException) {
            if (e.failure != XboxFailure.NO_NETWORK && e.failure != XboxFailure.SERVICE_DOWN) throw e
            if (clock.now() - (silentSince ?: from.also { silentSince = it }) >= PATIENCE_MS) throw e
            return null
        }
    }

    /** The service's estimate of the whole wait for the title (4.3), null without one: it is only told, nothing depends on it. */
    private fun waitSeconds(): Long? = try {
        XboxCloud.wait(api, title, log)
    } catch (e: XboxException) {
        if (e.failure == XboxFailure.CANCELLED) throw e
        null
    }

    private fun moveTo(host: String) {
        val moved = runCatching { java.net.URI(host) }.getOrNull()?.takeIf { XboxTokens.isServiceHost(host) } ?: return
        val now = java.net.URI(address!!)
        if (moved.rawAuthority == now.rawAuthority) return
        address = "https://${moved.rawAuthority}${now.rawPath}".also(::keep)
        log.line("state: the service moved the session to another host")
    }

    private fun connect() {
        val answer = own(CONNECT, "POST", "connect", json("userToken" to tokens.transferToken()))
        if (!answer.ok) {
            val code = errorCode(answer.body)
            log.line("$CONNECT: HTTP ${answer.code} ${code.orEmpty()}")
            throw XboxException(gone(answer) ?: XboxFailure.REFUSED, CONNECT, answer.code, code)
        }
        log.line("$CONNECT: HTTP ${answer.code}")
    }

    /** Sends the offer and waits for the answer; returns its `exchangeResponse`. */
    fun exchangeOffer(sdp: String): JsonObject = exchange(OFFER, ANSWER, XboxExchange.offerBody(sdp), ANSWER_LIMIT_MS)

    /**
     * The same for the second offer, the one with the microphone (11), while the stream runs: from a thread of its own, once nothing else asks.
     * [first]: the description of the first answer, which the service may still hold.
     */
    fun exchangeMicrophone(sdp: String, first: String): JsonObject =
        exchange(MICROPHONE_OFFER, MICROPHONE_ANSWER, XboxExchange.microphoneBody(sdp), MICROPHONE_LIMIT_MS, old = first)

    private fun exchange(offer: String, answer: String, body: String, limitMs: Long, old: String? = null): JsonObject {
        val sent = own(offer, "POST", "sdp", parseObject(body))
        if (!sent.ok) throw refusal(offer, sent)
        log.line("$offer: HTTP ${sent.code}")
        val until = clock.now() + limitMs
        while (clock.now() < until) {
            clock.sleep(ANSWER_EVERY_MS)
            val response = poll(answer, "sdp") ?: continue
            val exchange = parseObject(response) ?: throw XboxException(XboxFailure.UNREADABLE, answer, 200)
            if (exchange.text("sdp").isNullOrBlank()) {
                val code = errorCode(response)
                log.line("$answer: no description ${code.orEmpty()} ${XboxLog.fields(exchange)}")
                throw XboxException(XboxFailure.REFUSED, answer, 200, code ?: "no_sdp")
            }
            if (old == null || exchange.text("sdp") != old) return exchange
        }
        throw XboxException(XboxFailure.TIMED_OUT, answer)
    }

    fun sendCandidates(candidates: List<XboxCandidate>, usernameFragment: String) {
        val sent = own(CANDIDATES, "POST", "ice", parseObject(XboxCandidates.body(candidates, usernameFragment)))
        if (!sent.ok) throw refusal(CANDIDATES, sent)
        log.line("$CANDIDATES: ${candidates.size} sent, HTTP ${sent.code}")
    }

    /** The console's candidates, or null while there are none. */
    fun candidates(): XboxCandidates.Batch? = poll(CANDIDATES, "ice")?.let {
        XboxCandidates.read(it) ?: throw XboxException(XboxFailure.UNREADABLE, CANDIDATES, 200)
    }

    /** The session's configuration, whose addresses are a further way to the console (5.4, step 4); null without one: it is optional. */
    fun configuration(): JsonObject? = try {
        val answer = own(CONFIGURATION, "GET", "configuration")
        log.line("$CONFIGURATION: HTTP ${answer.code}")
        val o = if (answer.ok) parseObject(answer.body) else null
        if (cloud && o != null) log.line("$CONFIGURATION: ${XboxLog.fields(o, codes = false)}")
        // The service may want its pulse more often
        o?.long("keepAlivePulseInSeconds")?.takeIf { it * 1000 < KEEPALIVE_MS }?.let { startKeepalive(it.coerceAtLeast(5) * 1000) }
        o
    } catch (e: XboxException) {
        if (e.failure == XboxFailure.CANCELLED) throw e
        null
    }

    /** The `exchangeResponse` under [part]; null while it is not ready (204). */
    private fun poll(step: String, part: String): String? {
        val answer = patiently { own(step, "GET", part) } ?: return null
        if (answer.code == 204) return null
        if (!answer.ok) throw refusal(step, answer)
        return XboxExchange.response(answer.body) ?: errorCode(answer.body)?.let { throw XboxException(XboxFailure.REFUSED, step, answer.code, it) }
    }

    private fun own(step: String, method: String, part: String, body: JsonObject? = null): HttpsAnswer =
        api.send(step, method, "${address ?: throw XboxException(XboxFailure.SESSION_GONE, step)}/$part", body)

    private fun gone(answer: HttpsAnswer) = XboxFailure.SESSION_GONE.takeIf { answer.code == 404 || answer.code == 410 }

    private fun refusal(step: String, answer: HttpsAnswer): XboxException {
        val code = errorCode(answer.body)
        log.line("$step: HTTP ${answer.code} ${code.orEmpty()}")
        return XboxException(gone(answer) ?: XboxFailure.REFUSED, step, answer.code, code)
    }

    private fun HttpsAnswer.objectOrGone(step: String): JsonObject {
        if (!ok) throw refusal(step, this)
        return parseObject(body) ?: throw XboxException(XboxFailure.UNREADABLE, step, code)
    }

    private fun startKeepalive(everyMs: Long) {
        var misses = 0
        keepalive?.close()
        keepalive = clock.every(everyMs) {
            try {
                val answer = own(KEEPALIVE, "POST", "keepalive", json())
                val reason = parseObject(answer.body)?.text("reason")
                when {
                    gone(answer) != null -> ended = "HTTP ${answer.code}"
                    reason != null && reason != "None" -> ended = XboxLog.code(reason) ?: "unknown"
                }
                log.line("$KEEPALIVE: HTTP ${answer.code}${ended?.let { ", ended: $it" }.orEmpty()}")
                misses = 0
            } catch (e: XboxException) {
                // One missed pulse is nothing; the stream itself tells when the connection is gone
                log.line("$KEEPALIVE: missed ${++misses} (${e.failure})")
            }
        }
    }

    /** Ends the session on the service. One that could not be ended is remembered and ended at the next start. */
    override fun close() {
        keepalive?.close()
        keepalive = null
        delete()
    }

    private fun delete() {
        address = null
        if (lost) {
            lost = false
            left.endUnanswered()
            notEnded()
        }
        val mine = kept ?: return
        kept = null
        val ended = left.end(mine)
        left.release(mine)
        if (!ended) notEnded()
    }

    companion object {
        /** What may only be true of a region that was chosen: the service's default gets a try. */
        private val REGION_REFUSALS = setOf(XboxFailure.REFUSED, XboxFailure.CANNOT_START, XboxFailure.SERVICE_DOWN, XboxFailure.UNREADABLE)
        private const val PLAY = "session start"
        private const val STATE = "session state"
        private const val CONNECT = "session connect"
        private const val OFFER = "offer"
        private const val ANSWER = "answer"
        private const val MICROPHONE_OFFER = "microphone offer"
        private const val MICROPHONE_ANSWER = "microphone answer"
        private const val CANDIDATES = "candidates"
        private const val CONFIGURATION = "session configuration"
        private const val KEEPALIVE = "keepalive"
        private const val ACTIVE = "active sessions"
        /** Our own code: another device of the account plays. */
        private const val OTHER_SESSION = "other_session"
        /** Waiting for a machine of the cloud, and one that is being made ready. */
        const val QUEUE = "WaitingForResources"
        const val MACHINE = "Provisioning"

        /** How often the expected wait is asked for (5.2). */
        const val WAIT_EVERY_MS = 15_000L
        const val STATE_EVERY_MS = 1_000L
        const val ANSWER_EVERY_MS = 500L
        const val ANSWER_LIMIT_MS = 60_000L
        const val MICROPHONE_LIMIT_MS = 20_000L
        const val KEEPALIVE_MS = 20_000L
        /** How long the answers of a start may fail to come: a Wi-Fi that changes, a server that restarts. */
        const val PATIENCE_MS = 30_000L
        /** Of a console that is on. */
        const val START_TRIES = 6
        const val RETRY_MS = 5_000L

        /** The body of a play request (5.1). */
        fun playBody(target: XboxTarget, identity: XboxIdentity, locale: String, timezoneOffsetMinutes: Int): JsonObject = json(
            "titleId" to if (target.cloud) target.id else "", "serverId" to if (target.cloud) "" else target.id, "clientSessionId" to "", "systemUpdateGroup" to "", "fallbackRegionNames" to emptyList<String>(),
            "settings" to json(
                "nanoVersion" to "V3;WebrtcTransport.dll", "enableOptionalDataCollection" to false, "enableTextToSpeech" to false, "highContrast" to 0,
                "locale" to locale, "useIceConnection" to false, "timezoneOffsetMinutes" to timezoneOffsetMinutes, "sdkType" to "web", "osName" to identity.os))
    }
}
