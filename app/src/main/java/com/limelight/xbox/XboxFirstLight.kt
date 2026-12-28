package com.limelight.xbox

import java.util.Locale

/** What the run does now, in one short sentence. */
internal enum class XboxStage(val sentence: String) {
    STARTING("Asking the console to start."),
    NEGOTIATING("Agreeing on the video with the console."),
    CONNECTING("Looking for the way to the console."),
    STREAMING("Connected. Counting the video."),
    ENDING("Ending the session."),
}

/** One variant of the run; [label] is its button, [seconds] its length. Only one [withInput] tells the console of a controller. */
internal enum class XboxTest(val label: String, val identity: XboxIdentity, val offer: XboxOfferProfile, val seconds: Int = 60, val withInput: Boolean = false) {
    WITH_INPUT("Test with controller, 3 minutes (start here)", XboxIdentity.WINDOWS, XboxOfferProfile.BROWSER, seconds = 180, withInput = true),
    STANDARD("Test 1", XboxIdentity.WINDOWS, XboxOfferProfile.BROWSER),
    SIZED_OFFER("Test 2", XboxIdentity.WINDOWS, XboxOfferProfile.SIZED),
    ANDROID_IDENTITY("Test 3", XboxIdentity.ANDROID, XboxOfferProfile.BROWSER);

    val settings: XboxStreamSettings get() = XboxQuality.tried(XboxStreamSettings(identity, offer, seconds = seconds, withInput = withInput))
}

/** Everything a stream found out, under its [name]. Holds nothing secret, so all of it may be shown and logged ([lines]). */
internal class XboxReport(val name: String, val settings: XboxStreamSettings) {
    var states: List<String> = emptyList()
    /** The cloud's region that played. */
    var region: XboxRegion? = null
    /** How long the service took until the session was ready, with the time in its queue. */
    var startMs: Long? = null
    var queueMs = 0L
    val links = ArrayList<XboxLink>()
    var answer: List<String> = emptyList()
    var channelVersions: String? = null
    var localCandidates: List<String> = emptyList()
    val remoteCandidates = ArrayList<String>()
    val triedCandidates = ArrayList<String>()
    var path: String? = null
    var channelsReady = false
    /** The newest seconds, at most [KEPT]. */
    val seconds = ArrayDeque<XboxSecond>()
    var counted = 0
        private set
    val last: XboxSecond? get() = seconds.lastOrNull()
    /** The pictures asked for, in their order; empty: whatever the console sends. */
    val asked = ArrayList<XboxWantedPicture>().apply { settings.picture?.let(::add) }
    private var milliseconds = 0L
    /** How many seconds had a rate of so many tenths of a Mbit. */
    private val rates = IntArray(1000)
    private var most = 0.0
    var endReason: String? = null
    var failure: XboxException? = null

    fun add(second: XboxSecond) {
        counted++
        milliseconds += second.durationMs
        most = maxOf(most, second.megabits)
        rates[(second.megabits * 10).toInt().coerceIn(rates.indices)]++
        if (seconds.size == KEPT) seconds.removeFirst()
        seconds += second
    }

    /** Changes of the controller's state that reached the run. */
    var controllerChanges = 0
    var firstRumble: XboxRumble? = null

    /** Whether the session lived longer than a client without input is allowed to (KickForNoClientConnection after 55 to 60 s). */
    val outlivedAMinute: Boolean get() = length() > MINUTE_LIMIT_MS

    /** Whether video came, and how well, in one sentence. */
    fun verdict(): String {
        failure?.let { return it.failure.sentence }
        val last = last
        return when {
            last == null || last.packetsTotal == 0L -> "The console connected, but no video came."
            last.framesTotal == 0L -> "Video packets came, but not one whole picture."
            else -> "It works: ${last.picture ?: "unknown size"}, ${rounded(framesPerSecond())} pictures and ${rounded(megabits())} Mbit per second."
        }
    }

    private fun length() = milliseconds.coerceAtLeast(1)
    fun framesPerSecond() = (last?.framesTotal ?: 0) * 1000.0 / length()
    fun megabits() = (last?.bytesTotal ?: 0) * 8 / 1000.0 / length()

    /** The rate that 95 of 100 seconds do not exceed, to a tenth of a Mbit: a single burst does not lift it. */
    fun mostlyUpTo(): Double {
        var left = (counted * 95 + 99) / 100
        return ((rates.indices.firstOrNull { left -= rates[it]; left <= 0 } ?: 0) + 1) / 10.0
    }

