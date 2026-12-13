// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.BuildConfig

/**
 * DELOS Pearl's net comparison switch, debug builds only (docs/PEARL.md, "Nacre"): the stream menu's DELOS Pearl page
 * offers "Pearl net: Nacre 2 / Nacre 2 faithful / gq1 (old)" so the owner can compare the shipped net with the faithful
 * variant and the previous net, gq1, live in a stream. Pearl starts again with the chosen net at its next picture. Nacre 2
 * at every start; release builds have neither of the other two and always run Nacre 2. To be removed once the comparison
 * is done.
 */
object PearlNetSwitch {
    /** The nets the switch offers, in the row's order: [NACRE], [FAITHFUL], [OLD]. */
    const val NACRE = 0
    const val FAITHFUL = 1
    const val OLD = 2

    @Volatile private var choice = NACRE

    /** The net Pearl runs ([NACRE], [FAITHFUL] or [OLD]): always [NACRE] in a release build. */
    @JvmStatic fun net(): Int = if (BuildConfig.DEBUG) choice else NACRE

    /** Picks the net Pearl runs; ignored in a release build. */
    @JvmStatic fun setNet(net: Int) { choice = net.coerceIn(NACRE, OLD) }

    /** The weights asset of [net] ([NacreNet.WEIGHTS] for Nacre 2; the other two exist in debug builds only). */
    @JvmStatic fun weights(net: Int): String = when (net) {
        FAITHFUL -> NacreNet.FAITHFUL_WEIGHTS
        OLD -> NacreNet.OLD_WEIGHTS
        else -> NacreNet.WEIGHTS
    }
}
