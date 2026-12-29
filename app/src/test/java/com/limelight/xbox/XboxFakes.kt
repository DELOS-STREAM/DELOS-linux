package com.limelight.xbox

import com.limelight.online.HttpsAnswer
import java.io.IOException
import java.util.PriorityQueue
import java.util.concurrent.BlockingQueue

/** Time that passes only when the code waits; what is planned [at] a time runs when it comes. */
internal class FakeClock : XboxClock {
    private class Plan(val time: Long, val order: Int, val action: () -> Unit)
    private var time = 1_000_000L
    private var order = 0
    private val plans = PriorityQueue<Plan>(compareBy<Plan>({ it.time }, { it.order }))
    val sleeps = ArrayList<Long>()

    override fun now() = time

    fun after(ms: Long, action: () -> Unit) { plans += Plan(time + ms, order++, action) }

    override fun later(ms: Long, action: () -> Unit): AutoCloseable {
        var open = true
        after(ms) { if (open) action() }
        return AutoCloseable { open = false }
    }

    private fun step(until: Long): Boolean {
        val next = plans.peek()?.takeIf { it.time <= until } ?: return false
        plans.poll()
        time = maxOf(time, next.time)
        next.action()
        return true
    }

    override fun sleep(ms: Long) {
        sleeps += ms
        val until = time + ms
        while (step(until)) { /* everything due by then */ }
        time = until
    }

    override fun <T : Any> take(queue: BlockingQueue<T>, ms: Long): T? {
        val until = time + ms
        while (true) {
            queue.poll()?.let { return it }
            if (!step(until)) { time = until; return null }
        }
    }

    override fun every(ms: Long, action: () -> Unit): AutoCloseable {
        var open = true
        fun plan() { after(ms) { if (open) { action(); plan() } } }
        plan()
        return AutoCloseable { open = false }
    }
}

internal class FakeStore(override var refreshToken: String? = null, override var pendingSession: String? = null) : XboxStore {
    override var account: String? = null
    override var server: String? = null
    override val installId = "0f0e0d0c-0b0a-4908-8706-050403020100"
}

/** Values that must never reach a log: each stands for one kind of secret. */
internal object Secrets {
    const val DEVICE_CODE = "DEVICE-CODE-SECRET"
    const val USER_CODE = "ABCD-1234"
    const val ACCESS = "access-token-secret"
    const val REFRESH = "refresh-token-secret"
    const val REFRESH_2 = "refresh-token-second"
    const val USER_TOKEN = "user-token-secret"
    const val XSTS = "xsts-token-secret"
    const val HASH = "7766554433"
    const val GAMERTAG = "GamerTagOfOwner"
    const val REAL_NAME = "Quiet Owner"
    const val USER_ID = "2533274800000001"
    const val GS_TOKEN = "gs-token-secret"
    const val TRANSFER = "transfer-token-secret"
    const val CONSOLE_ID = "F4001122334455AA"
    const val CONSOLE_NAME = "Living room box"
    const val SESSION = "11112222-3333-4444-5555-666677778888"
    const val TITLE = "SECRETGAME"
    const val PRODUCT = "9PRODUCTID42"
    const val GAME = "Name of a game"
    const val OUR_UFRAG = "ourUfrag"
    const val OUR_PASSWORD = "ourPasswordOfTheConnection"
    const val OUR_ADDRESS = "192.168.7.21"
    const val ITS_UFRAG = "itsUfrag"
    const val ITS_PASSWORD = "itsPasswordOfTheConnection"
    const val FINGERPRINT = "AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99"
    const val ITS_TEREDO = "2001:0:4136:e378:8000:63bf:3fff:fdd2"
    const val ITS_ADDRESS = "192.0.2.45"
    const val PICTURE = "http://images-eds.xboxlive.com/image?url=pictureOfTheOwner..&format=png&w=64&h=64"

    val all = listOf(REAL_NAME, DEVICE_CODE, USER_CODE, "ABCD1234", ACCESS, REFRESH, REFRESH_2, USER_TOKEN, XSTS, HASH, GAMERTAG, USER_ID, GS_TOKEN, TRANSFER, TITLE, PRODUCT, GAME,
        CONSOLE_ID, CONSOLE_NAME, SESSION, OUR_UFRAG, OUR_PASSWORD, OUR_ADDRESS, ITS_UFRAG, ITS_PASSWORD, FINGERPRINT, ITS_TEREDO, ITS_ADDRESS, "pictureOfTheOwner")
}

