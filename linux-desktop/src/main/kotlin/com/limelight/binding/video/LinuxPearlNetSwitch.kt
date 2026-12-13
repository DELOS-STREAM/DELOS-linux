// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.BuildConfig

/**
 * DELOS Pearl's net comparison switch, Android's PearlNetSwitch: debug builds only (docs/PEARL.md, "Nacre"). The stream menu's DELOS
 * Pearl page offers "Pearl net: Nacre 2 / Nacre 2 faithful / gq1 (old)" so the shipped net can be compared with its faithful variant
 * and the previous net, gq1, live in a stream; Pearl starts again with the chosen net at its next picture. Nacre 2 at every start. A
 * Linux debug build is one made with `-PdelosDebug` ([BuildConfig.DEBUG], Android's debug build type): only it carries the other two
 * nets' weights (Android's debug assets); the release packages are built without it and always run Nacre 2. To be removed with
 * Android's once the comparison is done.
 */
internal object LinuxPearlNetSwitch {
    /** The nets the switch offers, in the row's order (Android's PearlNetSwitch.NACRE, FAITHFUL, OLD). */
    const val NACRE = 0
    const val FAITHFUL = 1
    const val OLD = 2

    @Volatile private var choice = NACRE

    /** The net Pearl runs ([NACRE], [FAITHFUL] or [OLD]): always [NACRE] in a release build. */
    fun net(): Int = if (BuildConfig.DEBUG) choice else NACRE

    /** Picks the net Pearl runs; ignored in a release build. */
    fun setNet(net: Int) { choice = net.coerceIn(NACRE, OLD) }
}
