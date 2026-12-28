package com.limelight.xbox

import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue

/** What the run does now, in one short sentence. */
internal enum class XboxStage(val sentence: String) {
    STARTING("Asking the console to start."),
    NEGOTIATING("Agreeing on the video with the console."),
    CONNECTING("Looking for the way to the console."),
    COUNTING("Connected. Counting the video for one minute."),
    ENDING("Ending the session."),
}

/** One variant of the run; [label] is its button. */
internal enum class XboxTest(val label: String, val identity: XboxIdentity, val offer: XboxOfferProfile) {
    STANDARD("Test 1 (start here)", XboxIdentity.WINDOWS, XboxOfferProfile.BROWSER),
    SIZED_OFFER("Test 2", XboxIdentity.WINDOWS, XboxOfferProfile.SIZED),
    ANDROID_IDENTITY("Test 3", XboxIdentity.ANDROID, XboxOfferProfile.BROWSER),
}

/** Everything a run found out. Holds nothing secret, so all of it may be shown and logged ([lines]). */
internal class XboxReport(val test: XboxTest) {
    var states: List<String> = emptyList()
    val links = ArrayList<XboxLink>()
    var answer: List<String> = emptyList()
    var channelVersions: String? = null
    var localCandidates: List<String> = emptyList()
    val remoteCandidates = ArrayList<String>()
    val triedCandidates = ArrayList<String>()
    var path: String? = null
    var channelsReady = false
    val seconds = ArrayList<XboxSecond>()
    var endReason: String? = null
    var failure: XboxException? = null

    /** Whether video came, and how well, in one sentence. */
    fun verdict(): String {
        failure?.let { return it.failure.sentence }
        val last = seconds.lastOrNull()
        return when {
            last == null || last.packetsTotal == 0L -> "The console connected, but no video came."
            last.framesTotal == 0L -> "Video packets came, but not one whole picture."
            else -> "It works: ${last.picture ?: "unknown size"}, ${rounded(framesPerSecond())} pictures and ${rounded(megabits())} Mbit per second."
        }
    }

    private fun length() = seconds.sumOf { it.durationMs }.coerceAtLeast(1)
    fun framesPerSecond() = seconds.sumOf { it.frames } * 1000.0 / length()
    fun megabits() = seconds.sumOf { it.videoBytes } * 8 / 1000.0 / length()

    fun lines(): List<String> = buildList {
        add(verdict())
        failure?.let { add("Failed step: ${it.step}, HTTP ${it.status ?: "none"}, code ${it.code ?: "none"} (${it.failure})") }
        add("Test: ${test.name}, identity ${test.identity.os}, offer ${test.offer.name}")
        add("Session: ${counted(states, " → ")}")
        if (links.isNotEmpty()) add("Connection: ${links.joinToString(" → ")}")
        answer.forEach { add("Answer: $it") }
        channelVersions?.let { add("Channel versions: $it") }
        if (localCandidates.isNotEmpty()) add("Our addresses: ${counted(localCandidates, ", ")}")
        if (remoteCandidates.isNotEmpty()) add("The console's addresses: ${counted(remoteCandidates, ", ")}")
        if (triedCandidates.isNotEmpty()) add("Tried: ${counted(triedCandidates, ", ")}")
        path?.let { add("Path in use: $it") }
        if (XboxLink.SECURED in links) add("Data channels: ${if (channelsReady) "started" else "not started"}")
        endReason?.let { add("Ended by the service: $it") }
        val last = seconds.lastOrNull() ?: return@buildList
        add("Size: first ${last.firstPicture ?: "none"}, last ${last.picture ?: "none"}, ${last.pictureChanges} changes, H.264 profile ${last.profile} level ${last.level}")
        add("Pictures: ${last.framesTotal} whole, ${last.framesDamagedTotal} damaged, ${rounded(framesPerSecond())} per second over ${seconds.size} s, ${last.keyframesTotal} keyframes")
        add("Mbit/s: ${rounded(megabits())} on average, ${rounded(seconds.maxOf { it.megabits })} at most, ${test.identity.bitsPerSecond / 1_000_000} asked for")
        add("Packets: ${last.packetsTotal} received, ${last.packetsLostTotal} lost, ${last.packetsRecoveredTotal} repaired, ${last.nacksTotal} asked again, ${last.keyframeRequestsTotal} keyframe requests")
        add("Sound packets: ${last.audioPacketsTotal}; unknown packets: ${last.unknownPacketsTotal}")
        add("Per second (pictures/Mbit): " + seconds.joinToString(" ") { "${it.frames}/${rounded(it.megabits)}" })
    }

