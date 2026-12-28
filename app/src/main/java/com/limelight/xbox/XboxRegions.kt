package com.limelight.xbox

/**
 * Which region of the cloud plays: the service's default, or the one the player chose among those his login lists. One that refuses a start is
 * left alone for [REFUSED_MS], and the default plays. Kept for this run of the app only.
 */
internal object XboxRegions {
    const val REFUSED_MS = 30 * 60_000L

    /** The chosen region's name; null: the service's default. */
    @Volatile var chosen: String? = null
        set(value) {
            field = value
            synchronized(refused) { refused.clear() }
        }

    private val refused = HashMap<String, Long>()

    fun of(regions: List<XboxRegion>, now: Long): XboxRegion {
        val default = regions.firstOrNull { it.default } ?: regions.first()
        val wanted = regions.firstOrNull { it.name == chosen } ?: return default
        return if (synchronized(refused) { refused[wanted.name]?.let { now < it + REFUSED_MS } == true }) default else wanted
    }

    fun refuse(region: XboxRegion, now: Long) = synchronized(refused) { refused[region.name] = now }
}