/**
 * The whole service, scripted: sign-in, token chain, one console and one session. [states] are answered in order, the last one again and
 * again; [override] replaces the answer of a step (by its name in the log), or throws for "no network".
 */
internal class FakeService(private val clock: FakeClock) : XboxHttp {
    val requests = ArrayList<XboxRequest>()
    val states = ArrayDeque(listOf(state("Provisioning"), state("ReadyToConnect"), state("Provisioned")))
    var power = "On"
    var override: (XboxRequest, Int) -> HttpsAnswer? = { _, _ -> null }

    fun steps() = requests.map { "${it.method} ${it.step}" }
    fun count(step: String) = requests.count { it.step == step }

    override fun send(request: XboxRequest): HttpsAnswer {
        val before = count(request.step)
        requests += request
        return override(request, before) ?: usual(request, before)
    }

    private fun usual(r: XboxRequest, before: Int): HttpsAnswer = when (r.step) {
        "sign-in code" -> ok(json("device_code" to Secrets.DEVICE_CODE, "user_code" to Secrets.USER_CODE, "verification_uri" to "https://microsoft.example/link",
            "expires_in" to 900, "interval" to 5))
        "sign-in" -> if (before == 0) error(400, "authorization_pending") else tokens(Secrets.REFRESH)
        "token renewal" -> tokens(Secrets.REFRESH_2)
        "user token" -> ok(live(Secrets.USER_TOKEN))
        "streaming token", "web token", "store token" -> ok(live(Secrets.XSTS))
        "streaming login", "cloud login", "free cloud login" -> ok(json("gsToken" to Secrets.GS_TOKEN + r.url.substringAfter("//").substringBefore('.').removePrefix("xhome"), "market" to "CZ", "durationInSeconds" to 14_400, "offeringSettings" to json("regions" to listOf(
            json("name" to "Second", "baseUri" to "https://second.xboxlive.com", "isDefault" to false),
            json("name" to "First", "baseUri" to "https://first.xboxlive.com/", "isDefault" to true, "networkTestHostname" to "first.test.example")))))
        "transfer token" -> ok(json("access_token" to Secrets.TRANSFER, "expires_in" to 300))
        "profile" -> profile()
        "profile name" -> ownName(null)
        "console list" -> ok(json("results" to listOf(json("serverId" to Secrets.CONSOLE_ID, "deviceName" to Secrets.CONSOLE_NAME,
            "consoleType" to "XboxSeriesX", "powerState" to power, "wirelessWarning" to true))))
        "device list" -> ok(json("result" to emptyList<String>()))
        "session start" -> HttpsAnswer(202, json("sessionId" to Secrets.SESSION, "sessionPath" to "v5/sessions/${if ("/cloud/" in r.url) "cloud" else "home"}/${Secrets.SESSION}", "state" to "Provisioning").toString())
        "session state" -> if (states.size > 1) states.removeFirst() else states.first()
        "session connect", "candidates" -> if (r.method == "POST") HttpsAnswer(202, "") else if (before < 2) HttpsAnswer(204, "") else ok(json("exchangeResponse" to
            json("list" to listOf(
                json("candidate" to "a=candidate:1 1 UDP 100 ${Secrets.ITS_TEREDO} 9002 typ host", "sdpMid" to "0", "sdpMLineIndex" to "0"),
                json("candidate" to "a=candidate:2 1 TCP 90 ${Secrets.ITS_ADDRESS} 9 typ host tcptype active", "sdpMid" to "0", "sdpMLineIndex" to 0),
                json("candidate" to "a=end-of-candidates", "sdpMid" to "0", "sdpMLineIndex" to 0))).get("list").toString()))
        "offer" -> HttpsAnswer(202, "")
        "answer" -> if (before == 0) HttpsAnswer(204, "") else ok(json("exchangeResponse" to json("sdp" to answerSdp(), "sdpType" to "answer",
            "control" to 3, "input" to 8, "message" to 1, "chat" to 1).toString()))
        "active sessions" -> ok(json("totalItems" to 0, "results" to emptyList<String>()))
        "waiting time" -> ok(json("estimatedTotalWaitTimeInSeconds" to 400, "estimatedAllocationTimeInSeconds" to 300, "titleId" to Secrets.TITLE))
        "session configuration" -> HttpsAnswer(404, "")
        "keepalive" -> ok(json("reason" to "None"))
        "session end" -> HttpsAnswer(202, "")
        else -> throw IOException("no such step in the fake: ${r.step} at ${clock.now()}")
    }

