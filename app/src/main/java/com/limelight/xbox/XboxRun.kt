package com.limelight.xbox

import com.limelight.ps.PsPrefs
import com.limelight.shell.platform.SharedPreferences
import java.util.concurrent.LinkedBlockingQueue

/** What one stream asks the console and the transport for. */
internal data class XboxStreamSettings(
    val identity: XboxIdentity = XboxIdentity.WINDOWS,
    val offer: XboxOfferProfile = XboxOfferProfile.BROWSER,
    /** The bitrate asked for with every report, and the most an [automaticBitrate] goes up to. */
    val bitsPerSecond: Int = identity.bitsPerSecond,
    val automaticBitrate: Boolean = false,
    /** An automatic bitrate gives way only to loss that no repeated packet repaired. */
    val visibleLossOnly: Boolean = true,
    /** Ask for a keyframe as soon as a packet is missing, not only when it does not come in time. */
    val keyframeAtGap: Boolean = false,
    /** Whole pictures that may wait for the decoder before they are dropped. */
    val videoQueue: Int = 2,
    /** The picture asked for; null: whatever the console sends by itself. */
    val picture: XboxWantedPicture? = null,
    /** How long to stream; null: until the player leaves. */
    val seconds: Int? = null,
    /** Whether the console is told of a controller. */
    val withInput: Boolean = true,
) {
    companion object {
        /** What the settings file [prefs] asks for on a network that is [metered] or not; [size] and [framesPerSecond] may be lower than the player's. */
        fun of(prefs: SharedPreferences, metered: Boolean, size: String = XboxPrefs.size(prefs),
               framesPerSecond: Int = prefs.getString(XboxPrefs.FPS, null)?.toIntOrNull() ?: 60): XboxStreamSettings {
            val auto = PsPrefs.autoBitrate(prefs, metered)
            val chosen = if (auto) XboxPrefs.autoCeilingKbps(size)
                else prefs.getInt(XboxPrefs.BITRATE, 0).coerceIn(XboxPrefs.MIN_BITRATE_KBPS, XboxPrefs.MAX_BITRATE_KBPS)
            return XboxStreamSettings(
                bitsPerSecond = PsPrefs.sessionBitrateKbps(chosen, metered, PsPrefs.meteredBitrateKbps(prefs)) * 1000, automaticBitrate = auto,
                visibleLossOnly = prefs.getBoolean(PsPrefs.VISIBLE_LOSS, true), keyframeAtGap = prefs.getBoolean(PsPrefs.KEYFRAME_ON_LOSS, false),
                videoQueue = PsPrefs.videoQueue(prefs), picture = XboxWantedPicture.of(size, framesPerSecond),
            )
        }
    }
}

/** A size and rate asked of the console (8.1, 8.2). */
internal data class XboxWantedPicture(val width: Int, val height: Int, val framesPerSecond: Int, val alias: String) {
    companion object {
        /** Null when nothing differs from what the console sends unasked. */
        fun of(size: String, framesPerSecond: Int): XboxWantedPicture? {
            if (size == XboxPrefs.AUTO && framesPerSecond >= 60) return null
            // Without a wish for the size, only the rate is limited
            val lines = size.toIntOrNull() ?: XboxPrefs.AUTO_LINES
            return XboxWantedPicture(lines * 16 / 9, lines, framesPerSecond, XboxQuality.tier(size))
        }
    }
}

/**
 * One connected stream of a started [session]: the offer and the answer, the way to the console, the channels, and then the events until
 * the end. [run] blocks and belongs to one thread; an interrupt of it stops the stream. [controllers] and [controller] come from any thread.
 */
