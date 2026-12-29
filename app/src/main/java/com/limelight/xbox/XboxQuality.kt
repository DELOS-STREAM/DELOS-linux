package com.limelight.xbox

/**
 * The console's quality tiers (8.2). The tier, not the bitrate asked for, sets the most it sends: about 12 Mbit/s for the plain 1080 lines, 18
 * for the high quality ones, 30 for 1440 (parts/bitrate.md). So DELOS asks for the high quality one, and at 1080 for that alone: one client got
 * the plain tier when it had asked for it first. 720 in the cloud is the exception, see [requests].
 */
internal object XboxQuality {
    /** Every tier with its lines, for the comparison on the test screen. */
    val TIERS = listOf("720" to 720, "720HQ" to 720, "1080" to 1080, "1080HQ" to 1080, "1440" to 1440)

    /** The tier asked for at a [size] of the settings. */
    fun tier(size: String): String = when (size) {
        XboxPrefs.AUTO -> "Auto"
        "720", "1080" -> "${size}HQ"
        else -> size
    }

    /**
     * What is sent for [picture], in this order and without a pause. Some regions of the cloud ignore "720HQ" and stay at 1080 lines, but take
     * "720"; so that one goes first there, and the high quality one replaces it where it is given. A tier under [trial] is asked for alone.
     */
    fun requests(picture: XboxWantedPicture, cloud: Boolean): List<String> =
        if (cloud && trial == null && picture.alias == "720HQ") listOf(PLAIN_720, picture.alias) else listOf(picture.alias)

    const val PLAIN_720 = "720"

    /** One of [TIERS] in place of the settings, for this run of the app; the test screen of debug builds alone sets it. */
    @Volatile var trial: String? = null

    val trialLines: Int? get() = TIERS.firstOrNull { it.first == trial }?.second

    /** [settings] with the tier under [trial]. The bitrate then asked for is the highest there is, so that only the tier limits; a [metered] network keeps its own. */
    fun tried(settings: XboxStreamSettings, metered: Boolean = false): XboxStreamSettings {
        val lines = trialLines ?: return settings
        val picture = XboxWantedPicture(lines * 16 / 9, lines, settings.picture?.framesPerSecond ?: 60, trial!!)
        return if (metered) settings.copy(picture = picture)
            else settings.copy(picture = picture, bitsPerSecond = XboxPrefs.MAX_BITRATE_KBPS * 1000, automaticBitrate = false)
    }

    /** What came of asking for [asked], in words; [came] is the size on the way now. Whether it is the high quality one shows only in the bitrate. */
    fun outcome(asked: XboxWantedPicture, came: XboxPicture?): String = "asked for ${asked.alias}, " + when {
        came == null -> "no picture came"
        came.height < asked.height -> "a smaller picture came: $came"
        came.height > asked.height -> "a larger picture came: $came"
        else -> "$came came"
    }
}

/**
 * Tells once, some seconds after a tier was asked for, what the console made of it. When 720 lines were asked for and the pictures stay larger,
 * it asks for the plain tier alone, once for each request.
 */
internal class XboxQualityWatch(private var asked: XboxWantedPicture?, private val log: XboxLog) {
    private var waited = 0
    /** Seconds with a larger picture than asked for. */
    private var larger = 0
    /** The size came once, or the plain tier was asked for: nothing more is sent. */
    private var settled = false

    fun ask(picture: XboxWantedPicture) {
        asked = picture
        waited = 0
        larger = 0
        settled = false
    }

    /** A second of the stream since the request went out, with the size of its pictures. Returns what to ask for now, alone; null: nothing. */
    fun second(came: XboxPicture?): XboxWantedPicture? {
        val picture = asked ?: return null
        waited++
        if (came != null && !settled) {
            if (came.height <= picture.height) settled = true
            else if (++larger == PATIENCE && picture.height == 720 && XboxQuality.trial == null) {
                log.line("quality: ${XboxQuality.outcome(picture, came)}, $waited s after the request; now ${XboxQuality.PLAIN_720} alone")
                return picture.copy(alias = XboxQuality.PLAIN_720).also { ask(it); settled = true }
            }
        }
        if (waited == SECONDS) log.line("quality: ${XboxQuality.outcome(picture, came)}, $SECONDS s after the request")
        return null
    }

    companion object {
        /** So many seconds a larger picture is waited out: a console changed its size after three. */
        const val PATIENCE = 6

        /** The console changed its size within a few seconds in every run. */
        const val SECONDS = 10
    }
}