    companion object {
        fun ok(o: com.google.gson.JsonObject) = HttpsAnswer(200, o.toString())
        fun error(status: Int, code: String) = HttpsAnswer(status, json("error" to code, "error_description" to "for ${Secrets.GAMERTAG}").toString())
        /** The answer to the player's own name for himself. */
        fun ownName(name: String?) = ok(json("profileUsers" to listOf(json("id" to Secrets.USER_ID, "hostId" to Secrets.USER_ID, "settings" to listOfNotNull(name?.let { json("id" to "RealName", "value" to it) })))))
        /** A profile as the service answers it; [picture]: the address of the player's picture. */
        fun profile(picture: String = Secrets.PICTURE, score: String = "48250", name: String? = Secrets.REAL_NAME) = ok(json("profileUsers" to listOf(json("id" to Secrets.USER_ID, "hostId" to Secrets.USER_ID,
            "settings" to listOf(json("id" to "GameDisplayPicRaw", "value" to picture), json("id" to "Gamerscore", "value" to score), json("id" to "Gamertag", "value" to Secrets.GAMERTAG)) + listOfNotNull(name?.let { json("id" to "GameDisplayName", "value" to it) }),
            "isSponsoredUser" to false))))
        fun state(name: String, code: String? = null, message: String? = null) = ok(json("state" to name).apply {
            add("errorDetails", com.google.gson.JsonObject().apply { addProperty("code", code); addProperty("message", message) })
        })
        fun tokens(refresh: String) = ok(json("access_token" to Secrets.ACCESS, "refresh_token" to refresh, "expires_in" to 3600))
        private fun live(token: String) = json("Token" to token, "NotAfter" to "2027-01-01T00:00:00Z", "DisplayClaims" to json("xui" to listOf(
            json("uhs" to Secrets.HASH, "gtg" to Secrets.GAMERTAG, "xid" to Secrets.USER_ID))))

        /** An answer as a peer gives it: transport credentials, one H.264 format with retransmission, Opus without an SSRC, data channels. */
        fun answerSdp(role: String = "passive", video: String = "m=video 9 UDP/TLS/RTP/SAVPF 127 125") = listOf(
            "v=0", "o=- 4611731400430051336 2 IN IP4 127.0.0.1", "s=-", "t=0 0", "a=group:BUNDLE 0 1 2",
            "m=audio 9 UDP/TLS/RTP/SAVPF 111", "c=IN IP4 ${Secrets.ITS_ADDRESS}", "a=ice-ufrag:${Secrets.ITS_UFRAG}", "a=ice-pwd:${Secrets.ITS_PASSWORD}",
            "a=fingerprint:sha-256 ${Secrets.FINGERPRINT}", "a=setup:$role", "a=mid:0", "a=sendonly", "a=rtcp-mux", "a=rtpmap:111 opus/48000/2",
            video, "c=IN IP4 0.0.0.0", "a=setup:$role", "a=mid:1", "a=sendonly", "a=rtcp-mux", "a=rtpmap:127 H264/90000", "a=fmtp:127 packetization-mode=1;profile-level-id=4d001f",
            "a=rtpmap:125 rtx/90000", "a=fmtp:125 apt=127", "a=ssrc:42 cname:${Secrets.GAMERTAG}",
            "m=application 9 UDP/DTLS/SCTP webrtc-datachannel", "c=IN IP4 0.0.0.0", "a=setup:$role", "a=mid:2", "a=sctp-port:5000",
        ).joinToString("\r\n", postfix = "\r\n")
    }
}

/** A transport that connects when the first candidate comes and then reports [secondsToSend] seconds of video. */
internal class FakeTransport(private val clock: FakeClock, val request: XboxTransportRequest, val media: XboxMedia?, private val events: (XboxEvent) -> Unit) : XboxTransport {
    val texts = ArrayList<Pair<String, String>>()
    /** What was asked of the input, in order with [texts]: "start", "+0", "-0". */
    val input = ArrayList<String>()
    val pads = ArrayList<Pair<Int, XboxPad>>()
    /** How many of [texts] had been sent when the input started. */
    var textsBeforeInput = -1
    val candidates = ArrayList<XboxCandidate>()
    var secondsToSend = 180
    /** The seconds in which nothing comes. */
    var silent = IntRange.EMPTY
    /** The lines of the picture in second n. */
    var lines: (Int) -> Int = { 1080 }
    var closed = false
    var onCandidate: (FakeTransport) -> Unit = { it.connect() }