    fun lines(): List<String> = buildList {
        add(verdict())
        failure?.let { add("Failed step: ${it.step}, HTTP ${it.status ?: "none"}, code ${it.code ?: "none"} (${it.failure})") }
        add("Test: $name, identity ${settings.identity.os}, offer ${settings.offer.name}")
        add("Session: ${counted(states, " → ")}")
        region?.let { add("Region: ${XboxLog.code(it.name) ?: "?"}${if (it.default) ", the service's default" else ", chosen"}${XboxRegions.chosen?.takeIf { name -> name != it.name }?.let { ", because the chosen one refused" }.orEmpty()}") }
        startMs?.let { add("Start: ready after ${it / 1000} s, ${queueMs / 1000} s of it in the queue") }
        if (links.isNotEmpty()) add("Connection: ${links.joinToString(" → ")}")
        answer.forEach { add("Answer: $it") }
        channelVersions?.let { add("Channel versions: $it") }
        if (localCandidates.isNotEmpty()) add("Our addresses: ${counted(localCandidates, ", ")}")
        if (remoteCandidates.isNotEmpty()) add("The console's addresses: ${counted(remoteCandidates, ", ")}")
        if (triedCandidates.isNotEmpty()) add("Tried: ${counted(triedCandidates, ", ")}")
        path?.let { add("Path in use: $it") }
        if (XboxLink.SECURED in links) add("Data channels: ${if (channelsReady) "started" else "not started"}")
        endReason?.let { add(if (it == "KickForStopCommand") "Ended: the game was quit in XBOX's own menu" else "Ended by the service: $it") }
        val last = last ?: return@buildList
        add("Size: first ${last.firstPicture ?: "none"}, last ${last.picture ?: "none"}, ${last.pictureChanges} changes, H.264 profile ${last.profile} level ${last.level}")
        add("Pictures: ${last.framesTotal} whole, ${last.framesDamagedTotal} damaged, ${rounded(framesPerSecond())} per second over $counted s, ${last.keyframesTotal} keyframes")
        add("Quality: " + (asked.lastOrNull()?.let { XboxQuality.outcome(it, last.picture) } ?: "nothing asked for, ${last.picture ?: "no picture"} came") +
            (if (asked.size > 1) " (before that ${asked.dropLast(1).joinToString(", ") { it.alias }})" else "") +
            if (XboxQuality.trial != null) ", chosen on the test screen" else "")
        add("Mbit/s: ${rounded(megabits())} on average, ${rounded(most)} in the highest second, ${rounded(mostlyUpTo())} or less in 95 % of them, ${settings.bitsPerSecond / 1_000_000} asked for")
        add("Packets: ${last.packetsTotal} received, ${last.packetsLostTotal} lost, ${last.packetsRecoveredTotal} repaired, ${last.nacksTotal} asked again, ${last.packetsSlowTotal} of them late, ${last.packetsLateTotal} came too late, ${last.packetsTwiceTotal} twice, ${last.keyframeRequestsTotal} keyframe requests")
        val trips = seconds.map { it.rttMs }.filter { it >= 0 }
        if (trips.isNotEmpty()) add("Round trip: ${trips.min()} to ${trips.max()} ms, ${trips.average().toInt()} on average, by ${last.rttSource}")
        add("Sound packets: ${last.audioPacketsTotal}; unknown packets: ${last.unknownPacketsTotal}")
        val input = last.input
        add("Outlived 60 s: ${if (outlivedAMinute) "YES" else "NO"}, it ran ${length() / 1000} s${settings.seconds?.let { " of $it s" }.orEmpty()}")
        add("Input sent: ${input.metadata} client metadata, ${input.reports} changes, ${input.heartbeats} heartbeats; ${input.failures} failed, ${input.restarts} restarts")
        if (settings.withInput) add("Controller: $controllerChanges changes of your controller seen")
        add("Rumble received: ${input.rumbles}${firstRumble?.let { ", first $it" }.orEmpty()}")
        add("Per second (pictures/Mbit): " + seconds.joinToString(" ") { "${it.frames}/${rounded(it.megabits)}" })
    }

    companion object {
        /** The service ended sessions without input 58 s after the connection (first live test). */
        const val MINUTE_LIMIT_MS = 62_000L

        const val KEPT = 180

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
 * The first light on a console: starts a session, connects, counts the incoming video for the test's length and ends the session, whatever happens
 * on the way. Blocking; an interrupt of the thread stops it (the session is still ended).
 */
internal class XboxFirstLight(
    private val http: XboxHttp, private val tokens: XboxTokens, private val store: XboxStore, private val transports: XboxTransportFactory,
    private val clock: XboxClock, private val log: XboxLog, private val uuid: () -> String,
) {
    /** The newest state of the player's controller; from any thread. Runs without input ignore it. */
    fun controller(pad: XboxPad) {
        val (run, report) = running ?: return
        report.controllerChanges++
        run.controller(0, pad)
    }

    @Volatile private var running: Pair<XboxRun, XboxReport>? = null

    fun consoles(): List<XboxConsole> = XboxApi(http, tokens, XboxIdentity.WINDOWS, log).consoles()

    fun run(console: XboxConsole, test: XboxTest, locale: String, timezoneOffsetMinutes: Int, progress: XboxRun.Listener): XboxReport =
        run(console, test.name, test.settings, locale, timezoneOffsetMinutes, progress)

    fun run(console: XboxConsole, name: String, settings: XboxStreamSettings, locale: String, timezoneOffsetMinutes: Int, progress: XboxRun.Listener): XboxReport {
        val report = XboxReport(name, settings)
        log.line("run: test $name, identity ${settings.identity.os}, offer ${settings.offer.name}")
        val api = XboxApi(http, tokens, settings.identity, log)
        val session = XboxSession(api, tokens, store, clock, log)
        try {
            progress.stage(XboxStage.STARTING)
            // The region that knows the console is the one that starts it
            api.consoles()
            try {
                session.start(XboxTarget.console(console.id), locale, timezoneOffsetMinutes)
            } finally {
                report.states = session.states.toList()
            }
            val run = XboxRun(session, settings, transports, null, store, clock, log, uuid, report, progress)
            running = run to report
            run.run()
        } catch (e: XboxException) {
            report.failure = e
        } finally {
            running = null
            progress.stage(XboxStage.ENDING)
            session.close()
        }
        report.lines().forEach { log.line("result: $it") }
        return report
    }
}
