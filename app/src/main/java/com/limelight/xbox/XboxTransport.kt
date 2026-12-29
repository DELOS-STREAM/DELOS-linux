package com.limelight.xbox

/** Where the secured connection is (xs_transport.h, xs_state). */
internal enum class XboxLink { CHECKING, PATH_FOUND, SECURED, CONNECTED, DISCONNECTED, FAILED, CLOSED }

/** A picture size as the video's own parameter set states it. */
internal data class XboxPicture(val width: Int, val height: Int) {
    override fun toString() = "$width × $height"
}

/** A controller as the `input` channel takes it (protocol 9.3): [buttons] are [XboxButton] masks, triggers 0..65535, sticks with up positive. */
internal data class XboxPad(
    val buttons: Int = 0, val leftTrigger: Int = 0, val rightTrigger: Int = 0,
    val leftX: Int = 0, val leftY: Int = 0, val rightX: Int = 0, val rightY: Int = 0,
)

internal object XboxButton {
    const val XBOX = 0x0002
    const val MENU = 0x0004
    const val VIEW = 0x0008
    const val A = 0x0010
    const val B = 0x0020
    const val X = 0x0040
    const val Y = 0x0080
    const val UP = 0x0100
    const val DOWN = 0x0200
    const val LEFT = 0x0400
    const val RIGHT = 0x0800
    const val LB = 0x1000
    const val RB = 0x2000
    const val LS = 0x4000
    const val RS = 0x8000
}

/** A rumble of the console (9.6): the four motors in percent, for [durationMs]; then a pause of [delayMs] and again, [repeat] times. */
internal data class XboxRumble(
    val pad: Int, val left: Int, val right: Int, val leftTrigger: Int, val rightTrigger: Int, val durationMs: Int, val delayMs: Int, val repeat: Int,
)

/** What went out on the `input` channel since the start (xs_input.h, xs_input_totals), and the rumbles that came back. */
internal data class XboxInputCounts(val metadata: Int, val reports: Int, val heartbeats: Int, val failures: Int, val restarts: Int, val times: Int, val rumbles: Int)

/** What measured the round trip (xs_rtp.h, xs_round_trip_source): the console's answers to our reports, packets it had to
 *  repeat, or its acknowledgements on the data channels. */
internal enum class XboxRttSource { NONE, REPORT, REPAIR, CHANNELS }

/** What the transport counted in one second, and since the start (xs_transport.h, xs_second). */
internal data class XboxSecond(
    val number: Int, val durationMs: Long, val frames: Int, val videoBytes: Long, val packetsLost: Int, val audioPackets: Int,
    val audioPacketsTotal: Long, val unknownPacketsTotal: Long, val keyframeRequestsTotal: Int, val nacksTotal: Int,
    val packetsTotal: Long, val bytesTotal: Long, val framesTotal: Long, val framesDamagedTotal: Long,
    val packetsLostTotal: Long, val packetsRecoveredTotal: Long, val keyframesTotal: Long,
    val firstPicture: XboxPicture?, val picture: XboxPicture?, val profile: Int, val level: Int, val pictureChanges: Int, val input: XboxInputCounts,
    /** The round trip; -1 while unknown. */
    val rttMs: Int, val bitsAsked: Long,
    /** How often pictures were left out until the next keyframe, and how many reached the decoder. */
    val waitsTotal: Int, val picturesTotal: Long,
    val rttSource: XboxRttSource,
    /** How often the queue was thrown away because the decoder was behind, and how often the decoder asked for a keyframe. */
    val behindTotal: Int, val refusedTotal: Int,
    /** In this second: the most pictures waiting, the longest the decoder held one, and the longest time between two by the console's clock. */
    val queueMost: Int, val submitMostMs: Int, val gapMostMs: Int,
    /** Packets that came after they were given up, those that came a second time, and the repaired ones the picture stood still for. */
    val packetsLateTotal: Long, val packetsTwiceTotal: Long, val packetsSlowTotal: Long,
) {
    val framesPerSecond: Double get() = frames * 1000.0 / durationMs.coerceAtLeast(1)
    val megabits: Double get() = videoBytes * 8 / 1000.0 / durationMs.coerceAtLeast(1)

    companion object {
        /** From the native side's array (xs_jni.cpp, kEvents.second). */
        fun of(v: LongArray) = XboxSecond(v[0].toInt(), v[1], v[2].toInt(), v[3], v[4].toInt(), v[5].toInt(), v[6], v[7], v[8].toInt(), v[9].toInt(),
            v[10], v[11], v[12], v[13], v[14], v[15], v[16], picture(v[17], v[18]), picture(v[19], v[20]), v[21].toInt(), v[22].toInt(), v[23].toInt(),
            XboxInputCounts(v[24].toInt(), v[25].toInt(), v[26].toInt(), v[27].toInt(), v[28].toInt(), v[29].toInt(), v[30].toInt()),
            v[31].toInt(), v[32], v[33].toInt(), v[34], XboxRttSource.entries.getOrElse(v[35].toInt()) { XboxRttSource.NONE },
            v[36].toInt(), v[37].toInt(), v[38].toInt(), v[39].toInt(), v[40].toInt(), v[41], v[42], v[43])

        private fun picture(width: Long, height: Long) = if (width > 0) XboxPicture(width.toInt(), height.toInt()) else null
    }
}