    override fun offer(): String {
        events(XboxEvent.LocalCandidate(XboxCandidate("candidate:1 1 UDP 2122317823 ${Secrets.OUR_ADDRESS} 50000 typ host")))
        clock.after(50) { events(XboxEvent.LocalCandidatesComplete) }
        return "v=0\r\no=rtc 987654321 0 IN IP4 127.0.0.1\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=ice-ufrag:${Secrets.OUR_UFRAG}\r\n" +
            "a=ice-pwd:${Secrets.OUR_PASSWORD}\r\na=fingerprint:sha-256 ${Secrets.FINGERPRINT}\r\n"
    }

    fun link(link: XboxLink) = events(XboxEvent.Link(link))

    fun connect() {
        link(XboxLink.CHECKING)
        clock.after(100) { link(XboxLink.PATH_FOUND) }
        clock.after(200) { link(XboxLink.SECURED) }
        clock.after(250) { link(XboxLink.CONNECTED); listOf("input", "message", "control", "chat").forEach { events(XboxEvent.ChannelOpen(it)) } }
        for (n in 1..secondsToSend) clock.after(200 + n * 1000L) { events(XboxEvent.Second(second(if (n in silent) silent.first - 1 else n).copy(picture = XboxPicture(lines(n) * 16 / 9, lines(n))))) }
    }

    fun rumble(rumble: XboxRumble) = events(XboxEvent.Rumble(rumble))

    fun revive() = events(XboxEvent.InputRevived)

    fun receive(text: String) = events(XboxEvent.ChannelText("message", text))

    override fun setAnswer(sdp: String) = true

    /** The microphone: the answer and the source it was started with, and how many samples each packet was said to have. */
    var microphone: Pair<String, Int>? = null
    val voice = ArrayList<Int>()
    override fun startMicrophone(answer: String, ssrc: Int): Boolean { microphone = answer to ssrc; return true }
    override fun microphone(packet: ByteArray, samples: Int) { voice += samples }

    override fun addCandidate(candidate: XboxCandidate): Boolean {
        candidates += candidate
        if (candidates.size == 1) onCandidate(this)
        return true
    }

    override fun selectedPath() = XboxCandidate("candidate:1 1 UDP 1 ${Secrets.OUR_ADDRESS} 50000 typ host") to
        XboxCandidate("candidate:2 1 UDP 1 ${Secrets.ITS_ADDRESS} 40000 typ host")

    /** Whether the handshake is answered. */
    var acknowledges = true
    /** So many sends of the authorization fail. */
    var refusals = 0
    override fun sendText(label: String, text: String): Boolean {
        if ("authorizationRequest" in text && refusals-- > 0) return false
        texts += label to text
        if (acknowledges && "\"Handshake\"" in text) clock.after(10) { receive(json("type" to "HandshakeAck", "id" to "x").toString()) }
        return true
    }

    override fun startInput(): Boolean { input += "start"; textsBeforeInput = texts.size; return true }

    override fun setController(index: Int, present: Boolean) { input += (if (present) "+" else "-") + index }

    override fun controller(index: Int, pad: XboxPad) { pads += index to pad }

    val decodeTimes = ArrayList<Int>()
    var awake = 0
    override fun decodeTime(ms: Int) { decodeTimes += ms }
    override fun keepAwake() { awake++ }

    /** The thread that brings the pictures, when it is not the clock's. */
    var pictures: Thread? = null
    override fun close() { pictures?.join(); closed = true }

    companion object {
        /** Second [n] of a steady 1080p stream: 60 pictures and 2,500,000 bytes. */
        fun second(n: Int) = XboxSecond.of(longArrayOf(n.toLong(), 1000, 60, 2_500_000, 0, 50, n * 50L, 0, 1, 0, n * 2000L, n * 2_500_000L, n * 60L, 0, 0, 0, 1,
            1920, 1080, 1920, 1080, 77, 42, 0,
            1, n * 3L, n * 4L, 0, 0, n.toLong(), 0, 5, 20_000_000, 0, n * 60L, 1, n / 20L, 0, 2, 3, 17, 0, 0, 0))
    }
}
