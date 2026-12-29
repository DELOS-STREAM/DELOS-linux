package com.limelight.xbox

/**
 * Which region of the cloud plays: the service's default, or the one the player chose ([XboxStore.server]) among those his login lists.
 * The login states that no region may be chosen, and the service starts and plays there all the same (a stream in Virginia, 2026-12-29). One that refuses a
 * start is left alone for [REFUSED_MS], and the default plays; that is known for this run of the app only.
 */
internal object XboxRegions {
    const val REFUSED_MS = 30 * 60_000L

    /** What may only be true of a region that was chosen: the service's default gets a try. */
    val REFUSALS = setOf(XboxFailure.REFUSED, XboxFailure.CANNOT_START, XboxFailure.SERVICE_DOWN, XboxFailure.UNREADABLE)

    private val refused = HashMap<String, Long>()

    fun of(regions: List<XboxRegion>, chosen: String?, now: Long): XboxRegion {
        val default = regions.firstOrNull { it.default } ?: regions.first()
        return regions.firstOrNull { it.name == chosen }?.takeUnless { rests(it.name, now) } ?: default
    }

    fun refuse(region: XboxRegion, now: Long) = synchronized(refused) { refused[region.name] = now }

    /** Whether [name] refused a start a short while ago. */
    fun rests(name: String, now: Long): Boolean = synchronized(refused) { refused[name]?.let { now < it + REFUSED_MS } == true }

    /** The player chose anew: every region may be tried again. */
    fun rested() = synchronized(refused) { refused.clear() }
}
