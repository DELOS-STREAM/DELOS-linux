package com.limelight.xbox

/** The data channels as [XboxChannels] uses them; the sending functions return false when they could not. */
internal interface XboxChannelPort {
    fun sendText(label: String, text: String): Boolean

    /** Starts the binary `input` channel: the client metadata, then the states of the controllers that are there (9). */
    fun startInput(): Boolean

    /** A controller came ([present]) or went; its reports start or stop. */
    fun setController(index: Int, present: Boolean)
}

/**
 * The JSON channels `message` and `control` and the start of `input` (7, 8): the start order, the controllers, the configuration, and the
 * answers the server needs. Called from one thread.
 */
internal class XboxChannels(private val port: XboxChannelPort, private val installId: String, private val uuid: () -> String,
                            private val log: XboxLog, private var picture: XboxWantedPicture? = null, private val cloud: Boolean = false) {
    private val open = HashSet<String>()
    private var handshakeSent = false
    private var acknowledged = false
    private var authorized = false
    private var inputStarted = false
    /** How many of the configuration's messages went out. */
    private var configured = 0
    private val controllers = sortedSetOf<Int>()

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

    /** Tries again what could not be sent. */
    fun again() { if (!ready) advance() }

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
            controllers.forEach { announce(it, true) }
            picture?.let(::ask)
        }
        if (!inputStarted) {
            if (INPUT !in open) return
            inputStarted = port.startInput()
            if (!inputStarted) return
        }
        for ((target, content) in configuration(installId, picture).drop(configured)) {
            if (!configure(target, content)) return
            configured++
        }
        ready = true
        log.line("channels: handshake acknowledged, authorization, ${controllers.size} controllers, input and configuration sent")
    }

    /** Controller [index] (0..3) came or went: the console and the reports learn it, now or as soon as the channels run (8.2). */
    fun controller(index: Int, present: Boolean) {
        if (index !in 0 until MAX_CONTROLLERS || !(if (present) controllers.add(index) else controllers.remove(index))) return
        port.setController(index, present)
        if (authorized) announce(index, present)
    }

    private fun configure(target: String, content: String) =
        port.sendText(MESSAGE, json("type" to "Message", "id" to uuid(), "target" to target, "content" to content, "cv" to "").toString())

    /** Another [picture] than the one asked for at the start: the console learns it now, or in the start order that still runs. */
    fun want(picture: XboxWantedPicture) {
        this.picture = picture
        if (authorized) ask(picture)
        if (ready) configuration(installId, picture).filter { it.first == DIMENSIONS }.forEach { (target, content) -> configure(target, content) }
    }

    /** The size and the rate wanted (8.2). */
    private fun ask(picture: XboxWantedPicture) {
        val size = json("width" to picture.width, "height" to picture.height)
        port.sendText(CONTROL, json("message" to "VideoPreference", "type" to "VideoPreference", "resolution" to size, "dimensions" to size,
            "maxFPS" to picture.framesPerSecond).toString())
        val tiers = XboxQuality.requests(picture, cloud)
        tiers.forEach(::askTier)
        log.line("channels: asked for ${tiers.joinToString(", then ")}, ${picture.width} × ${picture.height} at ${picture.framesPerSecond}")
    }

    /** Asks for the quality [tier] alone; the size and the rate stay as they were asked for. */
    fun askTier(tier: String) {
        port.sendText(CONTROL, json("message" to "userRequestedResolutionUpdate", "resolutionAlias" to tier).toString())
    }

    private fun announce(index: Int, added: Boolean) =
        port.sendText(CONTROL, json("message" to "gamepadChanged", "gamepadIndex" to index, "wasAdded" to added).toString())

    /** The input was dead and started again: the console gets every controller anew (9.7). */
    fun inputRevived() {
        log.line("channels: input started again")
        controllers.forEach { announce(it, false); announce(it, true) }
    }

    /** A text of the server on [label]; nothing received on `control` means anything (8.2). True for the warning that it ends the stream if nobody plays. */
    fun received(label: String, text: String): Boolean {
        if (label != MESSAGE) return false
        val o = parseObject(text) ?: return false
        val type = o.text("type")
        val target = o.text("target").orEmpty()
        when (type) {
            "HandshakeAck" -> {
                if (!acknowledged) { acknowledged = true; advance() }
                return false
            }
            "TransactionStart" -> port.sendText(MESSAGE,
                json("type" to "TransactionComplete", "id" to o.text("id").orEmpty(), "content" to "", "cv" to "").toString())
        }
        if (target.endsWith("/serverInitiatedDisconnect")) {
            val reason = XboxLog.code(o.text("content")?.let(::parseObject)?.text("reason")) ?: "unknown"
            log.line("channels: the server says $reason")
            if (reason == "WarningForBeingIdle") return true
            endReason = reason
        }
        return false
    }

    /** Asks for a new keyframe as well as RTCP does (6.2). */
    fun requestKeyframe() {
        if (authorized) port.sendText(CONTROL, json("message" to "videoKeyframeRequested", "ifrRequested" to false).toString())
    }

    companion object {
        const val MESSAGE = "message"
        const val CONTROL = "control"
        const val INPUT = "input"
        const val MAX_CONTROLLERS = 4
        private const val DIMENSIONS = "/streaming/characteristics/dimensionschanged"

        /** The configuration messages in their order: target and content (8.1). */
        fun configuration(installId: String, picture: XboxWantedPicture? = null): List<Pair<String, String>> {
            val width = picture?.width ?: 1920
            val height = picture?.height ?: 1080
            return listOf(
            "/streaming/systemUi/configuration" to json("version" to listOf(0, 2, 0), "systemUis" to emptyList<Int>()),
            "/streaming/properties/clientappinstallidchanged" to json("clientAppInstallId" to installId),
            "/streaming/characteristics/orientationchanged" to json("orientation" to 0),
            "/streaming/characteristics/touchinputenabledchanged" to json("touchInputEnabled" to false),
            "/streaming/characteristics/clientdevicecapabilities" to json(),
            DIMENSIONS to json("horizontal" to width, "vertical" to height, "preferredWidth" to width,
                "preferredHeight" to height, "safeAreaLeft" to 0, "safeAreaTop" to 0, "safeAreaRight" to width, "safeAreaBottom" to height,
                "supportsCustomResolution" to true),
        ).map { (target, content) -> target to content.toString() }
        }
    }
}
