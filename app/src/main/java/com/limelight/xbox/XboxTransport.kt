package com.limelight.xbox

/** Where the secured connection is (xs_transport.h, xs_state). */
internal enum class XboxLink { CHECKING, PATH_FOUND, SECURED, CONNECTED, DISCONNECTED, FAILED, CLOSED }

/** A picture size as the video's own parameter set states it. */
internal data class XboxPicture(val width: Int, val height: Int) {
    override fun toString() = "$width × $height"
}

/** What the transport counted in one second, and since the start (xs_transport.h, xs_second). */
internal data class XboxSecond(
    val number: Int, val durationMs: Long, val frames: Int, val videoBytes: Long, val packetsLost: Int, val audioPackets: Int,
    val audioPacketsTotal: Long, val unknownPacketsTotal: Long, val keyframeRequestsTotal: Int, val nacksTotal: Int,
    val packetsTotal: Long, val bytesTotal: Long, val framesTotal: Long, val framesDamagedTotal: Long,
    val packetsLostTotal: Long, val packetsRecoveredTotal: Long, val keyframesTotal: Long,
    val firstPicture: XboxPicture?, val picture: XboxPicture?, val profile: Int, val level: Int, val pictureChanges: Int,
) {
    val framesPerSecond: Double get() = frames * 1000.0 / durationMs.coerceAtLeast(1)
    val megabits: Double get() = videoBytes * 8 / 1000.0 / durationMs.coerceAtLeast(1)

    companion object {
        /** From the native side's array (xs_jni.cpp, kEvents.second). */
        fun of(v: LongArray) = XboxSecond(v[0].toInt(), v[1], v[2].toInt(), v[3], v[4].toInt(), v[5].toInt(), v[6], v[7], v[8].toInt(), v[9].toInt(),
            v[10], v[11], v[12], v[13], v[14], v[15], v[16], picture(v[17], v[18]), picture(v[19], v[20]), v[21].toInt(), v[22].toInt(), v[23].toInt())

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
}

/** The secured connection to a console (ICE, DTLS, SRTP, SCTP); [close] ends it and all events. */
internal interface XboxTransport : XboxChannelPort, AutoCloseable {
    /** The library's own offer, from which DELOS takes the connection's credentials; null when it failed. */
    fun offer(): String?
    fun setAnswer(sdp: String): Boolean
    fun addCandidate(candidate: XboxCandidate): Boolean
    /** Our and the console's candidate of the path in use. */
    fun selectedPath(): Pair<XboxCandidate, XboxCandidate>?
}

/** Opens a transport for the given media sections that asks for [bitsPerSecond]; null when this device has none. */
internal fun interface XboxTransportFactory {
    fun open(audioSection: String, videoSection: String, bitsPerSecond: Int, events: (XboxEvent) -> Unit): XboxTransport?
}
