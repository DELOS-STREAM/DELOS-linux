package com.limelight.xbox

/** One format of the video offer; [retransmission] is the payload type of its repeated packets (RFC 4588), when offered. */
internal class XboxVideoFormat(val payload: Int, val parameters: String, val retransmission: Int? = null)

/** What the offer asks for (6.1): one row per variant, so that a test on the console is a change of row, not of code. */
internal enum class XboxOfferProfile(val formats: List<XboxVideoFormat>) {
    /** As a Chrome desktop offers H.264, Main profile first. The service was built for it. */
    BROWSER(listOf(
        XboxVideoFormat(127, "level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=4d001f", 125),
        XboxVideoFormat(106, "level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42e01f", 107),
        XboxVideoFormat(102, "level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42001f", 103),
    )),
    /** One format that names the largest picture and rate: 1920 × 1080 (8160 macroblocks) at 60 pictures a second. */
    SIZED(listOf(
        XboxVideoFormat(102, "level-asymmetry-allowed=0;packetization-mode=1;profile-level-id=42e01f;max-fs=8160;max-mbps=489600"),
    ));
}

/** What the transport library made for the connection and the offer needs: credentials, never logged. */
internal class XboxLocalPeer(val usernameFragment: String, val password: String, val fingerprint: String, val sessionId: String)

/** Writes our offer (6.1): three sections over one transport, DTLS client role. */
internal object XboxOffer {
    private const val EOL = "\r\n"
    private const val OPUS = 111

    /** The audio section without the transport's lines, as the transport library takes a track. */
    fun audioSection(): String = lines(listOf("m=audio 9 UDP/TLS/RTP/SAVPF $OPUS", "c=IN IP4 0.0.0.0") + audio())

    fun videoSection(profile: XboxOfferProfile, bitsPerSecond: Int): String = lines(videoHead(profile, bitsPerSecond) + video(profile))

    /** The offer; with a [microphone], the SSRC of the player's voice, the second one of the running session (11). */
    fun build(profile: XboxOfferProfile, bitsPerSecond: Int, peer: XboxLocalPeer, microphone: Int? = null): String {
        val transport = listOf("a=rtcp:9 IN IP4 0.0.0.0", "a=ice-ufrag:${peer.usernameFragment}", "a=ice-pwd:${peer.password}", "a=ice-options:trickle",
            "a=fingerprint:sha-256 ${peer.fingerprint}", "a=setup:active")
        return lines(
            listOf("v=0", "o=- ${peer.sessionId} ${if (microphone == null) 2 else 3} IN IP4 127.0.0.1", "s=-", "t=0 0", "a=group:BUNDLE 0 1 2", "a=msid-semantic: WMS") +
                listOf("m=audio 9 UDP/TLS/RTP/SAVPF $OPUS", "c=IN IP4 0.0.0.0") + transport + audio(microphone) +
                videoHead(profile, bitsPerSecond) + transport + video(profile) +
                listOf("m=application 9 UDP/DTLS/SCTP webrtc-datachannel", "c=IN IP4 0.0.0.0") + transport.drop(1) +
                listOf("a=mid:2", "a=sctp-port:5000", "a=max-message-size:262144"))
    }

    private fun lines(all: List<String>) = all.joinToString("") { it + EOL }

    private fun audio(microphone: Int? = null) = listOf("a=mid:0", if (microphone == null) "a=recvonly" else "a=sendrecv", "a=rtcp-mux", "a=rtpmap:$OPUS opus/48000/2",
        "a=fmtp:$OPUS minptime=10;useinbandfec=1;stereo=1") +
        microphone?.toUInt()?.let { listOf("a=ssrc:$it cname:delos", "a=ssrc:$it msid:delos microphone") }.orEmpty() // l10n-ignore

    private fun videoHead(profile: XboxOfferProfile, bitsPerSecond: Int): List<String> {
        val payloads = profile.formats.flatMap { listOfNotNull(it.payload, it.retransmission) }
        // The bandwidth line belongs directly after c=
        return listOf("m=video 9 UDP/TLS/RTP/SAVPF ${payloads.joinToString(" ")}", "c=IN IP4 0.0.0.0", "b=AS:${bitsPerSecond / 1000}")
    }

    private fun video(profile: XboxOfferProfile) = listOf("a=mid:1", "a=recvonly", "a=rtcp-mux", "a=rtcp-rsize") + profile.formats.flatMap { f ->
        listOf("a=rtpmap:${f.payload} H264/90000", "a=rtcp-fb:${f.payload} goog-remb", "a=rtcp-fb:${f.payload} ccm fir", "a=rtcp-fb:${f.payload} nack",
            "a=rtcp-fb:${f.payload} nack pli", "a=fmtp:${f.payload} ${f.parameters}") +
            (f.retransmission?.let { listOf("a=rtpmap:$it rtx/90000", "a=fmtp:$it apt=${f.payload}") }.orEmpty())
    }
}

/** A session description, read as far as DELOS needs it. */
internal class XboxDescription private constructor(private val session: List<String>, private val sections: List<List<String>>) {
    class Media(private val lines: List<String>) {
        val kind: String = lines.first().removePrefix("m=").substringBefore(' ')
        /** Refused by the other side: port 0. */
        val refused: Boolean = lines.first().split(' ').getOrNull(1) == "0"
        val mid: String? = value("mid")
        /** `payload type → codec/rate`, in the order of preference. */
        val formats: Map<Int, String>
        val parameters: Map<Int, String> = values("fmtp").associate { it.substringBefore(' ').toIntOrNull().let { pt -> pt ?: -1 } to it.substringAfter(' ') }
        val sendsSources: Boolean = lines.any { it.startsWith("a=ssrc:") }
        val direction: String = listOf("sendrecv", "sendonly", "recvonly", "inactive").firstOrNull { "a=$it" in lines } ?: "sendrecv"