    companion object {
        fun rounded(value: Double): String = String.format(Locale.ROOT, "%.1f", value)

        /** Neighbouring equal items as one with their number. */
        private fun counted(items: List<String>, separator: String): String {
            val groups = ArrayList<Pair<String, Int>>()
            for (item in items) {
                val last = groups.lastOrNull()
                if (last?.first == item) groups[groups.size - 1] = item to last.second + 1 else groups += item to 1
            }
            return groups.joinToString(separator) { (item, n) -> if (n == 1) item else "$item ×$n" }
        }
    }
}

/**
 * The first light on a console: starts a session, connects, counts the incoming video for a minute and ends the session, whatever happens
 * on the way. Blocking; an interrupt of the thread stops it (the session is still ended).
 */
internal class XboxFirstLight(
    private val http: XboxHttp, private val tokens: XboxTokens, private val store: XboxStore, private val transports: XboxTransportFactory,
    private val clock: XboxClock, private val log: XboxLog, private val uuid: () -> String,
) {
    interface Progress {
        fun stage(stage: XboxStage)
        fun second(second: XboxSecond)
    }

    fun consoles(): List<XboxConsole> = XboxApi(http, tokens, XboxIdentity.WINDOWS, log).consoles()

    fun run(console: XboxConsole, test: XboxTest, locale: String, timezoneOffsetMinutes: Int, progress: Progress): XboxReport {
        val report = XboxReport(test)
        log.line("run: test ${test.name}, identity ${test.identity.os}, offer ${test.offer.name}")
        val api = XboxApi(http, tokens, test.identity, log)
        val session = XboxSession(api, tokens, store, clock, log)
        try {
            progress.stage(XboxStage.STARTING)
            // The region that knows the console is the one that starts it
            api.consoles()
            try {
                session.start(console, locale, timezoneOffsetMinutes)
            } finally {
                report.states = session.states.toList()
            }
            Run(session, report, progress).stream()
        } catch (e: XboxException) {
            report.failure = e
        } finally {
            progress.stage(XboxStage.ENDING)
            session.close()
        }
        report.lines().forEach { log.line("result: $it") }
        return report
    }

    /** The part of a run that has a transport. */
    private inner class Run(private val session: XboxSession, private val report: XboxReport, private val progress: Progress) {
        private val inbox = LinkedBlockingQueue<XboxEvent>()
        private val local = ArrayList<XboxCandidate>()
        private var localComplete = false
        private val tried = HashSet<String>()
        private var pathFoundAt: Long? = null
        private var keyframeRequests = 0
        private lateinit var transport: XboxTransport
        private lateinit var channels: XboxChannels

        fun stream() {
            progress.stage(XboxStage.NEGOTIATING)
            val bitrate = report.test.identity.bitsPerSecond
            val opened = transports.open(XboxOffer.audioSection(), XboxOffer.videoSection(report.test.offer, bitrate), bitrate) { inbox.put(it) }
                ?: throw XboxException(XboxFailure.TRANSPORT, "transport")
            opened.use {
                transport = it
                channels = XboxChannels(it, store.installId, uuid, clock::now, log)
                negotiate(bitrate)
                progress.stage(XboxStage.CONNECTING)
                connect()
                progress.stage(XboxStage.COUNTING)
                count()
            }
        }

        private fun negotiate(bitrate: Int) {
            val own = transport.offer()?.let(XboxDescription::read) ?: throw XboxException(XboxFailure.TRANSPORT, "offer")
            val peer = XboxLocalPeer(own.usernameFragment ?: throw XboxException(XboxFailure.TRANSPORT, "offer"), own.password.orEmpty(),
                own.fingerprint.orEmpty().substringAfter(' '), own.sessionId ?: "1")
            log.hide(peer.usernameFragment, peer.password, peer.fingerprint, peer.sessionId)
            val offer = XboxOffer.build(report.test.offer, bitrate, peer)
            XboxDescription.read(offer).redacted().forEach { log.line("offer: $it") }

            val exchange = session.exchangeOffer(offer)
            val sdp = exchange.text("sdp")!!
            val answer = XboxDescription.read(sdp)
            log.hide(answer.usernameFragment, answer.password, answer.fingerprint?.substringAfter(' '), answer.sessionId)
            answer.redacted().forEach { log.line("answer: $it") }
            report.answer = answer.media.map { it.summary() }
            report.channelVersions = XboxExchange.channelVersions(exchange)
            answer.problem()?.let { throw XboxException(XboxFailure.REFUSED, "answer", 200, it) }
            if (!transport.setAnswer(sdp)) throw XboxException(XboxFailure.UNREADABLE, "answer", 200, "not_accepted_by_transport")

            val until = clock.now() + GATHER_LIMIT_MS
            while (!localComplete && clock.now() < until) next(until)
            report.localCandidates = local.map { it.kind }
            session.sendCandidates(local, peer.usernameFragment)
        }

        private fun connect() {
            val ipv6 = local.any { XboxAddress.routedIpv6(it.address) }
            session.configuration()?.child("serverDetails")?.let { offerCandidates(XboxCandidates.fromConfiguration(it), ipv6) }
            val startedAt = clock.now()
            var nextPoll = startedAt
            var complete = false
            while (XboxLink.SECURED !in report.links) {
                val now = clock.now()
                pathFoundAt.let { found ->
                    if (found != null && now - found >= SECURE_LIMIT_MS) throw XboxException(XboxFailure.NOT_SECURED, "secured connection")
                    if (found == null && now - startedAt >= PATH_LIMIT_MS) throw XboxException(XboxFailure.NO_PATH, "network path")
                }
                if (!complete && now >= nextPoll) {
                    session.candidates()?.let { batch ->
                        batch.candidates.filter { it.text !in tried }.forEach { report.remoteCandidates += it.kind }
                        offerCandidates(batch.candidates, ipv6)
                        complete = batch.complete
                    }
                    nextPoll = now + CANDIDATES_EVERY_MS
                }
                next(now + CANDIDATES_EVERY_MS)
            }
            report.path = transport.selectedPath()?.let { (ours, theirs) -> "${ours.kind} → ${theirs.kind}" }
            log.line("connected: ${report.path ?: "path unknown"}")
        }

        private fun offerCandidates(remote: List<XboxCandidate>, ipv6: Boolean) {
            remote.forEach { tried += it.text }
            for (candidate in XboxCandidates.expand(remote, ipv6)) {
                if (!tried.add("${candidate.address} ${candidate.port}")) continue
                val taken = transport.addCandidate(candidate)
                if (taken) report.triedCandidates += candidate.kind
                log.line("candidate: ${candidate.kind}${if (taken) "" else ", not accepted"}")
            }
        }

        private fun count() {
            val until = clock.now() + COUNT_SECONDS * 1000L + COUNT_GRACE_MS
            while (report.seconds.size < COUNT_SECONDS && clock.now() < until) {
                next(until)
                (channels.endReason ?: session.ended)?.let { reason ->
                    report.endReason = reason
                    throw XboxException(XboxFailure.ENDED_BY_SERVICE, "stream", code = reason)
                }
            }
            report.channelsReady = channels.ready
        }

        /** Handles the next event, waiting for it at most until [until] and never longer than half a second, so that limits are checked. */
        private fun next(until: Long) {
            when (val event = clock.take(inbox, (until - clock.now()).coerceIn(1, 500)) ?: return) {
                is XboxEvent.Link -> link(event.link)
                is XboxEvent.LocalCandidate -> { log.hide(event.candidate.address); local += event.candidate }
                XboxEvent.LocalCandidatesComplete -> localComplete = true
                is XboxEvent.ChannelOpen -> { log.line("channel open: ${event.label}"); channels.opened(event.label) }
                is XboxEvent.ChannelText -> channels.received(event.label, event.text)
                is XboxEvent.Second -> second(event.second)
            }
            report.channelsReady = channels.ready
        }

        private fun link(link: XboxLink) {
            log.line("connection: $link")
            if (report.links.lastOrNull() != link) report.links += link
            when (link) {
                XboxLink.PATH_FOUND -> if (pathFoundAt == null) pathFoundAt = clock.now()
                XboxLink.FAILED -> throw XboxException(when {
                    XboxLink.SECURED in report.links -> XboxFailure.CONNECTION_LOST
                    pathFoundAt != null -> XboxFailure.NOT_SECURED
                    else -> XboxFailure.NO_PATH
                }, "connection")
                XboxLink.DISCONNECTED, XboxLink.CLOSED -> throw XboxException(XboxFailure.CONNECTION_LOST, "connection")
                else -> {}
            }
        }

        private fun second(second: XboxSecond) {
            report.seconds += second
            if (second.keyframeRequestsTotal > keyframeRequests) channels.requestKeyframe()
            keyframeRequests = second.keyframeRequestsTotal
            if (second.number == 1 || second.number % 10 == 0) {
                log.line("second ${second.number}: ${second.picture ?: "no picture yet"}, ${second.frames} pictures, " +
                    "${XboxReport.rounded(second.megabits)} Mbit, ${second.packetsLost} lost")
            }
            progress.second(second)
        }
    }

    companion object {
        const val COUNT_SECONDS = 60
        const val COUNT_GRACE_MS = 10_000L
        const val GATHER_LIMIT_MS = 2_000L
        const val CANDIDATES_EVERY_MS = 500L
        const val PATH_LIMIT_MS = 30_000L
        const val SECURE_LIMIT_MS = 12_000L
    }
}
