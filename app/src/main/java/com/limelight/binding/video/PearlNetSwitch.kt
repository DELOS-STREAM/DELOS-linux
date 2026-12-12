// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.BuildConfig

/**
 * DELOS Pearl's net comparison switch, debug builds only (docs/PEARL.md, "Nacre"): the stream menu's DELOS Pearl page
 * offers "Pearl net: Nacre / gq1 (old)" so the new net can be compared with the previous one, gq1, live in a stream. Pearl
 * starts again with the chosen net at its next picture. Off (Nacre) at every start; release builds have no gq1 and
 * always run Nacre. To be removed once the comparison is done.
 */
object PearlNetSwitch {
    @Volatile private var old = false

    /** Whether Pearl runs gq1 instead of Nacre: never in a release build. */
    @JvmStatic fun oldNet(): Boolean = BuildConfig.DEBUG && old

    /** Picks gq1 ([oldNet] true) or Nacre; ignored in a release build. */
    @JvmStatic fun setOldNet(oldNet: Boolean) { old = oldNet }
}
