// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.desktop.LinuxBuild

/**
 * DELOS Pearl's net comparison switch, Android's PearlNetSwitch: debug builds only (docs/PEARL.md, "Nacre"). The stream menu's DELOS
 * Pearl page offers "Pearl net: Nacre / gq1 (old)" so the new net can be compared with the previous one, gq1, live in a stream; Pearl
 * starts again with the chosen net at its next picture. Off (Nacre) at every start. A Linux debug build is one made with
 * `-PdelosDebug` ([LinuxBuild.DEBUG], Android's debug build type): only it carries gq1's weights (Android's debug assets); the release
 * packages are built without it, have no gq1 and always run Nacre. To be removed with Android's once the comparison is done.
 */
internal object LinuxPearlNetSwitch {
    @Volatile private var old = false

    /** Whether Pearl runs gq1 instead of Nacre: never in a release build. */
    fun oldNet(): Boolean = LinuxBuild.DEBUG && old

    /** Picks gq1 ([oldNet] true) or Nacre; ignored in a release build. */
    fun setOldNet(oldNet: Boolean) { old = oldNet }
}