internal class XboxRun(
    private val session: XboxSession, private val settings: XboxStreamSettings, private val transports: XboxTransportFactory, private val media: XboxMedia?,
    private val store: XboxStore, private val clock: XboxClock, private val log: XboxLog, private val uuid: () -> String,
    private val report: XboxReport, private val listener: Listener,
) {
    /** What the stream tells, on the thread of [run]. */
    interface Listener {
        fun stage(stage: XboxStage)
        fun second(second: XboxSecond)
        fun rumble(rumble: XboxRumble) {}
        /** The service will end the stream soon because nobody plays. */
        fun idle() {}
    }

    // Without a bound, and never put(): that throws in a thread that was interrupted
    private val inbox = LinkedBlockingQueue<XboxEvent>()
    private val local = ArrayList<XboxCandidate>()
    private var localComplete = false
    private val tried = HashSet<String>()
    private var pathFoundAt: Long? = null
    private var keyframeRequests = 0
    private lateinit var channels: XboxChannels
    private val quality = XboxQualityWatch(settings.picture, log)

    // Guarded by [pads]: the newest state of every controller, for one the transport does not know yet
    private val pads = arrayOfNulls<XboxPad>(XboxChannels.MAX_CONTROLLERS)
    private var transport: XboxTransport? = null

    /** What the first offer and answer agreed on; the second offer, with the microphone, repeats it. */
    @Volatile private var agreed: Agreed? = null
    private class Agreed(val peer: XboxLocalPeer, val sdp: String, val answer: XboxDescription)

    fun run() {
        listener.stage(XboxStage.NEGOTIATING)
        val request = XboxTransportRequest(XboxOffer.audioSection(), XboxOffer.videoSection(settings.offer, settings.bitsPerSecond), settings)
        val opened = transports.open(request, media) { inbox.offer(it) } ?: throw XboxException(XboxFailure.TRANSPORT, "transport")
        opened.use {
            channels = XboxChannels(it, store.installId, uuid, log, settings.picture, session.cloud)
            if (settings.withInput) channels.controller(0, true)
            synchronized(pads) {
                transport = it
                pads[0]?.let { pad -> it.controller(0, pad) }
            }
            try {
                negotiate(it)
                listener.stage(XboxStage.CONNECTING)
                connect(it)
                listener.stage(XboxStage.STREAMING)
                stream()
            } finally {
                synchronized(pads) { transport = null }
            }
        }
    }

    /** The controllers that are there now, one bit each. The first one always is: the screen and the device's own controls play as it. */
    fun controllers(mask: Int) { if (settings.withInput) inbox.offer(XboxEvent.Controllers(mask or 1)) }

    fun controller(index: Int, pad: XboxPad) {
        if (index !in pads.indices || !settings.withInput) return
        synchronized(pads) {
            pads[index] = pad
            transport?.controller(index, pad)
        }
    }

    /** Asks the running stream for another picture (this device's decoder refused the one that came). */
    fun ask(picture: XboxWantedPicture) { inbox.offer(XboxEvent.Wanted(picture)) }

    fun keepAwake() = synchronized(pads) { transport }?.keepAwake()
    fun decodeTime(ms: Int) = synchronized(pads) { transport }?.decodeTime(ms)

    private fun negotiate(transport: XboxTransport) {
        val own = transport.offer()?.let(XboxDescription::read) ?: throw XboxException(XboxFailure.TRANSPORT, "offer")
        val peer = XboxLocalPeer(own.usernameFragment ?: throw XboxException(XboxFailure.TRANSPORT, "offer"), own.password.orEmpty(),
            own.fingerprint.orEmpty().substringAfter(' '), own.sessionId ?: "1")
        log.hide(peer.usernameFragment, peer.password, peer.fingerprint, peer.sessionId)
        val offer = XboxOffer.build(settings.offer, settings.bitsPerSecond, peer)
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
        agreed = Agreed(peer, sdp, answer)

        val until = clock.now() + GATHER_LIMIT_MS
        while (!localComplete && clock.now() < until) next(until)
        report.localCandidates = local.map { it.kind }
        session.sendCandidates(local, peer.usernameFragment)
    }

    /**
     * Offers the microphone to the running session as [ssrc] (11) and waits for the answer, on the caller's thread: null when [microphone] may send, else why
     * not. The transport hears of it only once the answer took it, so that a refusal leaves the stream as it was.
     */
    fun offerMicrophone(ssrc: Int): String? {
        val agreed = agreed ?: return "not_connected"
        val offer = XboxOffer.build(settings.offer, settings.bitsPerSecond, agreed.peer, ssrc)
        log.line("microphone offer: ${XboxDescription.read(offer).media.first().summary()}")
        val sdp = session.exchangeMicrophone(offer, agreed.sdp).text("sdp")!!
        val answer = XboxDescription.read(sdp)
        log.hide(answer.usernameFragment, answer.password, answer.fingerprint?.substringAfter(' '), answer.sessionId)
        answer.media.forEach { log.line("microphone answer: ${it.summary()}") }
        return answer.microphoneProblem(agreed.answer)
            ?: "not_accepted_by_transport".takeUnless { synchronized(pads) { transport }?.startMicrophone(sdp, ssrc) == true }
    }

    fun microphone(packet: ByteArray, samples: Int) { synchronized(pads) { transport }?.microphone(packet, samples) }

    private fun connect(transport: XboxTransport) {
        val ipv6 = local.any { XboxAddress.routedIpv6(it.address) }
        val configuration = session.configuration()
        // The console's or the cloud server's own addresses; a device without IPv6 may get no other that it can reach
        configuration?.child("serverDetails")?.let { offerCandidates(transport, XboxCandidates.fromConfiguration(it), ipv6) }
        val startedAt = clock.now()
        var nextPoll = startedAt
        var complete = false
        val seen = HashSet<String>()
        while (XboxLink.SECURED !in report.links) {
            val now = clock.now()
            pathFoundAt.let { found ->
                if (found != null && now - found >= SECURE_LIMIT_MS) throw XboxException(XboxFailure.NOT_SECURED, "secured connection")
                if (found == null && now - startedAt >= PATH_LIMIT_MS) throw XboxException(XboxFailure.NO_PATH, "network path")
            }
            if (!complete && now >= nextPoll) {
                session.candidates()?.let { batch ->
                    batch.candidates.filter { it.text !in tried && seen.add(it.text) }.forEach { report.remoteCandidates += if (it.placeholder) "${it.kind} (placeholder)" else it.kind }
                    // All are tried at once, a placeholder too: the checks find the one that answers. A real one may still follow a placeholder
                    offerCandidates(transport, batch.candidates, ipv6)
                    complete = batch.complete && (batch.candidates.any { !it.placeholder } || now - startedAt >= PLACEHOLDER_LIMIT_MS)
                }
                nextPoll = now + CANDIDATES_EVERY_MS
            }
            next(now + CANDIDATES_EVERY_MS)
        }
        val path = transport.selectedPath()
        report.path = path?.let { (ours, theirs) -> "${ours.kind} → ${theirs.kind}" }
        log.line("connected: ${report.path ?: "path unknown"}${path?.let { (_, theirs) -> ", port ${theirs.port}" }.orEmpty()}")
    }

    private fun offerCandidates(transport: XboxTransport, remote: List<XboxCandidate>, ipv6: Boolean) {
        remote.forEach { tried += it.text }
        for (candidate in XboxCandidates.expand(remote, ipv6)) {
            if (!tried.add("${candidate.address} ${candidate.port}")) continue
            val taken = transport.addCandidate(candidate)
            if (taken) report.triedCandidates += candidate.kind
            log.line("candidate: ${candidate.kind}${if (taken) "" else ", not accepted"}")
        }
    }

    private fun stream() {
        val until = settings.seconds?.let { clock.now() + it * 1000L + COUNT_GRACE_MS } ?: Long.MAX_VALUE
        val from = clock.now()
        var heard = from
        var packets = 0L
        while (report.counted < (settings.seconds ?: Int.MAX_VALUE) && clock.now() < until) {
            next(until)
            (channels.endReason ?: session.ended)?.let { reason ->
                report.endReason = reason
                throw XboxException(XboxFailure.ENDED_BY_SERVICE, "stream", code = reason)
            }
            val now = report.last?.let { it.packetsTotal + it.audioPacketsTotal } ?: 0
            if (now != packets) { packets = now; heard = clock.now() }
            // A connection the transport still holds for alive although nothing comes over it
            if (settings.seconds == null && clock.now() - heard >= SILENCE_LIMIT_MS) throw XboxException(XboxFailure.CONNECTION_LOST, "stream", code = "silence")
            // Picture and sound, but nothing the player presses gets there
            if (settings.seconds == null && !channels.ready && clock.now() - from >= CHANNELS_LIMIT_MS) throw XboxException(XboxFailure.CONNECTION_LOST, "channels", code = "not_ready")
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
            is XboxEvent.ChannelText -> if (channels.received(event.label, event.text)) listener.idle()
            is XboxEvent.Second -> second(event.second)
            is XboxEvent.Rumble -> rumble(event.rumble)
            XboxEvent.InputRevived -> {
                channels.inputRevived()
                // The console starts over with the controllers, so nothing would end what they rumble
                for (pad in 0 until XboxChannels.MAX_CONTROLLERS) listener.rumble(XboxRumble(pad, 0, 0, 0, 0, 0, 0, 0))
            }
            is XboxEvent.Controllers -> controllersNow(event.mask)
            is XboxEvent.Wanted -> {
                channels.want(event.picture)
                quality.ask(event.picture)
                report.asked += event.picture
            }
        }
        report.channelsReady = channels.ready
    }

    private fun controllersNow(mask: Int) {
        for (index in pads.indices) channels.controller(index, mask shr index and 1 == 1)
        // A state that came before its controller was known
        synchronized(pads) { pads.forEachIndexed { index, pad -> if (pad != null && mask shr index and 1 == 1) transport?.controller(index, pad) } }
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

    private fun rumble(rumble: XboxRumble) {
        if (report.firstRumble == null) {
            report.firstRumble = rumble
            log.line("first rumble: $rumble")
        }
        listener.rumble(rumble)
    }

    private fun second(second: XboxSecond) {
        report.add(second)
        channels.again()
        if (channels.ready) quality.second(second.picture)?.let {
            channels.askTier(it.alias)
            report.asked += it
        }
        if (second.keyframeRequestsTotal > keyframeRequests) channels.requestKeyframe()
        keyframeRequests = second.keyframeRequestsTotal
        if (second.number == 1 || second.number % 10 == 0) {
            log.line("second ${second.number}: ${second.picture ?: "no picture yet"}, ${second.frames} pictures, " +
                "${XboxReport.rounded(second.megabits)} of ${XboxReport.rounded(second.bitsAsked / 1e6)} Mbit, ${second.packetsLost} lost, ${second.packetsLostTotal} since the start, ${second.nacksTotal} asked again, ${second.packetsLateTotal} came too late, ${second.packetsTwiceTotal} twice, " +
                "${second.packetsRecoveredTotal} repaired, ${second.packetsSlowTotal} of them late, ${second.waitsTotal} waits for a keyframe, rtt ${if (second.rttMs < 0) "unknown" else "${second.rttMs} ms by ${second.rttSource}"}, " +
                "input ${second.input.reports} + ${second.input.heartbeats} + ${second.input.times}")
        }
        listener.second(second)
    }

    companion object {
        const val COUNT_GRACE_MS = 10_000L
        const val GATHER_LIMIT_MS = 2_000L
        const val CANDIDATES_EVERY_MS = 500L
        /** How long the cloud is asked for more while it sent nothing but a placeholder (5.4). */
        const val PLACEHOLDER_LIMIT_MS = 15_000L
        const val PATH_LIMIT_MS = 30_000L
        const val SECURE_LIMIT_MS = 12_000L
        /** Longer than the outages of a poor Wi-Fi that the stream survives (3.5 s was seen). */
        const val SILENCE_LIMIT_MS = 15_000L
        /** For the start order of the channels; it takes less than a second. */
        const val CHANNELS_LIMIT_MS = 20_000L
    }
}