        init {
            val maps = values("rtpmap").associate { it.substringBefore(' ').toIntOrNull() to it.substringAfter(' ') }
            formats = lines.first().split(' ').drop(3).mapNotNull { it.toIntOrNull() }.associateWith { maps[it].orEmpty() }
        }

        private fun values(key: String) = lines.filter { it.startsWith("a=$key:") }.map { it.substringAfter(':') }
        private fun value(key: String) = values(key).firstOrNull()

        /** One line for the log: codecs and parameters, no credentials. */
        fun summary(): String = "$kind: " + if (refused) "refused" else formats.entries.joinToString(", ") { (pt, codec) ->
            listOfNotNull("$pt $codec", parameters[pt]).joinToString(" ")
        } + " · $direction${if (sendsSources) "" else " · no SSRC"}"
    }

    val media: List<Media> = sections.map(::Media)
    private fun attribute(key: String): String? = (session + sections.flatten()).firstOrNull { it.startsWith("a=$key:") }?.substringAfter(':')
    val usernameFragment: String? get() = attribute("ice-ufrag")
    val password: String? get() = attribute("ice-pwd")
    val fingerprint: String? get() = attribute("fingerprint")
    val role: String? get() = attribute("setup")
    val sessionId: String? get() = session.firstOrNull { it.startsWith("o=") }?.split(' ')?.getOrNull(1)

    /** The description for the log: only lines known to hold no credential, address or name; of the others the key alone. */
    fun redacted(): List<String> = (listOf(session) + sections).flatten().map { line ->
        val key = line.substringBefore(':')
        if (key in SAFE || line.startsWith("m=") || line.startsWith("b=")) line else "$key ${XboxLog.REMOVED}"
    }.distinct()

    /** Why this answer cannot be used, or null when it can. */
    fun problem(): String? = when {
        usernameFragment == null || password == null -> "no_ice_credentials"
        fingerprint == null -> "no_fingerprint"
        // We offered the active side
        role == "active" -> "wrong_dtls_role"
        media.none { it.kind == "video" } -> "no_video"
        media.first { it.kind == "video" }.let { v -> v.refused || v.formats.values.all { it.substringBefore('/').uppercase() != "H264" } } -> "video_refused"
        media.none { it.kind == "application" && !it.refused } -> "no_data_channels"
        else -> null
    }

    /** Why this answer to the second offer does not take the microphone, or would change the connection the [first] one made; null when it does. */
    fun microphoneProblem(first: XboxDescription): String? {
        fun changed(value: (XboxDescription) -> String?) = value(this) != null && value(this) != value(first)
        val audio = media.firstOrNull { it.kind == "audio" }
        return when {
            changed { it.usernameFragment } || changed { it.password } || changed { it.fingerprint?.uppercase() } -> "another_connection"
            media.any { it.kind != "audio" && it.refused } -> "stream_refused"
            audio == null || audio.refused -> "audio_refused"
            audio.direction != "recvonly" && audio.direction != "sendrecv" -> "not_received"
            audio.formats.values.none { it.substringBefore('/').equals("opus", ignoreCase = true) } -> "no_opus"
            else -> null
        }
    }

    companion object {
        private val SAFE = setOf("a=group", "a=mid", "a=setup", "a=rtpmap", "a=fmtp", "a=rtcp-fb", "a=rtcp-mux", "a=rtcp-rsize", "a=sendrecv", "a=sendonly",
            "a=recvonly", "a=inactive", "a=sctp-port", "a=max-message-size", "a=ice-lite", "a=ice-options", "a=extmap", "a=bundle-only", "s=-", "t=0 0", "v=0")

        fun read(sdp: String): XboxDescription {
            val lines = sdp.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            val starts = lines.indices.filter { lines[it].startsWith("m=") }
            return XboxDescription(lines.take(starts.firstOrNull() ?: lines.size),
                starts.mapIndexed { i, from -> lines.subList(from, starts.getOrElse(i + 1) { lines.size }) })
        }
    }
}

/** The texts of the offer and answer exchange (5.3). */
internal object XboxExchange {
    fun offerBody(sdp: String): String = json(
        "messageType" to "offer", "sdp" to sdp, "requestId" to "1",
        "configuration" to json(
            "chatConfiguration" to json("bytesPerSample" to 2, "expectedClipDurationMs" to 20, "format" to json("codec" to "opus", "container" to "webm"),
                "numChannels" to 1, "sampleFrequencyHz" to 24000),
            "chat" to versions(1), "control" to versions(3), "input" to versions(8), "message" to versions(1)),
    ).toString()

    /** The second offer (11): [sdp] with the microphone. */
    fun microphoneBody(sdp: String): String = json(
        "messageType" to "offer", "sdp" to sdp, "requestId" to "2", "configuration" to json("isMediaStreamsChatRenegotiation" to true)).toString()

    private fun versions(newest: Int) = json("minVersion" to 1, "maxVersion" to newest)

    /** The `exchangeResponse` text of an answer; null when it is not there yet. */
    fun response(body: String): String? = parseObject(body)?.text("exchangeResponse")?.takeIf { it.isNotBlank() }

    /** The negotiated channel versions in an SDP `exchangeResponse`, for the log. */
    fun channelVersions(exchange: com.google.gson.JsonObject): String = listOf("control", "input", "message", "chat").joinToString(", ") { name ->
        val version = exchange.text(name) ?: exchange.child(name)?.let { o -> o.text("version") ?: o.text("maxVersion") }
        "$name ${XboxLog.code(version) ?: "?"}"
    }
}
