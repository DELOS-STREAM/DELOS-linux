package com.limelight.shell.settings

/**
 * Settings → Appearance → Interface size (owner, 2026-12-18): Automatic sizes the interface from the panel's real size, as large as on
 * the reference handheld ([com.limelight.shell.ui.StagePlanner]); 80–120 % make the whole interface smaller or larger from there, the
 * screens reflowing. Choosing Automatic again is the reset.
 */
object InterfaceSize {
    const val AUTOMATIC = 100
    const val MIN = 80
    const val MAX = 120
    const val STEP = 5

    /** The choices in order: 80 % up to 120 %, Automatic in the middle. */
    val options: List<Int> = (MIN..MAX step STEP).toList()

    /** The size [by] steps from [percent] (a row's ◀ ▶), held at the ends. */
    fun step(percent: Int, by: Int): Int = snap(percent + by * STEP)

    /** The stage's size factor ([com.limelight.shell.ui.StageSizing.size]) of a stored [percent]. */
    fun factor(percent: Int): Float = percent / 100f

    /**
     * The stored size: [stored] on its step inside the range, otherwise Automatic. The text-only scale it replaced (`ui_scale`) is not
     * carried over (owner, 2026-12-18): it meant something else, and 120 % of it as an interface size would put a 7 in handheld into the
     * compact layouts.
     */
    fun read(stored: Int?): Int = snap(stored ?: AUTOMATIC)

    private fun snap(percent: Int): Int = (Math.round(percent / STEP.toFloat()) * STEP).coerceIn(MIN, MAX)
}
