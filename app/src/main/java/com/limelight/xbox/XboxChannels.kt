package com.limelight.xbox

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Sends on a data channel; false when it could not. */
internal interface XboxChannelPort {
    fun sendText(label: String, text: String): Boolean
    fun sendBytes(label: String, bytes: ByteArray): Boolean
}

/**
 * The JSON channels `message` and `control` and the first packet of `input` (7, 8): the start order, the configuration, and the answers
 * the server needs. Called from one thread. No controller is announced: there is no input in this slice.
 */
internal class XboxChannels(private val port: XboxChannelPort, private val installId: String, private val uuid: () -> String,
                            private val now: () -> Long, private val log: XboxLog) {
    private val open = HashSet<String>()
    private var handshakeSent = false
    private var acknowledged = false
    private var authorized = false
    private var inputStarted = false

    /** Whether the whole start order went through. */
    var ready = false
        private set

    /** Why the server ended the stream; null while it did not. */
    var endReason: String? = null
        private set

    fun opened(label: String) {
        open += label
        advance()
    }

    private fun advance() {
        if (!handshakeSent && MESSAGE in open) {
            handshakeSent = port.sendText(MESSAGE, json("type" to "Handshake", "version" to "messageV1", "id" to uuid(), "cv" to "").toString())
            if (handshakeSent) log.line("channels: handshake sent")
        }
        if (!acknowledged || ready) return
        // 7.1: control, then input, then the configuration
        if (!authorized) {
            if (CONTROL !in open) return
            authorized = port.sendText(CONTROL, json("message" to "authorizationRequest", "accessKey" to XboxConstants.CONTROL_ACCESS_KEY).toString())
            if (!authorized) return
        }
        if (!inputStarted) {
            if (INPUT !in open) return
            inputStarted = port.sendBytes(INPUT, clientMetadata(now()))
            if (!inputStarted) return
        }
        configuration(installId).forEach { (target, content) ->
            port.sendText(MESSAGE, json("type" to "Message", "id" to uuid(), "target" to target, "content" to content, "cv" to "").toString())
        }
        ready = true
        log.line("channels: handshake acknowledged, authorization, client data and configuration sent")
    }

    /** A text of the server on [label]; nothing received on `control` means anything (8.2). */
    fun received(label: String, text: String) {
        if (label != MESSAGE) return
        val o = parseObject(text) ?: return
        val type = o.text("type")
        val target = o.text("target").orEmpty()
        when (type) {
            "HandshakeAck" -> {
                if (!acknowledged) { acknowledged = true; advance() }
                return
            }
            "TransactionStart" -> port.sendText(MESSAGE,
                json("type" to "TransactionComplete", "id" to o.text("id").orEmpty(), "content" to "", "cv" to "").toString())
        }
        if (target.endsWith("/serverInitiatedDisconnect")) {
            val reason = XboxLog.code(o.text("content")?.let(::parseObject)?.text("reason")) ?: "unknown"
            log.line("channels: the server says $reason")
            if (reason != "WarningForBeingIdle") endReason = reason
        }
    }

    /** Asks for a new keyframe as well as RTCP does (6.2). */
    fun requestKeyframe() {
        if (authorized) port.sendText(CONTROL, json("message" to "videoKeyframeRequested", "ifrRequested" to false).toString())
    }

    companion object {
        const val MESSAGE = "message"
        const val CONTROL = "control"
        const val INPUT = "input"

        /** The first input packet (9.1, 9.2): flag 8, sequence 0, the time, one touch point at most. */
        fun clientMetadata(nowMs: Long): ByteArray =
            ByteBuffer.allocate(15).order(ByteOrder.LITTLE_ENDIAN).putShort(8).putInt(0).putDouble(nowMs.toDouble()).put(1).array()

        /** The configuration messages in their order: target and content (8.1). */
        fun configuration(installId: String): List<Pair<String, String>> = listOf(
            "/streaming/systemUi/configuration" to json("version" to listOf(0, 2, 0), "systemUis" to emptyList<Int>()),
            "/streaming/properties/clientappinstallidchanged" to json("clientAppInstallId" to installId),
            "/streaming/characteristics/orientationchanged" to json("orientation" to 0),
            "/streaming/characteristics/touchinputenabledchanged" to json("touchInputEnabled" to false),
            "/streaming/characteristics/clientdevicecapabilities" to json(),
            "/streaming/characteristics/dimensionschanged" to json("horizontal" to 1920, "vertical" to 1080, "preferredWidth" to 1920,
                "preferredHeight" to 1080, "safeAreaLeft" to 0, "safeAreaTop" to 0, "safeAreaRight" to 1920, "safeAreaBottom" to 1080,
                "supportsCustomResolution" to true),
        ).map { (target, content) -> target to content.toString() }
    }
}