/** What the transport tells, from its own threads. */
internal sealed interface XboxEvent {
    class Link(val link: XboxLink) : XboxEvent
    class LocalCandidate(val candidate: XboxCandidate) : XboxEvent
    data object LocalCandidatesComplete : XboxEvent
    class ChannelOpen(val label: String) : XboxEvent
    class ChannelText(val label: String, val text: String) : XboxEvent
    class Second(val second: XboxSecond) : XboxEvent
    class Rumble(val rumble: XboxRumble) : XboxEvent
    /** The input had been dead and runs again: the controllers have to be announced anew (9.7). */
    data object InputRevived : XboxEvent
    /** The player's controllers, one bit each ([XboxRun.controllers]). */
    class Controllers(val mask: Int) : XboxEvent
    /** Another picture to ask for ([XboxRun.ask]). */
    class Wanted(val picture: XboxWantedPicture) : XboxEvent
}

/** One whole H.264 picture (xs_transport.h, xs_picture). [data] is reused: it is good only during the call that brings it. */
internal class XboxVideoFrame(
    val data: ByteArray, val size: Int,
    /** A keyframe's parameter sets; null for every other picture. */
    val sps: ByteArray?, val pps: ByteArray?,
    val width: Int, val height: Int, val number: Int, val firstUs: Long, val completeUs: Long,
) {
    val keyframe: Boolean get() = sps != null
}

/** Where the media of a stream goes; called from the transport's threads. */
internal interface XboxMedia {
    /** False when the decoder needs a keyframe before it can go on. */
    fun picture(frame: XboxVideoFrame): Boolean

    /** One Opus packet, in the order of arrival. Must not block. */
    fun audio(packet: ByteArray, sequence: Int)
}

/** The media sections of the offer, as the transport's tracks take them, and how the stream wants its media. */
internal class XboxTransportRequest(val audioSection: String, val videoSection: String, val settings: XboxStreamSettings)

/** The secured connection to a console (ICE, DTLS, SRTP, SCTP); [close] ends it and all events. */
internal interface XboxTransport : XboxChannelPort, AutoCloseable {
    /** The library's own offer, from which DELOS takes the connection's credentials; null when it failed. */
    fun offer(): String?
    /** The newest state of a controller that [setController] said is there; the transport sends it. */
    fun controller(index: Int, pad: XboxPad)
    /** How long the decoder takes on average, for the picture times the service watches (9.4). */
    fun decodeTime(ms: Int)
    /** One small packet to the console: often enough, it keeps a sleepy Wi-Fi radio awake. */
    fun keepAwake()
    fun setAnswer(sdp: String): Boolean
    /** Begins to send the microphone as [ssrc], which the console took with its [answer] to the second offer; nothing else changes. False: it did not. */
    fun startMicrophone(answer: String, ssrc: Int): Boolean
    /** One Opus packet of the microphone, [samples] of 48 kHz long. */
    fun microphone(packet: ByteArray, samples: Int)
    fun addCandidate(candidate: XboxCandidate): Boolean
    /** Our and the console's candidate of the path in use. */
    fun selectedPath(): Pair<XboxCandidate, XboxCandidate>?
}

/** Opens a transport for a request; without [XboxMedia] it only counts. Null when this device has none. */
internal fun interface XboxTransportFactory {
    fun open(request: XboxTransportRequest, media: XboxMedia?, events: (XboxEvent) -> Unit): XboxTransport?
}

/** The transport of this build on this device; null where there is none, and then no XBOX side either. The debug build brings its own (NativeXboxTransport). */
internal object XboxTransports {
    @Volatile var factory: XboxTransportFactory? = null
}
