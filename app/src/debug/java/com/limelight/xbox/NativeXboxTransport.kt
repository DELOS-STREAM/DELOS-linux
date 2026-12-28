package com.limelight.xbox

/**
 * [XboxTransport] over libxbox-transport.so (jni/xbox-transport), which only debug builds contain and only this class loads. Every call
 * goes through one lock, so that nothing reaches the native side after [close]; the events do not need it.
 */
internal class NativeXboxTransport private constructor(private val events: (XboxEvent) -> Unit) : XboxTransport {
    private var handle = 0L

    private inline fun <T> native(otherwise: T, call: (Long) -> T): T = synchronized(this) { if (handle == 0L) otherwise else call(handle) }

    override fun offer(): String? = native(null) { nativeOffer(it)?.toString(Charsets.UTF_8) }

    override fun setAnswer(sdp: String): Boolean = native(false) { nativeSetAnswer(it, sdp.toByteArray()) }

    override fun addCandidate(candidate: XboxCandidate): Boolean =
        native(false) { nativeAddCandidate(it, candidate.text.toByteArray(), candidate.mid.toByteArray()) }

    override fun selectedPath(): Pair<XboxCandidate, XboxCandidate>? =
        native(null) { nativeSelectedPath(it)?.let { (ours, theirs) -> XboxCandidate(ours) to XboxCandidate(theirs) } }

    override fun sendText(label: String, text: String): Boolean = native(false) { nativeSend(it, label.toByteArray(), text.toByteArray(), true) }

    override fun sendBytes(label: String, bytes: ByteArray): Boolean = native(false) { nativeSend(it, label.toByteArray(), bytes, false) }

    override fun close() = synchronized(this) {
        if (handle != 0L) nativeDestroy(handle)
        handle = 0L
    }

    // Called by xs_jni.cpp from the transport's threads, one at a time; they only hand the event on

    @Suppress("unused")
    private fun onState(state: Int) {
        // xs_state counts from 1 in the order of XboxLink
        XboxLink.entries.getOrNull(state - 1)?.let { events(XboxEvent.Link(it)) }
    }

    @Suppress("unused")
    private fun onCandidate(candidate: ByteArray?, mid: ByteArray?) =
        events(if (candidate == null) XboxEvent.LocalCandidatesComplete
            else XboxEvent.LocalCandidate(XboxCandidate(candidate.toString(Charsets.UTF_8), mid?.toString(Charsets.UTF_8) ?: "0")))

    @Suppress("unused")
    private fun onChannelOpen(label: String) = events(XboxEvent.ChannelOpen(label))

    @Suppress("unused")
    private fun onChannelText(label: String, text: ByteArray) = events(XboxEvent.ChannelText(label, text.toString(Charsets.UTF_8)))

    @Suppress("unused")
    private fun onSecond(values: LongArray) = events(XboxEvent.Second(XboxSecond.of(values)))

    private external fun nativeCreate(audioSection: ByteArray, videoSection: ByteArray, bitsPerSecond: Int): Long
    private external fun nativeOffer(handle: Long): ByteArray?
    private external fun nativeSetAnswer(handle: Long, sdp: ByteArray): Boolean
    private external fun nativeAddCandidate(handle: Long, candidate: ByteArray, mid: ByteArray): Boolean
    private external fun nativeSend(handle: Long, label: ByteArray, data: ByteArray, text: Boolean): Boolean
    private external fun nativeSelectedPath(handle: Long): Array<String>?
    private external fun nativeDestroy(handle: Long)

    companion object {
        private val loaded by lazy { runCatching { System.loadLibrary("xbox-transport") }.isSuccess }

        val FACTORY = XboxTransportFactory { audio, video, bitsPerSecond, events ->
            if (!loaded) return@XboxTransportFactory null
            val transport = NativeXboxTransport(events)
            transport.handle = transport.nativeCreate(audio.toByteArray(), video.toByteArray(), bitsPerSecond)
            transport.takeIf { it.handle != 0L }
        }
    }
}
