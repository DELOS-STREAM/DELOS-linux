package com.limelight.xbox

import com.google.gson.JsonObject
import com.limelight.online.HttpsAnswer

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
internal class XboxStateMachine(private val startedAt: Long) {
    private val seen = ArrayList<String>()
    private var connected = false
    private var queued = 0L
    private var queuedSince: Long? = null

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
            now - startedAt - queued >= START_LIMIT_MS -> XboxStep.Fail(XboxFailure.TIMED_OUT, state)
            state == "ReadyToConnect" && !connected -> XboxStep.Connect.also { connected = true }
            else -> XboxStep.Wait
        }
    }

    companion object {
        const val START_LIMIT_MS = 60_000L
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

/**
 * One session on a console (5): play, state, connect, the offer and candidate exchange, keepalive and delete. [close] must run on every
 * way out. Blocking, from one thread; only the keepalive has its own.
 */
internal class XboxSession(private val api: XboxApi, private val tokens: XboxTokens, private val store: XboxStore, private val clock: XboxClock,
                           private val log: XboxLog) : AutoCloseable {
    /** Region host and session path; the keepalive reads it from its own thread. */
    @Volatile private var address: String? = null
    private var keepalive: AutoCloseable? = null

    /** Every state seen, over all tries; a new try starts with "play". */
    val states = ArrayList<String>()

    /** Set by the keepalive when the service no longer has the session, or says why it ended it. */
    @Volatile var ended: String? = null
        private set

    /** Starts a session on [console] and returns when the service wants the offer. A console that is still waking is asked again (4.2, 5.5). */
    fun start(console: XboxConsole, locale: String, timezoneOffsetMinutes: Int) {
        endPending()
        for (attempt in 1..START_TRIES) {
            try {
                play(console, locale, timezoneOffsetMinutes)
                provision()
                break
            } catch (e: XboxException) {
                if (e.failure != XboxFailure.CONSOLE_BUSY || attempt == START_TRIES) throw e
                log.line("start: try $attempt refused by the console, again in ${RETRY_MS / 1000} s")
                delete()
                clock.sleep(RETRY_MS)
            }
        }
        startKeepalive()
    }

    private fun play(console: XboxConsole, locale: String, timezoneOffsetMinutes: Int) {
        states += "play"
        val base = api.base ?: throw XboxException(XboxFailure.UNREADABLE, PLAY)
        val answer = api.send(PLAY, "POST", "$base/v5/sessions/home/play", playBody(console.id, api.identity, locale, timezoneOffsetMinutes))
        if (!answer.ok) {
            val code = errorCode(answer.body)
            log.line("$PLAY: HTTP ${answer.code} ${code.orEmpty()}")
            val failure = if (code == "AgentCommandError") XboxFailure.CONSOLE_BUSY else if (answer.code == 400) XboxFailure.CANNOT_START else XboxFailure.REFUSED
            throw XboxException(failure, PLAY, answer.code, code)
        }
        val o = answer.objectOrFail(PLAY, log)
        log.hide(o.text("sessionId"))
        val path = o.text("sessionPath")?.trim('/')?.ifEmpty { null } ?: throw XboxException(XboxFailure.UNREADABLE, PLAY, answer.code, "no_session_path")
        address = "$base/$path"
        store.pendingSession = address
    }

    private fun provision() {
        val machine = XboxStateMachine(clock.now())
        var logged = 0
        while (true) {
            val answer = XboxStateAnswer.read(own(STATE, "GET", "state").objectOrGone(STATE))
            val step = machine.next(answer, clock.now())
            machine.sequence.drop(logged).forEach { states += it; log.line("state: $it") }
            logged = machine.sequence.size
            // The rest of the start happens on another host when the service says so; the token goes nowhere but to the service
            answer.transfer?.let(::moveTo)
            when (step) {
                XboxStep.Wait -> {}
                XboxStep.Connect -> connect()
                XboxStep.Negotiate -> return
                is XboxStep.Fail -> {
                    log.line("state: failed with ${step.code ?: "no code"}${answer.message?.let { ": ${log.clean(it).take(200)}" }.orEmpty()}")
                    throw XboxException(step.failure, STATE, 200, step.code)
                }
            }
            clock.sleep(STATE_EVERY_MS)
        }
    }

    private fun moveTo(host: String) {
        val moved = runCatching { java.net.URI(host) }.getOrNull()?.takeIf { XboxTokens.isServiceHost(host) } ?: return
        val now = java.net.URI(address!!)
        if (moved.rawAuthority == now.rawAuthority) return
        address = "https://${moved.rawAuthority}${now.rawPath}"
        store.pendingSession = address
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
    fun exchangeOffer(sdp: String): JsonObject {
        val sent = own(OFFER, "POST", "sdp", parseObject(XboxExchange.offerBody(sdp)))
        if (!sent.ok) throw refusal(OFFER, sent)
        log.line("$OFFER: HTTP ${sent.code}")
        val until = clock.now() + ANSWER_LIMIT_MS
        while (clock.now() < until) {
            clock.sleep(ANSWER_EVERY_MS)
            val response = poll(ANSWER, "sdp") ?: continue
            val exchange = parseObject(response) ?: throw XboxException(XboxFailure.UNREADABLE, ANSWER, 200)
            if (exchange.text("sdp").isNullOrBlank()) {
                val code = errorCode(response)
                log.line("$ANSWER: no description ${code.orEmpty()}")
                throw XboxException(XboxFailure.REFUSED, ANSWER, 200, code ?: "no_sdp")
            }
            return exchange
        }
        throw XboxException(XboxFailure.TIMED_OUT, ANSWER)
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
        if (answer.ok) parseObject(answer.body) else null
    } catch (e: XboxException) {
        if (e.failure == XboxFailure.CANCELLED) throw e
        null
    }

    /** The `exchangeResponse` under [part]; null while it is not ready (204). */
    private fun poll(step: String, part: String): String? {
        val answer = own(step, "GET", part)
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

    private fun startKeepalive() {
        var misses = 0
        keepalive = clock.every(KEEPALIVE_MS) {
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
        val target = address ?: return
        address = null
        end(target)
    }

    private fun endPending() {
        val left = store.pendingSession ?: return
        if (XboxTokens.isServiceHost(left)) {
            log.line("a session from before was not ended: ending it")
            end(left)
        } else {
            store.pendingSession = null
        }
    }

    private fun end(target: String) {
        // A stop interrupts this thread; the session must be ended all the same
        val interrupted = Thread.interrupted()
        try {
            val answer = api.send(DELETE, "DELETE", target, limitMs = DELETE_LIMIT_MS)
            log.line("$DELETE: HTTP ${answer.code}")
            if (answer.ok || gone(answer) != null) store.pendingSession = null
        } catch (e: XboxException) {
            log.line("$DELETE: not confirmed (${e.failure}), kept for the next start")
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    companion object {
        private const val PLAY = "session start"
        private const val STATE = "session state"
        private const val CONNECT = "session connect"
        private const val OFFER = "offer"
        private const val ANSWER = "answer"
        private const val CANDIDATES = "candidates"
        private const val CONFIGURATION = "session configuration"
        private const val KEEPALIVE = "keepalive"
        private const val DELETE = "session end"

        const val STATE_EVERY_MS = 1_000L
        const val ANSWER_EVERY_MS = 500L
        const val ANSWER_LIMIT_MS = 60_000L
        const val KEEPALIVE_MS = 20_000L
        const val DELETE_LIMIT_MS = 5_000L
        const val START_TRIES = 6
        const val RETRY_MS = 5_000L

        /** The body of a console's play request (5.1). */
        fun playBody(consoleId: String, identity: XboxIdentity, locale: String, timezoneOffsetMinutes: Int): JsonObject = json(
            "titleId" to "", "serverId" to consoleId, "clientSessionId" to "", "systemUpdateGroup" to "", "fallbackRegionNames" to emptyList<String>(),
            "settings" to json(
                "nanoVersion" to "V3;WebrtcTransport.dll", "enableOptionalDataCollection" to false, "enableTextToSpeech" to false, "highContrast" to 0,
                "locale" to locale, "useIceConnection" to false, "timezoneOffsetMinutes" to timezoneOffsetMinutes, "sdkType" to "web", "osName" to identity.os))
    }
}
