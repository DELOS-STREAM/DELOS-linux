// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

/** The frame rate a console really sends under a [setting] ([ArrivalRate], which this package alone sees), for the Linux windows' pacing. */
internal class ConsoleRate(setting: Int) {
    private val rate = ArrivalRate(setting)

    /** Any thread. */
    val fps: Int get() = rate.fps()

    /** A frame was complete at [timeUs]; the decoder's thread alone. */
    fun arrived(timeUs: Long) = rate.arrived(timeUs)
}
