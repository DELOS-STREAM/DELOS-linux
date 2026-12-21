package com.limelight.desktop.input

import com.limelight.shell.ui.DesktopGravity

/**
 * The Steam Deck's tilt for the glass light (owner, 2026-12-20: the glass did not follow the tilt on the Steam Deck; shell-desktop
 * `GlassTilt.kt`): its built-in controller's accelerometer, read on the pad thread ([LinuxInput]) about every [READING_MS] while some
 * glass is on screen. Another pad's tilt is not the screen's, so without a Steam Deck the light rests.
 */
object DeckGravity : DesktopGravity {
    @Volatile
    private var reading: ((Float, Float) -> Unit)? = null
    private var applied = false
    private var readAt = 0L

    override fun start(reading: (gx: Float, gy: Float) -> Unit) { this.reading = reading }

    override fun stop() { reading = null }

    /** On the pad thread, each poll: the accelerometer on or off as the glass wants it, and the newest reading to the light. */
    fun poll(now: Long) {
        val to = reading
        if ((to != null) != applied) {
            applied = to != null
            SdlController.setGlassTilt(applied)
        }
        if (to == null || now - readAt < READING_MS) return
        readAt = now
        val g = SdlController.glassGravity()
        // Steam keeps the Deck's IMU off unless asked (no reading, or all zeros): asked again at most every WAKE_MS
        if ((g == null || g.all { it == 0f }) && now - wokeAt >= WAKE_MS) {
            wokeAt = now
            SdlController.wakeDeckImu()
        }
        // SDL's controller axes (+x right, +y out of the pad's face, +z toward the player, held flat) as Android's gravity sensor's for
        // the screen (x right, y toward its top edge): the Steam Deck's screen lies in the pad's x-z plane, its top edge away from the player
        if (g != null && !g.all { it == 0f }) to(g[0], -g[2])
    }

    private var wokeAt = Long.MIN_VALUE / 2
    private const val WAKE_MS = 2000L

    /** About 50 readings a second, as Android's gravity sensor at the game rate. */
    private const val READING_MS = 20L
}
