package com.limelight.xbox

/**
 * The console's quality tiers (8.2). The tier, not the bitrate asked for, sets the most it sends: about 12 Mbit/s for the plain 1080 lines, 18
 * for the high quality ones, 30 for 1440 (parts/bitrate.md). So DELOS asks for the high quality one, and for that alone: one client got the
 * plain tier when it had asked for it first.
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

/** Tells once, some seconds after a tier was asked for, what the console made of it. */
internal class XboxQualityWatch(private var asked: XboxWantedPicture?, private val log: XboxLog) {
    private var waited = 0

    fun ask(picture: XboxWantedPicture) {
        asked = picture
        waited = 0
    }

    /** A second of the stream since the request went out, with the size of its pictures. */
    fun second(came: XboxPicture?) {
        val picture = asked ?: return
        if (++waited == SECONDS) log.line("quality: ${XboxQuality.outcome(picture, came)}, $SECONDS s after the request")
    }

    companion object {
        /** The console changed its size within a few seconds in every run. */
        const val SECONDS = 10
    }
}
