package com.limelight.utils

import com.limelight.shell.screens.DebugVibrator

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/utils/RumblePlayback.java as the shell's rumble laboratory uses it.
 * Android plays the translated rumble on the device's vibrators; a PC has none ([DeviceVibrator] never finds one), so a
 * playback has nothing to drive: it reports no amplitude and no problem.
 */
class RumblePlayback @JvmOverloads constructor(
    @Suppress("unused") private val profile: RumbleTranslator.Profile,
    @Suppress("unused") private val intensity: Int = RumblePreferences.INTENSITY_DEFAULT,
) {
    /** The amplitude last sent to a vibrator (0–255); none is ever sent here. */
    val lastAmplitude: Int get() = 0

    /** Why the vibrator did not play as asked; null, as nothing plays. */
    val problem: RumbleProblem? get() = null

    /** Plays [low] and [high] on a single [vibrator]; no such vibrator exists on the desktop. */
    @Suppress("UNUSED_PARAMETER")
    internal fun single(vibrator: DebugVibrator, low: Short, high: Short) = Unit

    fun stop() = Unit

    @Suppress("UNUSED_PARAMETER")
    fun stop(reason: String) = Unit
}
