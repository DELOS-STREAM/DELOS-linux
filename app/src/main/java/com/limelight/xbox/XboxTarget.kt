package com.limelight.xbox

/** A login of the streaming service (2.4), each with its own token, regions and sessions. */
internal enum class XboxOffering(val id: String, val loginStep: String, val sessions: String) {
    HOME("xhome", "streaming login", "home"),

    /** The games of Game Pass and the player's own. */
    CLOUD("xgpuweb", "cloud login", "cloud"),

    /** Free games with advertisements, a catalogue of its own. */
    CLOUD_FREE("xgpuwebf2p", "free cloud login", "cloud");

    val loginUrl: String get() = "https://$id.gssv-play-prod.xboxlive.com/v2/login/user"
    val cloud: Boolean get() = this != HOME

    companion object { fun of(id: String): XboxOffering? = entries.firstOrNull { it.id == id } }
}

/** What a session plays: a console of the account ([id]: its id) or a title of the cloud ([id]: its title id). Personal: never logged. */
internal data class XboxTarget(val offering: XboxOffering, val id: String) {
    /** Without the id: it is personal. */
    override fun toString() = offering.id

    val cloud: Boolean get() = offering.cloud

    /** As the stream's intent carries it: a console is its id alone. */
    val text: String get() = if (cloud) "${offering.id} $id" else id

    companion object {
        fun console(id: String) = XboxTarget(XboxOffering.HOME, id)

        fun read(text: String): XboxTarget = XboxOffering.of(text.substringBefore(' ', ""))?.let { XboxTarget(it, text.substringAfter(' ')) } ?: console(text)
    }
}
