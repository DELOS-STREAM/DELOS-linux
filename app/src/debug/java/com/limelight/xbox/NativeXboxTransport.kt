package com.limelight.xbox

/**
 * [XboxTransport] over libxbox-transport.so (jni/xbox-transport), which only debug builds contain and only this class loads. Every call
 * goes through one lock, so that nothing reaches the native side after [close]; the events do not need it.
 */
internal class NativeXboxTransport private constructor(private val media: XboxMedia?, private val events: (XboxEvent) -> Unit) : XboxTransport {
    private var handle = 0L

    private inline fun <T> native(otherwise: T, call: (Long) -> T): T = synchronized(this) { if (handle == 0L) otherwise else call(handle) }

    override fun offer(): String? = native(null) { nativeOffer(it)?.toString(Charsets.UTF_8) }

    override fun setAnswer(sdp: String): Boolean = native(false) { nativeSetAnswer(it, sdp.toByteArray()) }

    override fun startMicrophone(answer: String, ssrc: Int): Boolean = native(false) { nativeStartMicrophone(it, answer.toByteArray(), ssrc) }

    override fun microphone(packet: ByteArray, samples: Int) { native(false) { nativeMicrophone(it, packet, samples) } }

    override fun addCandidate(candidate: XboxCandidate): Boolean =
        native(false) { nativeAddCandidate(it, candidate.text.toByteArray(), candidate.mid.toByteArray()) }

    override fun selectedPath(): Pair<XboxCandidate, XboxCandidate>? =
        native(null) { nativeSelectedPath(it)?.let { (ours, theirs) -> XboxCandidate(ours) to XboxCandidate(theirs) } }

    override fun sendText(label: String, text: String): Boolean = native(false) { nativeSend(it, label.toByteArray(), text.toByteArray()) }

    override fun startInput(): Boolean = native(false) { nativeStartInput(it) }

    override fun setController(index: Int, present: Boolean) = native(Unit) { nativeControllerPresent(it, index, present) }

    override fun controller(index: Int, pad: XboxPad) = native(Unit) {
        nativeController(it, index, pad.buttons, pad.leftTrigger, pad.rightTrigger, pad.leftX, pad.leftY, pad.rightX, pad.rightY)
    }

    override fun decodeTime(ms: Int) = native(Unit) { nativeDecodeTime(it, ms.coerceAtLeast(0)) }

    override fun keepAwake() = native(Unit) { nativeKeepAwake(it) }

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

    @Suppress("unused")
    private fun onRumble(pad: Int, left: Int, right: Int, leftTrigger: Int, rightTrigger: Int, durationMs: Int, delayMs: Int, repeat: Int) =
        events(XboxEvent.Rumble(XboxRumble(pad, left, right, leftTrigger, rightTrigger, durationMs, delayMs, repeat)))

    @Suppress("unused")
    private fun onPicture(data: ByteArray, size: Int, sps: ByteArray?, pps: ByteArray?, width: Int, height: Int, number: Int, firstUs: Long, completeUs: Long) =
        media!!.picture(XboxVideoFrame(data, size, sps, pps, width, height, number, firstUs, completeUs))

    @Suppress("unused")
    private fun onAudio(packet: ByteArray, sequence: Int) = media!!.audio(packet, sequence)

    @Suppress("unused")
    private fun onInputRevived() = events(XboxEvent.InputRevived)

    private external fun nativeCreate(audioSection: ByteArray, videoSection: ByteArray, bitsPerSecond: Int, automatic: Boolean, visibleOnly: Boolean,
                                      keyframeAtGap: Boolean, videoQueue: Int, media: Boolean): Long
    private external fun nativeDecodeTime(handle: Long, ms: Int)
    private external fun nativeKeepAwake(handle: Long)
    private external fun nativeStartMicrophone(handle: Long, answer: ByteArray, ssrc: Int): Boolean
    private external fun nativeMicrophone(handle: Long, packet: ByteArray, samples: Int): Boolean
    private external fun nativeOffer(handle: Long): ByteArray?
    private external fun nativeSetAnswer(handle: Long, sdp: ByteArray): Boolean
    private external fun nativeAddCandidate(handle: Long, candidate: ByteArray, mid: ByteArray): Boolean
    private external fun nativeSend(handle: Long, label: ByteArray, text: ByteArray): Boolean
    private external fun nativeStartInput(handle: Long): Boolean
    private external fun nativeControllerPresent(handle: Long, index: Int, present: Boolean)
    private external fun nativeController(handle: Long, index: Int, buttons: Int, leftTrigger: Int, rightTrigger: Int, leftX: Int, leftY: Int, rightX: Int, rightY: Int)
    private external fun nativeSelectedPath(handle: Long): Array<String>?
    private external fun nativeDestroy(handle: Long)

    companion object {
        private val loaded by lazy { runCatching { System.loadLibrary("xbox-transport") }.isSuccess }

        /** Null on a device this library does not load on: it has no XBOX side then. */
        val factory: XboxTransportFactory? get() = FACTORY.takeIf { loaded }

        /** Opens nothing where the library does not load. */
        val FACTORY = XboxTransportFactory { request, media, events ->
            if (!loaded) return@XboxTransportFactory null
            val transport = NativeXboxTransport(media, events)
            transport.handle = request.settings.let { s ->
                transport.nativeCreate(request.audioSection.toByteArray(), request.videoSection.toByteArray(), s.bitsPerSecond, s.automaticBitrate, s.visibleLossOnly,
                    s.keyframeAtGap, s.videoQueue, media != null)
            }
            transport.takeIf { it.handle != 0L }
        }
    }
}
